package com.unand.asrama.service;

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
}
