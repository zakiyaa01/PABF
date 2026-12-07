package com.unand.asrama.service;

import com.unand.asrama.dto.LoginRequest;
import com.unand.asrama.dto.LoginResponse;
import com.unand.asrama.entity.PasswordResetToken;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.PasswordResetTokenRepository;
import com.unand.asrama.repository.UserRepository;
import com.unand.asrama.security.JwtTokenProvider;
import com.unand.asrama.security.TokenRevocationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class AuthService {

    public static final ZoneId ZONE_WIB = ZoneId.of("Asia/Jakarta");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtTokenProvider tokenProvider;

    @Autowired
    private TokenRevocationService tokenRevocationService;

    @Autowired
    private PasswordResetDeliveryService passwordResetDeliveryService;

    @Value("${app.jwt.access-expiration-ms:7200000}")
    private long jwtAccessExpirationMs;

    @Value("${app.reset-password.expiry-minutes:15}")
    private long resetTokenExpiryMinutes;

    public LoginResponse login(LoginRequest request) {
        String identifier = request.getIdentifier() != null ? request.getIdentifier().trim() : "";
        Optional<User> userOpt = userRepository.findByEmailOrNim(identifier, identifier);

        if (userOpt.isEmpty()) {
            throw new RuntimeException("Akun dengan NIM/NIP/Email '" + identifier + "' tidak ditemukan!");
        }

        User user = userOpt.get();

        if (Boolean.FALSE.equals(user.getIsActive())) {
            throw new RuntimeException("Akun Anda sedang dinonaktifkan oleh Administrator Asrama.");
        }

        // Nonaktifkan jalur login biometrik berbasis flag klien karena belum ada
        // mekanisme bukti biometrik yang dapat diverifikasi secara kriptografis oleh backend.
        if (Boolean.TRUE.equals(request.getIsBiometric())) {
            throw new RuntimeException(
                    "Autentikasi biometrik belum didukung tanpa verifikasi kriptografis server. Silakan login menggunakan kata sandi Anda."
            );
        }

        if (request.getPassword() == null || request.getPassword().isEmpty()) {
            throw new RuntimeException("Kata sandi wajib diisi!");
        }

        // Verify Password (hanya BCrypt melalui PasswordEncoder, tanpa fallback plaintext)
        if (!verifyBcryptPassword(request.getPassword(), user.getPassword())) {
            throw new RuntimeException("Password yang Anda masukkan salah!");
        }

        // Single-Device Lock: Device Binding Logic
        if (request.getDeviceId() != null && !request.getDeviceId().trim().isEmpty()) {
            String incomingDeviceId = request.getDeviceId().trim();
            if (user.getDeviceId() == null || user.getDeviceId().trim().isEmpty()) {
                // First-time device binding
                user.setDeviceId(incomingDeviceId);
                userRepository.save(user);
            } else if (user.getRole() == User.Role.Penghuni && !user.getDeviceId().equalsIgnoreCase(incomingDeviceId)) {
                // Reject device sharing / joki
                throw new RuntimeException("Perangkat Tidak Cocok (Single-Device Lock)! Akun NIM " + user.getNim() +
                        " telah terkunci pada perangkat lain. Penitipan presensi dilarang!");
            }
        }

        // Generate JWT Tokens
        String accessToken = tokenProvider.generateAccessToken(user);
        String refreshToken = tokenProvider.generateRefreshToken(user);

        return new LoginResponse(user, accessToken, refreshToken, jwtAccessExpirationMs);
    }

    public LoginResponse refreshToken(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank() || !tokenProvider.validateToken(refreshToken)) {
            throw new RuntimeException("Refresh token tidak valid atau telah kedaluwarsa!");
        }

        // Pastikan hanya Refresh Token yang diterima pada endpoint refresh (tolak Access Token)
        if (!tokenProvider.isRefreshToken(refreshToken)) {
            throw new RuntimeException("Jenis token tidak valid! Hanya Refresh Token yang dapat digunakan untuk memperbarui sesi.");
        }

        if (tokenRevocationService.isTokenRevoked(refreshToken)) {
            throw new RuntimeException("Refresh token sudah dicabut atau telah digunakan sebelumnya!");
        }

        Integer userId = tokenProvider.getUserIdFromToken(refreshToken);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("Pengguna tidak ditemukan!"));

        if (Boolean.FALSE.equals(user.getIsActive())) {
            throw new RuntimeException("Akun sedang dinonaktifkan!");
        }

        String tokenPwdVer = tokenProvider.getPasswordVersionFromToken(refreshToken);
        String currentPwdVer = tokenProvider.computePasswordVersion(user.getPassword());
        if (tokenPwdVer != null && !tokenPwdVer.isEmpty()) {
            if (!tokenPwdVer.equals(currentPwdVer)) {
                throw new RuntimeException("Kata sandi telah diubah. Silakan login kembali!");
            }
        } else {
            Long iatMs = tokenProvider.getIssuedAtEpochMs(refreshToken);
            if (tokenRevocationService.isUserTokenRevoked(user.getId(), iatMs)) {
                throw new RuntimeException("Sesi telah dicabut karena perubahan kata sandi. Silakan login kembali!");
            }
        }

        // Rotasi Refresh Token atomik: pastikan hanya SATU request paralel yang berhasil mengonsumsi token lama
        Long oldExpMs = tokenProvider.getExpirationEpochMs(refreshToken);
        boolean consumed = tokenRevocationService.tryConsumeTokenOnce(
                refreshToken,
                oldExpMs != null ? oldExpMs : (System.currentTimeMillis() + 604_800_000L)
        );
        if (!consumed) {
            throw new RuntimeException("Refresh token sudah dicabut atau telah digunakan sebelumnya!");
        }

        String newAccessToken = tokenProvider.generateAccessToken(user);
        String newRefreshToken = tokenProvider.generateRefreshToken(user);

        return new LoginResponse(user, newAccessToken, newRefreshToken, jwtAccessExpirationMs);
    }

    public void logoutToken(String rawAccessToken, String rawRefreshToken) {
        if (rawAccessToken != null && !rawAccessToken.isBlank() && tokenProvider.validateToken(rawAccessToken)) {
            Long expMs = tokenProvider.getExpirationEpochMs(rawAccessToken);
            tokenRevocationService.revokeToken(rawAccessToken, expMs != null ? expMs : System.currentTimeMillis() + jwtAccessExpirationMs);
        }
        if (rawRefreshToken != null && !rawRefreshToken.isBlank() && tokenProvider.validateToken(rawRefreshToken)) {
            Long expMs = tokenProvider.getExpirationEpochMs(rawRefreshToken);
            tokenRevocationService.revokeToken(rawRefreshToken, expMs != null ? expMs : System.currentTimeMillis() + 604_800_000L);
        }
    }

    public User getUserById(Integer id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("User dengan ID " + id + " tidak ditemukan!"));
    }

    @Transactional
    public User updateOwnProfile(Integer authUserId, String nama, String asal, String jenisKelamin) {
        User user = getUserById(authUserId);
        if (nama == null || nama.trim().isEmpty()) {
            throw new IllegalArgumentException("Nama lengkap wajib diisi!");
        }
        String trimmedNama = nama.trim();
        if (trimmedNama.length() > 100) {
            throw new IllegalArgumentException("Nama lengkap maksimal 100 karakter!");
        }
        user.setNama(trimmedNama);

        if (asal != null) {
            String trimmedAsal = asal.trim();
            if (trimmedAsal.length() > 100) {
                throw new IllegalArgumentException("Asal daerah maksimal 100 karakter!");
            }
            user.setAsal(trimmedAsal.isEmpty() ? null : trimmedAsal);
        }

        if (jenisKelamin != null && !jenisKelamin.trim().isEmpty()) {
            String jk = jenisKelamin.trim().toUpperCase();
            if ("L".equals(jk)) {
                user.setJenisKelamin(User.JenisKelamin.L);
            } else if ("P".equals(jk)) {
                user.setJenisKelamin(User.JenisKelamin.P);
            } else {
                throw new IllegalArgumentException("Jenis kelamin tidak valid! Gunakan 'L' atau 'P'.");
            }
        }

        return userRepository.save(user);
    }

    @Transactional
    public void changeOwnPassword(Integer authUserId, String oldPassword, String newPassword) {
        if (oldPassword == null || oldPassword.isEmpty()) {
            throw new IllegalArgumentException("Kata sandi lama wajib diisi!");
        }
        validateNewPassword(newPassword);

        User user = getUserById(authUserId);
        if (!verifyBcryptPassword(oldPassword, user.getPassword())) {
            throw new IllegalArgumentException("Kata sandi lama yang Anda masukkan salah!");
        }
        if (oldPassword.equals(newPassword)) {
            throw new IllegalArgumentException("Kata sandi baru tidak boleh sama dengan kata sandi lama!");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        tokenRevocationService.revokeAllUserTokensBefore(user.getId(), System.currentTimeMillis());
    }

    /**
     * Meminta token reset password berdasarkan alamat email terdaftar (email-only).
     * Anti account-enumeration: tidak membocorkan apakah email terdaftar atau akun nonaktif.
     */
    @Transactional
    public void requestPasswordReset(String email) {
        if (email == null || email.trim().isEmpty()) {
            throw new IllegalArgumentException("Alamat email wajib diisi!");
        }

        String normalizedEmail = email.trim().toLowerCase();
        if (!EMAIL_PATTERN.matcher(normalizedEmail).matches()) {
            throw new IllegalArgumentException("Format alamat email tidak valid! Masukkan alamat email terdaftar Anda.");
        }

        // Pastikan layanan pengiriman siap sebelum pencarian akun (anti-enumeration meski SMTP belum terkonfigurasi)
        passwordResetDeliveryService.assertDeliveryReady();

        Optional<User> userOpt = userRepository.findByEmail(normalizedEmail);
        if (userOpt.isEmpty() || Boolean.FALSE.equals(userOpt.get().getIsActive())) {
            // Sengaja tidak membocorkan apakah alamat email terdaftar atau tidak
            return;
        }

        User user = userOpt.get();
        LocalDateTime nowWib = LocalDateTime.now(ZONE_WIB);

        // Nonaktifkan token lama yang belum terpakai agar hanya token terbaru yang berlaku
        List<PasswordResetToken> unusedTokens = passwordResetTokenRepository.findByUserIdAndUsedAtIsNull(user.getId());
        if (unusedTokens != null && !unusedTokens.isEmpty()) {
            for (PasswordResetToken oldToken : unusedTokens) {
                oldToken.setUsedAt(nowWib);
            }
            passwordResetTokenRepository.saveAll(unusedTokens);
        }

        String rawToken = generateSecureResetToken();
        String tokenHash = TokenRevocationService.sha256Hex(rawToken);
        long expiryMin = resetTokenExpiryMinutes > 0 ? resetTokenExpiryMinutes : 15L;
        LocalDateTime expiresAtWib = nowWib.plusMinutes(expiryMin);

        PasswordResetToken resetToken = new PasswordResetToken(user, tokenHash, expiresAtWib);
        passwordResetTokenRepository.save(resetToken);

        // Token hanya dikirim ke alamat email resmi yang tersimpan pada akun di database
        passwordResetDeliveryService.deliverResetToken(user, rawToken, expiresAtWib);
    }

    @Transactional
    public void resetPasswordWithToken(String rawToken, String newPassword) {
        if (rawToken == null || rawToken.trim().isEmpty()) {
            throw new IllegalArgumentException("Token reset password wajib diisi!");
        }
        validateNewPassword(newPassword);

        String tokenHash = TokenRevocationService.sha256Hex(rawToken.trim());
        PasswordResetToken resetToken = passwordResetTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new IllegalArgumentException("Token reset password tidak valid!"));

        if (resetToken.getUsedAt() != null) {
            throw new IllegalArgumentException("Token reset password sudah pernah digunakan!");
        }

        LocalDateTime nowWib = LocalDateTime.now(ZONE_WIB);
        if (resetToken.getExpiresAt() == null || nowWib.isAfter(resetToken.getExpiresAt())) {
            throw new IllegalArgumentException("Token reset password telah kedaluwarsa! Silakan ajukan permintaan baru.");
        }

        User user = resetToken.getUser();
        if (user == null || Boolean.FALSE.equals(user.getIsActive())) {
            throw new IllegalArgumentException("Akun tidak aktif atau tidak ditemukan!");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        resetToken.setUsedAt(nowWib);
        passwordResetTokenRepository.save(resetToken);

        // Cabut seluruh JWT lama milik pengguna secara persisten
        tokenRevocationService.revokeAllUserTokensBefore(user.getId(), System.currentTimeMillis());
    }

    private boolean verifyBcryptPassword(String rawPassword, String storedHash) {
        if (rawPassword == null || storedHash == null || !isBcryptHash(storedHash)) {
            return false;
        }
        return passwordEncoder.matches(rawPassword, storedHash);
    }

    private boolean isBcryptHash(String value) {
        return value.startsWith("$2a$") || value.startsWith("$2b$") || value.startsWith("$2y$");
    }

    private void validateNewPassword(String newPassword) {
        if (newPassword == null || newPassword.isBlank()) {
            throw new IllegalArgumentException("Kata sandi baru wajib diisi dan tidak boleh hanya berisi spasi!");
        }
        if (newPassword.trim().length() < 6) {
            throw new IllegalArgumentException("Kata sandi baru minimal harus 6 karakter (tanpa mengandalkan spasi di awal/akhir)!");
        }
        if (newPassword.length() > 128) {
            throw new IllegalArgumentException("Kata sandi baru maksimal 128 karakter!");
        }
    }

    private String generateSecureResetToken() {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    public void bindDevice(Integer userId, String deviceId) {
        User user = getUserById(userId);
        user.setDeviceId(deviceId);
        user.setBiometricEnabled(true);
        userRepository.save(user);
    }

    public void unbindDevice(Integer userId) {
        User user = getUserById(userId);
        user.setDeviceId(null);
        user.setBiometricEnabled(false);
        userRepository.save(user);
    }
}
