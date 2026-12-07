package com.unand.asrama.service;

import com.unand.asrama.dto.IzinRequest;
import com.unand.asrama.dto.KeputusanIzinRequest;
import com.unand.asrama.entity.AuditLog;
import com.unand.asrama.entity.Izin;
import com.unand.asrama.entity.Presensi;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.AuditLogRepository;
import com.unand.asrama.repository.IzinRepository;
import com.unand.asrama.repository.PresensiRepository;
import com.unand.asrama.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.io.FileOutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class IzinService {

    public static final long MAX_BUKTI_SIZE_BYTES = 5L * 1024L * 1024L; // 5 MB
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
            "image/jpeg", "image/jpg", "image/png", "application/pdf"
    );
    private static final ZoneId ZONE_WIB = ZoneId.of("Asia/Jakarta");

    @Autowired
    private IzinRepository izinRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PresensiRepository presensiRepository;

    @Autowired(required = false)
    private AuditLogRepository auditLogRepository;

    @Autowired
    private NotificationService notificationService;

    @Value("${app.upload.dir:uploads}")
    private String uploadBaseDir;

    @Transactional
    public Izin submitIzin(IzinRequest request, String directFileBuktiPath) {
        User user = null;
        if (request.getUserId() != null) {
            user = userRepository.findById(request.getUserId()).orElse(null);
        }
        if (user == null && request.getNim() != null && !request.getNim().trim().isEmpty()) {
            user = userRepository.findByNim(request.getNim().trim()).orElse(null);
        }
        if (user == null) {
            throw new RuntimeException("Penghuni tidak ditemukan!");
        }

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));
        if (request.getTglMulai() == null) {
            throw new RuntimeException("Tanggal mulai izin wajib diisi!");
        }
        if (request.getTglSelesai() == null) {
            throw new RuntimeException("Tanggal selesai izin wajib diisi!");
        }
        if (request.getTglMulai().isBefore(today)) {
            throw new RuntimeException("Tanggal mulai izin tidak boleh sebelum hari ini (" + today + ")!");
        }
        if (request.getTglSelesai().isBefore(request.getTglMulai())) {
            throw new RuntimeException("Tanggal selesai tidak boleh sebelum tanggal mulai!");
        }

        String savedFilePath = (directFileBuktiPath != null && !directFileBuktiPath.trim().isEmpty())
                ? directFileBuktiPath.trim()
                : null;
        if (savedFilePath == null) {
            if (request.getFileBuktiBase64() == null || request.getFileBuktiBase64().trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "Bukti izin wajib diunggah! Format yang diperbolehkan: JPG, JPEG, PNG, atau PDF (maksimal 5 MB)."
                );
            }
            savedFilePath = validateAndSaveBase64Bukti(request.getFileBuktiBase64(), user.getNim());
        }

        Izin izin = new Izin();
        izin.setUser(user);
        izin.setTglMulai(request.getTglMulai());
        izin.setTglSelesai(request.getTglSelesai());
        izin.setKategori(request.getKategori() != null ? request.getKategori() : Izin.KategoriIzin.Lainnya);
        izin.setAlasan(request.getAlasan());
        izin.setFileBukti(savedFilePath);
        izin.setStatus(Izin.StatusIzin.Menunggu);
        izin.setCreatedAt(LocalDateTime.now(ZONE_WIB));

        Izin saved = izinRepository.save(izin);

        // Notify fasil
        if (user.getFasil() != null) {
            notificationService.sendPushNotification(
                    user.getFasil().getEmail(),
                    "Pengajuan Izin Baru",
                    "Penghuni binaan " + user.getNama() + " (" + user.getNim() + ") mengajukan izin baru (" + izin.getKategori() + ")."
            );
        }

        return saved;
    }

    private String validateAndSaveBase64Bukti(String base64Content, String nim) {
        String trimmed = base64Content.trim();
        String declaredMime = null;
        String payload = trimmed;

        if (trimmed.startsWith("data:")) {
            int commaIdx = trimmed.indexOf(",");
            if (commaIdx == -1) {
                throw new IllegalArgumentException("Format data file bukti izin tidak valid!");
            }
            String header = trimmed.substring(5, commaIdx).toLowerCase();
            int semiIdx = header.indexOf(";");
            declaredMime = (semiIdx != -1 ? header.substring(0, semiIdx) : header).trim();
            if (!ALLOWED_MIME_TYPES.contains(declaredMime)) {
                throw new IllegalArgumentException(
                        "Format file bukti izin tidak didukung (" + declaredMime + ")! Hanya JPG, JPEG, PNG, atau PDF yang diperbolehkan."
                );
            }
            payload = trimmed.substring(commaIdx + 1).trim();
        } else if (trimmed.contains(",")) {
            payload = trimmed.substring(trimmed.indexOf(",") + 1).trim();
        }

        if (payload.isEmpty()) {
            throw new IllegalArgumentException("File bukti izin tidak boleh kosong!");
        }

        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(payload.replaceAll("\\s+", ""));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("File bukti izin rusak atau format Base64 tidak valid!");
        }

        if (bytes.length == 0) {
            throw new IllegalArgumentException("File bukti izin tidak boleh kosong!");
        }
        if (bytes.length > MAX_BUKTI_SIZE_BYTES) {
            throw new IllegalArgumentException("Ukuran file bukti izin melebihi batas maksimal 5 MB!");
        }

        String detectedMime = detectAllowedMimeFromMagicBytes(bytes);
        if (detectedMime == null) {
            throw new IllegalArgumentException(
                    "Isi file bukti izin tidak valid! Hanya file JPG, JPEG, PNG, atau PDF asli yang diperbolehkan."
            );
        }

        if (declaredMime != null) {
            String normalizedDeclared = "image/jpg".equals(declaredMime) ? "image/jpeg" : declaredMime;
            if (!normalizedDeclared.equals(detectedMime)) {
                throw new IllegalArgumentException(
                        "Tipe file bukti izin tidak sesuai dengan isi berkas! Pastikan berkas JPG, JPEG, PNG, atau PDF asli."
                );
            }
        }

        String ext = switch (detectedMime) {
            case "image/png" -> ".png";
            case "application/pdf" -> ".pdf";
            default -> ".jpg";
        };

        try {
            String baseDir = (uploadBaseDir != null && !uploadBaseDir.isBlank()) ? uploadBaseDir : "uploads";
            File dir = new File(baseDir + "/izin");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new RuntimeException("Gagal menyiapkan direktori penyimpanan bukti izin.");
            }

            String safeNim = (nim != null && !nim.isBlank()) ? nim.replaceAll("[^A-Za-z0-9_-]", "") : "dokumen";
            String filename = "izin_" + safeNim + "_" + System.currentTimeMillis() + "_"
                    + UUID.randomUUID().toString().substring(0, 8) + ext;
            File file = new File(dir, filename);
            try (FileOutputStream fos = new FileOutputStream(file)) {
                fos.write(bytes);
            }
            return "/uploads/izin/" + filename;
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception e) {
            throw new RuntimeException("Gagal menyimpan file bukti izin ke server: " + e.getMessage(), e);
        }
    }

    private String detectAllowedMimeFromMagicBytes(byte[] bytes) {
        // JPEG: FF D8 FF
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A) {
            return "image/png";
        }
        // PDF: %PDF- (25 50 44 46 2D)
        if (bytes.length >= 5
                && bytes[0] == 0x25
                && bytes[1] == 0x50
                && bytes[2] == 0x44
                && bytes[3] == 0x46
                && bytes[4] == 0x2D) {
            return "application/pdf";
        }
        return null;
    }

    public List<Izin> getIzinUser(Integer userId) {
        return izinRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    public List<Izin> getAllIzin() {
        return izinRepository.findAllByOrderByCreatedAtDesc();
    }

    public List<Izin> getIzinFasilBinaan(Integer fasilId, Izin.StatusIzin status) {
        if (status != null) {
            return izinRepository.findByUserFasilIdAndStatusOrderByCreatedAtDesc(fasilId, status);
        }
        return izinRepository.findByUserFasilIdOrderByCreatedAtDesc(fasilId);
    }

    @Transactional
    public Izin submitIzinSecured(IzinRequest request, Integer authUserId, String authRole, String directFileBuktiPath) {
        if (authUserId == null || authRole == null) {
            throw new SecurityException("Autentikasi JWT diperlukan untuk mengajukan izin!");
        }
        User authUser = userRepository.findById(authUserId)
                .orElseThrow(() -> new RuntimeException("Pengguna tidak ditemukan!"));

        if (request.getUserId() != null && !authUserId.equals(request.getUserId())) {
            throw new SecurityException("Pelanggaran Keamanan: Anda tidak diizinkan mengajukan izin atas nama penghuni lain!");
        }
        if (request.getNim() != null && !request.getNim().trim().isEmpty()) {
            if (authUser.getNim() == null || !authUser.getNim().equalsIgnoreCase(request.getNim().trim())) {
                throw new SecurityException("Pelanggaran Keamanan: NIM tidak sesuai dengan akun yang sedang login!");
            }
        }

        request.setUserId(authUser.getId());
        request.setNim(authUser.getNim());
        return submitIzin(request, directFileBuktiPath);
    }

    public void assertCanAccessUserIzin(Integer targetUserId, Integer authUserId, String authRole) {
        if (authUserId == null || authRole == null) {
            throw new SecurityException("Autentikasi diperlukan.");
        }
        if ("Admin".equalsIgnoreCase(authRole)) {
            return;
        }
        if ("Penghuni".equalsIgnoreCase(authRole)) {
            if (!authUserId.equals(targetUserId)) {
                throw new SecurityException("Akses ditolak: Anda hanya dapat melihat riwayat izin Anda sendiri.");
            }
            return;
        }
        if ("Fasil".equalsIgnoreCase(authRole)) {
            User target = userRepository.findById(targetUserId)
                    .orElseThrow(() -> new RuntimeException("Pengguna tidak ditemukan!"));
            if (target.getFasil() == null || !authUserId.equals(target.getFasil().getId())) {
                throw new SecurityException("Akses ditolak: Penghuni tersebut bukan merupakan binaan Anda.");
            }
            return;
        }
        throw new SecurityException("Akses ditolak.");
    }

    @Transactional
    public Izin reviewIzinSecured(Integer izinId, KeputusanIzinRequest request, Integer actorId, String actorRole) {
        return reviewIzinSecured(izinId, request, actorId, actorRole, "127.0.0.1");
    }

    @Transactional
    public Izin reviewIzinSecured(Integer izinId, KeputusanIzinRequest request, Integer actorId, String actorRole, String ipAddress) {
        if (actorId == null || actorRole == null) {
            throw new SecurityException("Autentikasi diperlukan untuk memverifikasi izin.");
        }
        Izin izin = izinRepository.findById(izinId)
                .orElseThrow(() -> new RuntimeException("Data izin ID " + izinId + " tidak ditemukan!"));

        if ("Fasil".equalsIgnoreCase(actorRole)) {
            User pemilik = izin.getUser();
            if (pemilik == null || pemilik.getFasil() == null || !actorId.equals(pemilik.getFasil().getId())) {
                throw new SecurityException("Akses ditolak: Anda hanya dapat memverifikasi pengajuan izin penghuni binaan Anda!");
            }
        } else if (!"Admin".equalsIgnoreCase(actorRole)) {
            throw new SecurityException("Akses ditolak: Hanya Fasilitator atau Admin yang dapat memverifikasi izin.");
        }

        return reviewIzin(izinId, request, actorId, ipAddress);
    }

    @Transactional
    public Izin reviewIzin(Integer izinId, KeputusanIzinRequest request, Integer reviewerId) {
        return reviewIzin(izinId, request, reviewerId, "127.0.0.1");
    }

    @Transactional
    public Izin reviewIzin(Integer izinId, KeputusanIzinRequest request, Integer reviewerId, String ipAddress) {
        Izin izin = izinRepository.findById(izinId)
                .orElseThrow(() -> new RuntimeException("Data izin ID " + izinId + " tidak ditemukan!"));

        User reviewer = reviewerId != null ? userRepository.findById(reviewerId).orElse(null) : null;

        izin.setStatus(request.getStatus());
        izin.setCatatanFasil(request.getCatatanFasil());
        izin.setFasil(reviewer);
        izin.setReviewedAt(LocalDateTime.now(ZONE_WIB));

        Izin saved = izinRepository.save(izin);

        // If approved, create presensi status as Izin for today if within date range and record AuditLog
        if (request.getStatus() == Izin.StatusIzin.Disetujui) {
            LocalDate today = LocalDate.now(ZONE_WIB);
            if (!today.isBefore(izin.getTglMulai()) && !today.isAfter(izin.getTglSelesai())) {
                markPresensiAsIzin(izin.getUser(), today, izin.getAlasan(), reviewer, request.getCatatanFasil(), ipAddress);
            }
        }

        // Send Push Notification via FCM Mock to resident
        notificationService.sendPushNotification(
                izin.getUser().getNim() != null ? izin.getUser().getNim() : izin.getUser().getEmail(),
                "Status Pengajuan Izin Diperbarui",
                "Pengajuan izin Anda telah " + request.getStatus().name().toUpperCase() +
                        " oleh " + (reviewer != null ? reviewer.getNama() : "Fasil") + ". Catatan: " + request.getCatatanFasil()
        );

        return saved;
    }

    private void markPresensiAsIzin(User user, LocalDate date, String alasan, User reviewer, String catatanFasil, String ipAddress) {
        String normalizedIp = (ipAddress == null || ipAddress.isBlank() || "0:0:0:0:0:0:0:1".equals(ipAddress) || "::1".equals(ipAddress))
                ? "127.0.0.1"
                : ipAddress.trim();
        for (Presensi.JenisPresensi jenis : Presensi.JenisPresensi.values()) {
            Optional<Presensi> existing = presensiRepository.findByUserIdAndTanggalAndJenisPresensi(user.getId(), date, jenis);
            if (existing.isEmpty()) {
                Presensi p = new Presensi();
                p.setUser(user);
                p.setTanggal(date);
                p.setWaktuAbsen(LocalDateTime.now(ZONE_WIB));
                p.setJenisPresensi(jenis);
                p.setStatus(Presensi.StatusPresensi.Izin);
                p.setKeterangan("Izin Disetujui: " + alasan);
                Presensi savedPresensi = presensiRepository.save(p);

                if (auditLogRepository != null && savedPresensi != null) {
                    AuditLog log = new AuditLog(
                            savedPresensi,
                            reviewer != null ? reviewer.getId() : 0,
                            reviewer != null ? reviewer.getNama() : "Fasilitator",
                            "Belum Presensi",
                            Presensi.StatusPresensi.Izin.name(),
                            normalizedIp,
                            "[Verifikasi Izin Disetujui] " + (catatanFasil != null && !catatanFasil.isBlank() ? catatanFasil : alasan)
                    );
                    auditLogRepository.save(log);
                }
            }
        }
    }
}
