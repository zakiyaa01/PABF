package com.unand.asrama.service;

import com.unand.asrama.dto.LoginRequest;
import com.unand.asrama.dto.LoginResponse;
import com.unand.asrama.entity.PasswordResetToken;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.PasswordResetTokenRepository;
import com.unand.asrama.repository.UserRepository;
import com.unand.asrama.security.JwtTokenProvider;
import com.unand.asrama.security.TokenRevocationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AuthAccountFeaturesTest {

    @InjectMocks
    private AuthService authService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Mock
    private JwtTokenProvider tokenProvider;

    @Mock
    private TokenRevocationService tokenRevocationService;

    @Mock
    private PasswordResetDeliveryService deliveryService;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @TempDir
    Path tempDir;

    private User activePenghuni;
    private User inactiveUser;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        ReflectionTestUtils.setField(authService, "passwordEncoder", passwordEncoder);
        ReflectionTestUtils.setField(authService, "resetTokenExpiryMinutes", 15L);

        activePenghuni = new User();
        activePenghuni.setId(501);
        activePenghuni.setNim("2211521001");
        activePenghuni.setNama("Farhan Lama");
        activePenghuni.setAsal("Padang");
        activePenghuni.setJenisKelamin(User.JenisKelamin.L);
        activePenghuni.setEmail("farhan@unand.ac.id");
        activePenghuni.setRole(User.Role.Penghuni);
        activePenghuni.setPassword(passwordEncoder.encode("penghuni123"));
        activePenghuni.setIsActive(true);

        inactiveUser = new User();
        inactiveUser.setId(502);
        inactiveUser.setEmail("nonaktif@unand.ac.id");
        inactiveUser.setRole(User.Role.Penghuni);
        inactiveUser.setPassword(passwordEncoder.encode("secret123"));
        inactiveUser.setIsActive(false);
    }

    @Test
    @DisplayName("Forgot Password (Email-Only): Tolak kosong/format salah/NIM, anti-enumeration, batalkan token lama, & simpan hash SHA-256 15 menit WIB")
    void testRequestPasswordReset_HashStoredAndAntiEnumeration() {
        // 1. Validasi email-only: kosong, format salah, atau NIM harus ditolak
        assertThrows(IllegalArgumentException.class, () -> authService.requestPasswordReset(""));
        assertThrows(IllegalArgumentException.class, () -> authService.requestPasswordReset("2211521001"));
        assertThrows(IllegalArgumentException.class, () -> authService.requestPasswordReset("bukan-email"));

        // 2. Email tidak terdaftar & akun nonaktif tidak membocorkan informasi akun dan tidak mengirim email
        when(userRepository.findByEmail("tidakada@unand.ac.id")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("nonaktif@unand.ac.id")).thenReturn(Optional.of(inactiveUser));
        when(userRepository.findByEmail("farhan@unand.ac.id")).thenReturn(Optional.of(activePenghuni));

        PasswordResetToken oldUnused = new PasswordResetToken(
                activePenghuni, TokenRevocationService.sha256Hex("old-token"),
                LocalDateTime.now(AuthService.ZONE_WIB).plusMinutes(10)
        );
        when(passwordResetTokenRepository.findByUserIdAndUsedAtIsNull(501)).thenReturn(List.of(oldUnused));
        when(passwordResetTokenRepository.save(any(PasswordResetToken.class))).thenAnswer(inv -> inv.getArgument(0));

        assertDoesNotThrow(() -> authService.requestPasswordReset("tidakada@unand.ac.id"));
        assertDoesNotThrow(() -> authService.requestPasswordReset("nonaktif@unand.ac.id"));
        verify(deliveryService, never()).deliverResetToken(any(), any(), any());

        // 3. Email aktif: token lama yang belum terpakai dibatalkan, token baru dikirim via deliveryService & hash SHA-256 disimpan
        authService.requestPasswordReset("FARHAN@UNAND.AC.ID");
        assertNotNull(oldUnused.getUsedAt(), "Token lama harus dibatalkan saat permintaan token baru dibuat");

        ArgumentCaptor<String> rawTokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(deliveryService).deliverResetToken(eq(activePenghuni), rawTokenCaptor.capture(), any(LocalDateTime.class));
        String rawToken = rawTokenCaptor.getValue();
        assertNotNull(rawToken);
        assertTrue(rawToken.length() >= 32);

        ArgumentCaptor<PasswordResetToken> tokenEntityCaptor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(passwordResetTokenRepository).save(tokenEntityCaptor.capture());
        PasswordResetToken savedEntity = tokenEntityCaptor.getValue();
        assertNotEquals(rawToken, savedEntity.getTokenHash());
        assertEquals(TokenRevocationService.sha256Hex(rawToken), savedEntity.getTokenHash());
        assertNull(savedEntity.getUsedAt());
        assertTrue(savedEntity.getExpiresAt().isAfter(LocalDateTime.now(AuthService.ZONE_WIB).plusMinutes(13)));
    }

    @Test
    @DisplayName("Reset Password: Token valid berhasil, token terpakai & kedaluwarsa ditolak, JWT lama dicabut")
    void testResetPassword_ValidUsedAndExpiredTokens() {
        String rawToken = "valid-secure-token-1234567890abcdef";
        String tokenHash = TokenRevocationService.sha256Hex(rawToken);
        PasswordResetToken validEntity = new PasswordResetToken(
                activePenghuni, tokenHash, LocalDateTime.now(AuthService.ZONE_WIB).plusMinutes(10)
        );

        when(passwordResetTokenRepository.findByTokenHash(tokenHash)).thenReturn(Optional.of(validEntity));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(passwordResetTokenRepository.save(any(PasswordResetToken.class))).thenAnswer(inv -> inv.getArgument(0));

        // 1. Berhasil reset dengan token valid
        assertDoesNotThrow(() -> authService.resetPasswordWithToken(rawToken, "baruRahasia2026"));
        assertTrue(passwordEncoder.matches("baruRahasia2026", activePenghuni.getPassword()));
        assertNotNull(validEntity.getUsedAt());
        verify(tokenRevocationService).revokeAllUserTokensBefore(eq(501), anyLong());

        // 2. Token yang sudah dipakai harus ditolak (sekali pakai)
        IllegalArgumentException usedEx = assertThrows(IllegalArgumentException.class,
                () -> authService.resetPasswordWithToken(rawToken, "cobaLagi2026"));
        assertTrue(usedEx.getMessage().contains("sudah pernah digunakan"));

        // 3. Token kedaluwarsa harus ditolak
        String expiredRaw = "expired-token-9876543210";
        String expiredHash = TokenRevocationService.sha256Hex(expiredRaw);
        PasswordResetToken expiredEntity = new PasswordResetToken(
                activePenghuni, expiredHash, LocalDateTime.now(AuthService.ZONE_WIB).minusMinutes(1)
        );
        when(passwordResetTokenRepository.findByTokenHash(expiredHash)).thenReturn(Optional.of(expiredEntity));
        IllegalArgumentException expEx = assertThrows(IllegalArgumentException.class,
                () -> authService.resetPasswordWithToken(expiredRaw, "baruLagi2026"));
        assertTrue(expEx.getMessage().contains("kedaluwarsa"));
    }

    @Test
    @DisplayName("Update Profil & Ubah Password: Validasi password lama & cabut JWT lama")
    void testUpdateProfileAndChangePassword() {
        when(userRepository.findById(501)).thenReturn(Optional.of(activePenghuni));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        User updated = authService.updateOwnProfile(501, "Farhan Baru", "Bukittinggi", "L");
        assertEquals("Farhan Baru", updated.getNama());
        assertEquals("Bukittinggi", updated.getAsal());

        // Password lama salah -> ditolak
        assertThrows(IllegalArgumentException.class,
                () -> authService.changeOwnPassword(501, "salahPassword", "baru123456"));

        // Password lama benar -> berhasil & revoke JWT lama
        assertDoesNotThrow(() -> authService.changeOwnPassword(501, "penghuni123", "baru123456"));
        assertTrue(passwordEncoder.matches("baru123456", activePenghuni.getPassword()));
        verify(tokenRevocationService).revokeAllUserTokensBefore(eq(501), anyLong());
    }

    @Test
    @DisplayName("TokenRevocationService Persisten: Token yang dicabut tetap ditolak setelah restart backend")
    void testTokenRevocationPersistsAcrossRestart() {
        String storeFile = tempDir.resolve("revoked_tokens.tsv").toString();

        // Instance 1 (sebelum restart)
        TokenRevocationService beforeRestart = new TokenRevocationService();
        ReflectionTestUtils.setField(beforeRestart, "storePathConfig", storeFile);
        beforeRestart.loadFromDisk();

        String sampleJwt = "header.payload.signature-test-jwt";
        long futureExp = System.currentTimeMillis() + 3_600_000L;
        beforeRestart.revokeToken(sampleJwt, futureExp);
        beforeRestart.revokeAllUserTokensBefore(501, System.currentTimeMillis());

        assertTrue(beforeRestart.isTokenRevoked(sampleJwt));

        // Instance 2 (mensimulasikan backend restart — memori kosong, load dari disk)
        TokenRevocationService afterRestart = new TokenRevocationService();
        ReflectionTestUtils.setField(afterRestart, "storePathConfig", storeFile);
        afterRestart.loadFromDisk();

        assertTrue(afterRestart.isTokenRevoked(sampleJwt), "JWT yang di-logout harus tetap dicabut setelah restart!");
        assertTrue(afterRestart.isUserTokenRevoked(501, System.currentTimeMillis() - 5000L),
                "Batas pencabutan user harus tetap berlaku setelah restart!");
    }

    @Test
    @DisplayName("Validasi Password & JWT Secret: Tolak password kosong/whitespace dan tolak JWT_SECRET kosong/terlalu pendek")
    void testWhitespacePasswordAndJwtSecretValidation() {
        // Password baru kosong atau hanya whitespace ditolak pada reset-password & change-password
        assertThrows(IllegalArgumentException.class, () -> authService.resetPasswordWithToken("any-token", ""));
        assertThrows(IllegalArgumentException.class, () -> authService.resetPasswordWithToken("any-token", "      "));
        assertThrows(IllegalArgumentException.class, () -> authService.resetPasswordWithToken("any-token", "\t\n   \r "));
        assertThrows(IllegalArgumentException.class, () -> authService.resetPasswordWithToken("any-token", "  abc  "));

        assertThrows(IllegalArgumentException.class, () -> authService.changeOwnPassword(501, "penghuni123", "      "));
        assertThrows(IllegalArgumentException.class, () -> authService.changeOwnPassword(501, "penghuni123", "  ab  "));

        // JwtTokenProvider wajib menolak secret kosong / whitespace / kurang dari 32 byte
        JwtTokenProvider provider = new JwtTokenProvider();
        ReflectionTestUtils.setField(provider, "jwtSecret", "");
        assertThrows(IllegalStateException.class, provider::validateConfiguration);

        ReflectionTestUtils.setField(provider, "jwtSecret", "                                        ");
        assertThrows(IllegalStateException.class, provider::validateConfiguration);

        ReflectionTestUtils.setField(provider, "jwtSecret", "too-short-secret");
        assertThrows(IllegalStateException.class, provider::validateConfiguration);

        ReflectionTestUtils.setField(provider, "jwtSecret", "valid-test-signing-key-with-at-least-32-bytes");
        assertDoesNotThrow(provider::validateConfiguration);
    }

    @Test
    @DisplayName("P0 Anti-Bypass Biometrik: Login dengan isBiometric=true wajib ditolak (baik deviceId kosong, null, maupun cocok)")
    void testBiometricLoginBypassAlwaysRejected() {
        User adminNoDevice = new User();
        adminNoDevice.setId(500);
        adminNoDevice.setNim("ADM001");
        adminNoDevice.setEmail("admin@unand.ac.id");
        adminNoDevice.setRole(User.Role.Admin);
        adminNoDevice.setPassword(passwordEncoder.encode("adminPassTest"));
        adminNoDevice.setDeviceId(null);
        adminNoDevice.setIsActive(true);

        activePenghuni.setDeviceId("ANDROID_ID_A1B2C3D4");

        when(userRepository.findByEmailOrNim("admin@unand.ac.id", "admin@unand.ac.id"))
                .thenReturn(Optional.of(adminNoDevice));
        when(userRepository.findByEmailOrNim("2211521001", "2211521001"))
                .thenReturn(Optional.of(activePenghuni));

        // 1. Admin tanpa deviceId + isBiometric=true + tanpa password -> DITOLAK
        LoginRequest reqAdminBypass = new LoginRequest();
        reqAdminBypass.setIdentifier("admin@unand.ac.id");
        reqAdminBypass.setPassword(null);
        reqAdminBypass.setDeviceId(null);
        reqAdminBypass.setIsBiometric(true);
        assertThrows(RuntimeException.class, () -> authService.login(reqAdminBypass));

        // 2. Penghuni + isBiometric=true + deviceId kosong -> DITOLAK
        LoginRequest reqNoDevice = new LoginRequest();
        reqNoDevice.setIdentifier("2211521001");
        reqNoDevice.setPassword(null);
        reqNoDevice.setDeviceId("");
        reqNoDevice.setIsBiometric(true);
        assertThrows(RuntimeException.class, () -> authService.login(reqNoDevice));

        // 3. Penghuni + isBiometric=true + deviceId cocok + tanpa password -> DITOLAK
        LoginRequest reqMatchingDevice = new LoginRequest();
        reqMatchingDevice.setIdentifier("2211521001");
        reqMatchingDevice.setPassword(null);
        reqMatchingDevice.setDeviceId("ANDROID_ID_A1B2C3D4");
        reqMatchingDevice.setIsBiometric(true);
        assertThrows(RuntimeException.class, () -> authService.login(reqMatchingDevice));

        // 4. Penghuni + isBiometric=true + bahkan dengan password benar -> tetap DITOLAK (jalur biometrik nonaktif)
        LoginRequest reqBioWithPass = new LoginRequest();
        reqBioWithPass.setIdentifier("2211521001");
        reqBioWithPass.setPassword("penghuni123");
        reqBioWithPass.setDeviceId("ANDROID_ID_A1B2C3D4");
        reqBioWithPass.setIsBiometric(true);
        assertThrows(RuntimeException.class, () -> authService.login(reqBioWithPass));

        // 5. Login normal tanpa password (null / kosong) -> DITOLAK
        LoginRequest reqNullPass = new LoginRequest("2211521001", null);
        reqNullPass.setIsBiometric(false);
        assertThrows(RuntimeException.class, () -> authService.login(reqNullPass));

        LoginRequest reqEmptyPass = new LoginRequest("2211521001", "");
        reqEmptyPass.setIsBiometric(false);
        assertThrows(RuntimeException.class, () -> authService.login(reqEmptyPass));

        // Pastikan tidak ada token yang diterbitkan untuk seluruh upaya bypass di atas
        verify(tokenProvider, never()).generateAccessToken(any(User.class));
        verify(tokenProvider, never()).generateRefreshToken(any(User.class));
    }

    @Test
    @DisplayName("Login Normal & Bind/Unbind Device: Password valid berhasil, Single-Device Lock & bind/unbind tetap berfungsi")
    void testNormalPasswordLoginAndDeviceBindingUnchanged() {
        activePenghuni.setDeviceId(null);
        when(userRepository.findByEmailOrNim("2211521001", "2211521001")).thenReturn(Optional.of(activePenghuni));
        when(userRepository.findById(501)).thenReturn(Optional.of(activePenghuni));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(tokenProvider.generateAccessToken(activePenghuni)).thenReturn("mock-access-token");
        when(tokenProvider.generateRefreshToken(activePenghuni)).thenReturn("mock-refresh-token");

        // 1. Login pertama kali dengan password benar + deviceId -> berhasil & deviceId terikat
        LoginRequest firstLogin = new LoginRequest("2211521001", "penghuni123");
        firstLogin.setDeviceId("ANDROID_ID_A1B2C3D4");
        firstLogin.setIsBiometric(false);
        LoginResponse response = authService.login(firstLogin);
        assertNotNull(response);
        assertEquals("mock-access-token", response.getToken());
        assertEquals("ANDROID_ID_A1B2C3D4", activePenghuni.getDeviceId());

        // 2. Login ulang dengan password salah -> ditolak
        LoginRequest wrongPass = new LoginRequest("2211521001", "salahPassword");
        wrongPass.setDeviceId("ANDROID_ID_A1B2C3D4");
        wrongPass.setIsBiometric(false);
        assertThrows(RuntimeException.class, () -> authService.login(wrongPass));

        // 3. Login dengan password benar tetapi deviceId berbeda -> ditolak oleh Single-Device Lock
        LoginRequest otherDevice = new LoginRequest("2211521001", "penghuni123");
        otherDevice.setDeviceId("ANDROID_ID_OTHER_999");
        otherDevice.setIsBiometric(false);
        RuntimeException lockEx = assertThrows(RuntimeException.class, () -> authService.login(otherDevice));
        assertTrue(lockEx.getMessage().contains("Single-Device Lock"));

        // 4. Unbind & Bind device tetap berfungsi normal
        authService.unbindDevice(501);
        assertNull(activePenghuni.getDeviceId());
        assertEquals(Boolean.FALSE, activePenghuni.getBiometricEnabled());

        authService.bindDevice(501, "ANDROID_ID_NEW_001");
        assertEquals("ANDROID_ID_NEW_001", activePenghuni.getDeviceId());
        assertEquals(Boolean.TRUE, activePenghuni.getBiometricEnabled());
    }

    @Test
    @DisplayName("P1 Anti-Plaintext Fallback: Password plaintext & pengiriman string hash ditolak pada login dan ubah password; hanya BCrypt valid yang diterima")
    void testPlaintextPasswordFallbackRemoved_OnlyBcryptAccepted() {
        // 1. Akun legacy dengan password plaintext tersimpan di DB
        User legacyPlaintextUser = new User();
        legacyPlaintextUser.setId(509);
        legacyPlaintextUser.setNim("2211529999");
        legacyPlaintextUser.setEmail("legacy@unand.ac.id");
        legacyPlaintextUser.setRole(User.Role.Penghuni);
        legacyPlaintextUser.setPassword("plainLegacyPass");
        legacyPlaintextUser.setIsActive(true);

        when(userRepository.findByEmailOrNim("legacy@unand.ac.id", "legacy@unand.ac.id"))
                .thenReturn(Optional.of(legacyPlaintextUser));
        when(userRepository.findById(509)).thenReturn(Optional.of(legacyPlaintextUser));

        // Login memakai plaintext yang persis sama dengan kolom password -> DITOLAK & tidak auto-migrasi
        LoginRequest legacyLogin = new LoginRequest("legacy@unand.ac.id", "plainLegacyPass");
        assertThrows(RuntimeException.class, () -> authService.login(legacyLogin));
        assertEquals("plainLegacyPass", legacyPlaintextUser.getPassword());
        verify(tokenProvider, never()).generateAccessToken(legacyPlaintextUser);

        // Ubah password memakai plaintext lama -> DITOLAK
        assertThrows(IllegalArgumentException.class,
                () -> authService.changeOwnPassword(509, "plainLegacyPass", "baruAman2026"));

        // 2. Akun valid dengan hash BCrypt
        String storedBcryptHash = activePenghuni.getPassword();
        when(userRepository.findByEmailOrNim("farhan@unand.ac.id", "farhan@unand.ac.id"))
                .thenReturn(Optional.of(activePenghuni));
        when(userRepository.findById(501)).thenReturn(Optional.of(activePenghuni));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(tokenProvider.generateAccessToken(activePenghuni)).thenReturn("mock-access");
        when(tokenProvider.generateRefreshToken(activePenghuni)).thenReturn("mock-refresh");

        // Mengirim string hash BCrypt langsung sebagai input password -> DITOLAK di login & changeOwnPassword
        LoginRequest hashAsPasswordLogin = new LoginRequest("farhan@unand.ac.id", storedBcryptHash);
        assertThrows(RuntimeException.class, () -> authService.login(hashAsPasswordLogin));
        assertThrows(IllegalArgumentException.class,
                () -> authService.changeOwnPassword(501, storedBcryptHash, "baruAman2026"));

        // Login & ubah password normal dengan BCrypt -> BERHASIL dan hasil tersimpan dalam format BCrypt
        LoginResponse okLogin = authService.login(new LoginRequest("farhan@unand.ac.id", "penghuni123"));
        assertNotNull(okLogin);
        assertEquals("mock-access", okLogin.getToken());

        assertDoesNotThrow(() -> authService.changeOwnPassword(501, "penghuni123", "baruBcrypt2026"));
        assertNotEquals("baruBcrypt2026", activePenghuni.getPassword());
        assertTrue(activePenghuni.getPassword().startsWith("$2"));
        assertTrue(passwordEncoder.matches("baruBcrypt2026", activePenghuni.getPassword()));
    }
}
