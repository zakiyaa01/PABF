package com.unand.asrama.security;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Layanan pencabutan (revocation) JWT yang persisten lintas restart backend.
 *
 * Catatan Arsitektur:
 * - Penyimpanan in-memory saja akan kehilangan daftar token yang telah di-logout saat backend direstart.
 * - Layanan ini menyimpan hash SHA-256 token yang dicabut beserta waktu kedaluwarsanya (dan batas waktu
 *   pencabutan per-user) ke berkas persisten lokal secara atomik, lalu memuatnya kembali saat startup.
 * - Pencabutan akibat perubahan/reset password juga diperkuat oleh klaim pwdVer (sidik jari SHA-256 hash
 *   password pada tabel user di MySQL) sehingga tetap valid lintas restart tanpa menambah kolom baru.
 * - Untuk deployment multi-instance/cluster produksi, antarmuka layanan ini siap diganti ke Redis/DB store.
 */
@Service
public class TokenRevocationService {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationService.class);

    @Value("${app.security.revocation-store-path:data/revoked_tokens.tsv}")
    private String storePathConfig;

    private final ConcurrentHashMap<String, Long> revokedTokenHashes = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, Long> userRevokedBeforeMs = new ConcurrentHashMap<>();

    @PostConstruct
    public synchronized void loadFromDisk() {
        revokedTokenHashes.clear();
        userRevokedBeforeMs.clear();

        Path storePath = resolveStorePath();
        if (!Files.exists(storePath)) {
            return;
        }

        long now = System.currentTimeMillis();
        try {
            List<String> lines = Files.readAllLines(storePath, StandardCharsets.UTF_8);
            for (String line : lines) {
                if (line == null || line.isBlank()) continue;
                String[] parts = line.split("\t");
                if (parts.length != 3) continue;
                String type = parts[0];
                if ("TOKEN".equals(type)) {
                    String hash = parts[1];
                    long expMs = Long.parseLong(parts[2]);
                    if (expMs > now) {
                        revokedTokenHashes.put(hash, expMs);
                    }
                } else if ("USER".equals(type)) {
                    Integer userId = Integer.valueOf(parts[1]);
                    long revokedBefore = Long.parseLong(parts[2]);
                    userRevokedBeforeMs.merge(userId, revokedBefore, Math::max);
                }
            }
        } catch (Exception e) {
            log.warn("Gagal memuat berkas revocation token {}: {}", storePath, e.getMessage());
        }
    }

    public synchronized void revokeToken(String rawJwt, long expirationEpochMs) {
        if (rawJwt == null || rawJwt.isBlank()) return;
        String hash = sha256Hex(rawJwt.trim());
        long exp = expirationEpochMs > 0 ? expirationEpochMs : (System.currentTimeMillis() + 7_200_000L);
        revokedTokenHashes.put(hash, exp);
        pruneAndPersist();
    }

    /**
     * Mengonsumsi dan mencabut token secara atomik (check-and-set dalam satu critical section).
     * Mencegah race condition (TOCTOU) saat dua atau lebih request /api/auth/refresh
     * menggunakan Refresh Token yang sama secara bersamaan.
     *
     * @return true jika token belum pernah dicabut/dikonsumsi dan kini berhasil dikonsumsi;
     *         false jika token kosong atau sudah dicabut/dikonsumsi sebelumnya.
     */
    public synchronized boolean tryConsumeTokenOnce(String rawJwt, long expirationEpochMs) {
        if (rawJwt == null || rawJwt.isBlank()) {
            return false;
        }
        long now = System.currentTimeMillis();
        String hash = sha256Hex(rawJwt.trim());
        Long existingExp = revokedTokenHashes.get(hash);
        if (existingExp != null) {
            if (existingExp > now) {
                return false;
            }
            revokedTokenHashes.remove(hash);
        }

        long exp = expirationEpochMs > now ? expirationEpochMs : (now + 604_800_000L);
        revokedTokenHashes.put(hash, exp);
        pruneAndPersist();
        return true;
    }

    public synchronized void revokeAllUserTokensBefore(Integer userId, long cutoffEpochMs) {
        if (userId == null) return;
        userRevokedBeforeMs.merge(userId, cutoffEpochMs, Math::max);
        pruneAndPersist();
    }

    public boolean isTokenRevoked(String rawJwt) {
        if (rawJwt == null || rawJwt.isBlank()) return false;
        String hash = sha256Hex(rawJwt.trim());
        Long expMs = revokedTokenHashes.get(hash);
        if (expMs == null) return false;
        if (expMs <= System.currentTimeMillis()) {
            revokedTokenHashes.remove(hash);
            return false;
        }
        return true;
    }

    public boolean isUserTokenRevoked(Integer userId, Long tokenIssuedAtEpochMs) {
        if (userId == null) return false;
        Long cutoff = userRevokedBeforeMs.get(userId);
        if (cutoff == null) return false;
        if (tokenIssuedAtEpochMs == null) return true;
        // JWT iat memiliki resolusi detik (millisecond dibulatkan ke bawah);
        // token yang diterbitkan sebelum atau pada detik yang sama dengan cutoff dicabut.
        return tokenIssuedAtEpochMs <= cutoff;
    }

    private synchronized void pruneAndPersist() {
        long now = System.currentTimeMillis();
        revokedTokenHashes.entrySet().removeIf(e -> e.getValue() <= now);

        Path storePath = resolveStorePath();
        try {
            if (storePath.getParent() != null) {
                Files.createDirectories(storePath.getParent());
            }
            List<String> lines = new ArrayList<>();
            for (Map.Entry<String, Long> e : revokedTokenHashes.entrySet()) {
                lines.add("TOKEN\t" + e.getKey() + "\t" + e.getValue());
            }
            for (Map.Entry<Integer, Long> e : userRevokedBeforeMs.entrySet()) {
                lines.add("USER\t" + e.getKey() + "\t" + e.getValue());
            }
            Path tmpPath = storePath.resolveSibling(storePath.getFileName().toString() + ".tmp");
            Files.write(tmpPath, lines, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            try {
                Files.move(tmpPath, storePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmpPath, storePath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("Gagal menyimpan status revocation token ke {}: {}", storePath, e.getMessage());
        }
    }

    private Path resolveStorePath() {
        String path = (storePathConfig != null && !storePathConfig.isBlank())
                ? storePathConfig.trim()
                : "data/revoked_tokens.tsv";
        return Paths.get(path);
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
