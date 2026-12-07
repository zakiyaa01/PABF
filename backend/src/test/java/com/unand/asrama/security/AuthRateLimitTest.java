package com.unand.asrama.security;

import com.unand.asrama.config.SecurityConfig;
import com.unand.asrama.controller.AuthController;
import com.unand.asrama.dto.ApiResponse;
import com.unand.asrama.dto.LoginRequest;
import com.unand.asrama.dto.LoginResponse;
import com.unand.asrama.service.AuthService;
import com.unand.asrama.service.MasterDataService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AuthRateLimitTest {

    private AuthRateLimitService rateLimitService;
    private ClientIpResolver clientIpResolver;
    private AuthController authController;
    private MutableClock mutableClock;

    @Mock
    private AuthService authService;

    @Mock
    private MasterDataService masterDataService;

    private static final class MutableClock extends Clock {
        private volatile Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advanceSeconds(long seconds) {
            this.current = this.current.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        mutableClock = new MutableClock(Instant.parse("2026-12-07T15:00:00Z"));

        rateLimitService = new AuthRateLimitService();
        rateLimitService.setClock(mutableClock);
        rateLimitService.validateConfiguration();

        clientIpResolver = new ClientIpResolver();
        clientIpResolver.configureTrustedProxies("");

        authController = new AuthController();
        ReflectionTestUtils.setField(authController, "authService", authService);
        ReflectionTestUtils.setField(authController, "masterDataService", masterDataService);
        ReflectionTestUtils.setField(authController, "authRateLimitService", rateLimitService);
        ReflectionTestUtils.setField(authController, "clientIpResolver", clientIpResolver);
    }

    private MockHttpServletRequest requestFromIp(String ip) {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth");
        req.setRemoteAddr(ip);
        return req;
    }

    @Test
    @DisplayName("Login Rate Limit: Batas per IP+identifier (5/15m) & per IP (20/15m), HTTP 429 tanpa panggil AuthService, pulih setelah window")
    void testLoginRateLimitAndRecovery() {
        when(authService.login(any(LoginRequest.class))).thenThrow(new RuntimeException("Password yang Anda masukkan salah!"));

        LoginRequest badReq = new LoginRequest("farhan@unand.ac.id", "wrongPass");
        MockHttpServletRequest httpReq = requestFromIp("192.168.10.11");

        // 5 percobaan gagal pertama -> diproses (400)
        for (int i = 0; i < 5; i++) {
            ResponseEntity<ApiResponse<LoginResponse>> res = authController.login(badReq, httpReq);
            assertEquals(400, res.getStatusCode().value());
        }
        verify(authService, times(5)).login(any(LoginRequest.class));

        // Percobaan ke-6 (termasuk jika mencoba spoof X-Forwarded-For & variasi huruf besar/spasi) -> 429 & authService TIDAK dipanggil
        MockHttpServletRequest spoofHeaderReq = requestFromIp("192.168.10.11");
        spoofHeaderReq.addHeader("X-Forwarded-For", "10.0.0.99");
        ResponseEntity<ApiResponse<LoginResponse>> blocked = authController.login(
                new LoginRequest("  FARHAN@UNAND.AC.ID  ", "wrongPass"), spoofHeaderReq);
        assertEquals(429, blocked.getStatusCode().value());
        assertNotNull(blocked.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertFalse(blocked.getBody().isSuccess());
        verify(authService, times(5)).login(any(LoginRequest.class));

        // Setelah jendela waktu 15 menit (900 detik) berlalu -> pulih & login normal berhasil
        mutableClock.advanceSeconds(901);
        reset(authService);
        when(authService.login(any(LoginRequest.class))).thenReturn(new LoginResponse());
        ResponseEntity<ApiResponse<LoginResponse>> recovered = authController.login(
                new LoginRequest("farhan@unand.ac.id", "validPass"), requestFromIp("192.168.10.11"));
        assertEquals(200, recovered.getStatusCode().value());
        verify(authService, times(1)).login(any(LoginRequest.class));
    }

    @Test
    @DisplayName("Login Global Identifier Limit: Serangan distributed multi-IP terhadap 1 identifier diblokir 429 setelah 10 percobaan")
    void testLoginGlobalIdentifierLimitAcrossMultipleIps() {
        when(authService.login(any(LoginRequest.class))).thenThrow(new RuntimeException("Password yang Anda masukkan salah!"));

        // 10 IP berbeda menyerang 1 identifier dengan variasi spasi & kapitalisasi
        for (int i = 1; i <= 10; i++) {
            String variantId = (i % 2 == 0) ? "  ADMIN@UNAND.AC.ID " : "admin@unand.ac.id";
            ResponseEntity<ApiResponse<LoginResponse>> res = authController.login(
                    new LoginRequest(variantId, "guess" + i), requestFromIp("198.51.100." + i));
            assertEquals(400, res.getStatusCode().value());
        }
        verify(authService, times(10)).login(any(LoginRequest.class));

        // Percobaan ke-11 dari IP baru yang belum pernah mencoba -> tetap ditolak 429 oleh batas global per-identifier
        ResponseEntity<ApiResponse<LoginResponse>> blocked = authController.login(
                new LoginRequest("Admin@Unand.ac.id", "guess11"), requestFromIp("198.51.100.99"));
        assertEquals(429, blocked.getStatusCode().value());
        assertNotNull(blocked.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        verify(authService, times(10)).login(any(LoginRequest.class));
    }

    @Test
    @DisplayName("Login Credential Stuffing (Per IP): 20 percobaan ke akun berbeda dari 1 IP -> percobaan ke-21 ditolak 429")
    void testLoginPerIpLimitBlocksCredentialStuffing() {
        when(authService.login(any(LoginRequest.class))).thenThrow(new RuntimeException("Akun tidak ditemukan!"));
        String attackerIp = "203.0.113.55";

        for (int i = 1; i <= 20; i++) {
            ResponseEntity<ApiResponse<LoginResponse>> res = authController.login(
                    new LoginRequest("user" + i + "@unand.ac.id", "guess"), requestFromIp(attackerIp));
            assertEquals(400, res.getStatusCode().value());
        }
        verify(authService, times(20)).login(any(LoginRequest.class));

        ResponseEntity<ApiResponse<LoginResponse>> blocked = authController.login(
                new LoginRequest("user21@unand.ac.id", "guess"), requestFromIp(attackerIp));
        assertEquals(429, blocked.getStatusCode().value());
        verify(authService, times(20)).login(any(LoginRequest.class));
    }

    @Test
    @DisplayName("Forgot Password Rate Limit: Per email (3/15m) & per IP (5/15m), respons tetap generik, 429 tidak mengirim email, pulih setelah window")
    void testForgotPasswordRateLimitAntiFloodingAndGenericResponse() {
        doNothing().when(authService).requestPasswordReset(anyString());

        String expectedGeneric = "Jika alamat email terdaftar dan akun Anda aktif, instruksi pemulihan kata sandi akan dikirim ke email tersebut.";
        for (int i = 1; i <= 3; i++) {
            ResponseEntity<ApiResponse<String>> res = authController.forgotPassword(
                    Map.of("email", "target@unand.ac.id"), requestFromIp("10.1.1." + i));
            assertEquals(200, res.getStatusCode().value());
            assertEquals(expectedGeneric, res.getBody().getMessage());
        }
        verify(authService, times(3)).requestPasswordReset("target@unand.ac.id");

        ResponseEntity<ApiResponse<String>> blockedByEmail = authController.forgotPassword(
                Map.of("email", "TARGET@UNAND.AC.ID"), requestFromIp("10.1.1.9"));
        assertEquals(429, blockedByEmail.getStatusCode().value());
        assertNotNull(blockedByEmail.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertFalse(blockedByEmail.getBody().getMessage().toLowerCase().contains("terdaftar"));
        verify(authService, times(3)).requestPasswordReset(anyString());

        String floodIp = "198.51.100.7";
        for (int i = 1; i <= 5; i++) {
            ResponseEntity<ApiResponse<String>> res = authController.forgotPassword(
                    Map.of("email", "akun" + i + "@unand.ac.id"), requestFromIp(floodIp));
            assertEquals(200, res.getStatusCode().value());
        }
        verify(authService, times(8)).requestPasswordReset(anyString());

        ResponseEntity<ApiResponse<String>> blockedByIp = authController.forgotPassword(
                Map.of("email", "akun6@unand.ac.id"), requestFromIp(floodIp));
        assertEquals(429, blockedByIp.getStatusCode().value());
        verify(authService, times(8)).requestPasswordReset(anyString());

        mutableClock.advanceSeconds(901);
        ResponseEntity<ApiResponse<String>> recovered = authController.forgotPassword(
                Map.of("email", "target@unand.ac.id"), requestFromIp(floodIp));
        assertEquals(200, recovered.getStatusCode().value());
        verify(authService, times(9)).requestPasswordReset(anyString());
    }

    @Test
    @DisplayName("Reset Password Rate Limit & Logout Normal: Per token (5/15m) & per IP (10/15m) mengembalikan 429; logout tidak terganggu")
    void testResetPasswordRateLimitAndLogoutUnaffected() {
        doThrow(new IllegalArgumentException("Token reset password tidak valid!"))
                .when(authService).resetPasswordWithToken(anyString(), anyString());

        for (int i = 1; i <= 5; i++) {
            ResponseEntity<ApiResponse<String>> res = authController.resetPassword(
                    Map.of("token", "same-token-attempt", "newPassword", "newPass123"),
                    requestFromIp("172.16.0." + i));
            assertEquals(400, res.getStatusCode().value());
        }
        verify(authService, times(5)).resetPasswordWithToken(anyString(), anyString());

        ResponseEntity<ApiResponse<String>> blockedByToken = authController.resetPassword(
                Map.of("token", "same-token-attempt", "newPassword", "newPass123"),
                requestFromIp("172.16.0.99"));
        assertEquals(429, blockedByToken.getStatusCode().value());
        verify(authService, times(5)).resetPasswordWithToken(anyString(), anyString());

        String bruteIp = "203.0.113.88";
        for (int i = 1; i <= 10; i++) {
            ResponseEntity<ApiResponse<String>> res = authController.resetPassword(
                    Map.of("token", "random-guess-" + i, "newPassword", "newPass123"),
                    requestFromIp(bruteIp));
            assertEquals(400, res.getStatusCode().value());
        }
        verify(authService, times(15)).resetPasswordWithToken(anyString(), anyString());

        ResponseEntity<ApiResponse<String>> blockedByIp = authController.resetPassword(
                Map.of("token", "random-guess-11", "newPassword", "newPass123"),
                requestFromIp(bruteIp));
        assertEquals(429, blockedByIp.getStatusCode().value());
        assertNotNull(blockedByIp.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        verify(authService, times(15)).resetPasswordWithToken(anyString(), anyString());

        MockHttpServletRequest logoutReq = requestFromIp(bruteIp);
        logoutReq.addHeader("Authorization", "Bearer dummy-access");
        ResponseEntity<ApiResponse<String>> logoutRes = authController.logout(Map.of("refreshToken", "dummy-refresh"), logoutReq);
        assertEquals(200, logoutRes.getStatusCode().value());
        verify(authService, times(1)).logoutToken("dummy-access", "dummy-refresh");

        mutableClock.advanceSeconds(901);
        reset(authService);
        doNothing().when(authService).resetPasswordWithToken("valid-reset-token", "baruAman2026");
        ResponseEntity<ApiResponse<String>> resetOk = authController.resetPassword(
                Map.of("token", "valid-reset-token", "newPassword", "baruAman2026"),
                requestFromIp(bruteIp));
        assertEquals(200, resetOk.getStatusCode().value());
        verify(authService, times(1)).resetPasswordWithToken("valid-reset-token", "baruAman2026");
    }

    @Test
    @DisplayName("Trusted Proxy & X-Forwarded-For: Default aman, validasi IP/CIDR, walk kanan-ke-kiri, dan anti-spoofing klien non-proxy")
    void testTrustedProxyCidrAndXffSpoofingProtection() {
        // 1. Default (trusted-proxies kosong): X-Forwarded-For selalu diabaikan
        MockHttpServletRequest directWithSpoof = requestFromIp("198.51.100.9");
        directWithSpoof.addHeader("X-Forwarded-For", "1.2.3.4");
        assertEquals("198.51.100.9", clientIpResolver.resolveClientIp(directWithSpoof));

        // 2. Konfigurasi trusted proxy CIDR IPv4 & IP tunggal
        clientIpResolver.configureTrustedProxies("10.0.0.0/8, 172.16.0.5");

        // Klien BUKAN trusted proxy mengirim X-Forwarded-For palsu -> tetap diabaikan
        assertEquals("198.51.100.9", clientIpResolver.resolveClientIp(directWithSpoof));

        // Request via 1 trusted proxy (10.20.30.40) dengan klien menyuntikkan IP spoof (1.2.3.4) di kiri -> ambil IP asli di kanan (203.0.113.50)
        MockHttpServletRequest viaOneProxy = requestFromIp("10.20.30.40");
        viaOneProxy.addHeader("X-Forwarded-For", "1.2.3.4, 203.0.113.50");
        assertEquals("203.0.113.50", clientIpResolver.resolveClientIp(viaOneProxy));

        // Request via 2 trusted proxies (10.20.30.40 -> 172.16.0.5) -> melewati kedua trusted proxy & ambil 203.0.113.50
        MockHttpServletRequest viaTwoProxies = requestFromIp("10.20.30.40");
        viaTwoProxies.addHeader("X-Forwarded-For", "1.2.3.4, 203.0.113.50, 172.16.0.5");
        assertEquals("203.0.113.50", clientIpResolver.resolveClientIp(viaTwoProxies));

        // Header XFF mengandung nilai bukan IP -> hentikan traversal secara aman & tidak memakai string palsu
        MockHttpServletRequest malformedXff = requestFromIp("10.20.30.40");
        malformedXff.addHeader("X-Forwarded-For", "203.0.113.50, invalid-host");
        assertEquals("10.20.30.40", clientIpResolver.resolveClientIp(malformedXff));

        // Konfigurasi trusted proxy invalid -> gagal fail-fast saat startup
        assertThrows(IllegalStateException.class, () -> clientIpResolver.configureTrustedProxies("10.0.0.0/99"));
        assertThrows(IllegalStateException.class, () -> clientIpResolver.configureTrustedProxies("not-an-ip"));
    }

    @Test
    @DisplayName("Hard Cap & Anti Memory Exhaustion: Map tidak melampaui maxTrackedBuckets, tidak menghapus bucket aktif, & fail-closed 429")
    void testHardCapPreventsMemoryExhaustionAndPreservesActiveBuckets() {
        ReflectionTestUtils.setField(rateLimitService, "maxTrackedBuckets", 6);
        ReflectionTestUtils.setField(rateLimitService, "cleanupIntervalSeconds", 30L);
        rateLimitService.validateConfiguration();

        // 2 panggilan login dengan IP & identifier berbeda -> membuat 6 bucket aktif (3 bucket per panggilan)
        assertTrue(rateLimitService.checkAndConsumeLogin("192.0.2.1", "userA@unand.ac.id").isAllowed());
        assertTrue(rateLimitService.checkAndConsumeLogin("192.0.2.2", "userB@unand.ac.id").isAllowed());
        assertEquals(6, rateLimitService.getTrackedBucketCount());

        // Panggilan ke-3 dengan IP & identifier baru -> kapasitas penuh, DITOLAK (fail-closed) dan map tetap <= 6
        AuthRateLimitService.RateLimitDecision capBlocked =
                rateLimitService.checkAndConsumeLogin("192.0.2.3", "userC@unand.ac.id");
        assertFalse(capBlocked.isAllowed());
        assertTrue(capBlocked.getRetryAfterSeconds() >= 1L);
        assertEquals(6, rateLimitService.getTrackedBucketCount(), "Ukuran map tidak boleh melampaui hard cap");

        // Bucket aktif yang sudah terdaftar (192.0.2.1 / userA) TIDAK terhapus dan tetap dihitung secara akurat (sisa 4 percobaan)
        for (int i = 0; i < 4; i++) {
            assertTrue(rateLimitService.checkAndConsumeLogin("192.0.2.1", "userA@unand.ac.id").isAllowed());
        }
        assertFalse(rateLimitService.checkAndConsumeLogin("192.0.2.1", "userA@unand.ac.id").isAllowed(),
                "Bucket aktif tidak boleh ter-evict saat kapasitas penuh");

        // Setelah jendela waktu 15 menit berlalu -> cleanup membebaskan bucket expired & user baru kembali diterima
        mutableClock.advanceSeconds(901);
        assertTrue(rateLimitService.checkAndConsumeLogin("192.0.2.3", "userC@unand.ac.id").isAllowed());
        assertTrue(rateLimitService.getTrackedBucketCount() <= 6);
    }

    @Test
    @DisplayName("Validasi Konfigurasi & CORS Retry-After: Menolak nilai <= 0 dan mengekspos Retry-After di CORS")
    void testInvalidConfigRejectedAndCorsExposesRetryAfter() {
        String[] positiveFields = {
                "windowSeconds", "loginMaxPerAccount", "loginMaxPerIdentifierGlobal", "loginMaxPerIp",
                "forgotMaxPerEmail", "forgotMaxPerIp", "resetMaxPerToken", "resetMaxPerIp",
                "maxTrackedBuckets", "cleanupIntervalSeconds"
        };

        for (String field : positiveFields) {
            AuthRateLimitService svcZero = new AuthRateLimitService();
            AuthRateLimitService svcNeg = new AuthRateLimitService();
            if (field.endsWith("Seconds")) {
                ReflectionTestUtils.setField(svcZero, field, 0L);
                ReflectionTestUtils.setField(svcNeg, field, -5L);
            } else {
                ReflectionTestUtils.setField(svcZero, field, 0);
                ReflectionTestUtils.setField(svcNeg, field, -5);
            }
            assertThrows(IllegalStateException.class, svcZero::validateConfiguration,
                    "Field " + field + "=0 wajib ditolak");
            assertThrows(IllegalStateException.class, svcNeg::validateConfiguration,
                    "Field " + field + "<0 wajib ditolak");
        }

        // Pastikan CORS ExposedHeaders menyertakan Retry-After
        SecurityConfig securityConfig = new SecurityConfig();
        ReflectionTestUtils.setField(securityConfig, "allowedOriginsConfig", "http://localhost:5173");
        CorsConfigurationSource source = securityConfig.corsConfigurationSource();
        CorsConfiguration cors = source.getCorsConfiguration(new MockHttpServletRequest("POST", "/api/auth/login"));
        assertNotNull(cors);
        assertNotNull(cors.getExposedHeaders());
        assertTrue(cors.getExposedHeaders().contains("Retry-After"));
    }

    @Test
    @DisplayName("Konkurensi Multi-Thread (Anti Orphaned Bucket & Deadlock): 16 thread paralel konsisten tepat 5 allow + 11 block & aman terhadap cleanup/reset paralel")
    void testConcurrentConsumeResetAndCleanupNoOrphanedBucketOrDeadlock() throws Exception {
        // Bagian A: 16 thread serentak pada 1 IP + 1 identifier (limit akun = 5) -> HARUS tepat 5 allow, 11 block
        int totalThreads = 16;
        ExecutorService execA = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch readyA = new CountDownLatch(totalThreads);
        CountDownLatch startA = new CountDownLatch(1);
        CountDownLatch doneA = new CountDownLatch(totalThreads);
        AtomicInteger allowedA = new AtomicInteger(0);
        AtomicInteger blockedA = new AtomicInteger(0);
        AtomicBoolean unexpectedError = new AtomicBoolean(false);

        try {
            for (int i = 0; i < totalThreads; i++) {
                execA.submit(() -> {
                    readyA.countDown();
                    try {
                        startA.await(5, TimeUnit.SECONDS);
                        AuthRateLimitService.RateLimitDecision d =
                                rateLimitService.checkAndConsumeLogin("192.168.50.1", "concurrent@unand.ac.id");
                        if (d.isAllowed()) {
                            allowedA.incrementAndGet();
                        } else {
                            blockedA.incrementAndGet();
                        }
                    } catch (Throwable t) {
                        unexpectedError.set(true);
                    } finally {
                        doneA.countDown();
                    }
                });
            }
            assertTrue(readyA.await(5, TimeUnit.SECONDS));
            startA.countDown();
            assertTrue(doneA.await(10, TimeUnit.SECONDS));
        } finally {
            execA.shutdownNow();
        }

        assertFalse(unexpectedError.get(), "Tidak boleh ada exception saat consume paralel");
        assertEquals(5, allowedA.get(), "Tepat 5 request paralel yang boleh lolos sesuai batas akun");
        assertEquals(totalThreads - 5, blockedA.get(), "Seluruh request paralel berlebih harus diblokir");

        // Bagian B: Stress test campuran consume + reset + cleanup secara bersamaan (anti deadlock & orphaned bucket)
        ExecutorService execB = Executors.newFixedThreadPool(8);
        CountDownLatch doneB = new CountDownLatch(8);
        AtomicBoolean stressError = new AtomicBoolean(false);

        try {
            for (int t = 0; t < 8; t++) {
                final int worker = t;
                execB.submit(() -> {
                    try {
                        for (int iter = 0; iter < 50; iter++) {
                            String ip = "10.99.0." + ((worker + iter) % 4);
                            String id = "acct" + (iter % 3) + "@unand.ac.id";
                            if (worker % 3 == 0) {
                                rateLimitService.checkAndConsumeLogin(ip, id);
                            } else if (worker % 3 == 1) {
                                rateLimitService.resetLoginAccountLimit(ip, id);
                                rateLimitService.checkAndConsumeForgotPassword(ip, id);
                            } else {
                                rateLimitService.forceCleanupForTest();
                                rateLimitService.checkAndConsumeResetPassword(ip, "tok-" + (iter % 3));
                            }
                        }
                    } catch (Throwable th) {
                        stressError.set(true);
                    } finally {
                        doneB.countDown();
                    }
                });
            }
            assertTrue(doneB.await(15, TimeUnit.SECONDS), "Tidak boleh terjadi deadlock pada operasi consume/reset/cleanup paralel");
        } finally {
            execB.shutdownNow();
        }

        assertFalse(stressError.get(), "Tidak boleh ada error pada stress test paralel");
        assertEquals(rateLimitService.getTrackedBucketCount(), rateLimitService.getTrackedBucketCounterForTest(),
                "trackedBucketCount wajib selalu konsisten dengan buckets.size() setelah stress test paralel");
    }

    @Test
    @DisplayName("Partial Bucket Allocation Rollback: Kapasitas tidak cukup untuk 3 bucket tidak meninggalkan bucket kosong & counter tetap konsisten")
    void testPartialBucketAllocationRollbackAndCounterConsistency() throws Exception {
        ReflectionTestUtils.setField(rateLimitService, "maxTrackedBuckets", 5);
        ReflectionTestUtils.setField(rateLimitService, "cleanupIntervalSeconds", 30L);
        rateLimitService.validateConfiguration();

        // 1 login membuat tepat 3 bucket (ip, acct, id) -> tersisa 2 slot
        assertTrue(rateLimitService.checkAndConsumeLogin("192.0.2.10", "user1@unand.ac.id").isAllowed());
        assertEquals(3, rateLimitService.getTrackedBucketCount());
        assertEquals(3, rateLimitService.getTrackedBucketCounterForTest());

        // Login ke-2 membutuhkan 3 bucket baru sedangkan hanya tersisa 2 slot -> wajib fail-closed 429
        // dan TIDAK boleh meninggalkan 1-2 bucket kosong di dalam map
        AuthRateLimitService.RateLimitDecision blocked =
                rateLimitService.checkAndConsumeLogin("192.0.2.11", "user2@unand.ac.id");
        assertFalse(blocked.isAllowed());
        assertEquals(3, rateLimitService.getTrackedBucketCount(),
                "Tidak boleh ada partial empty bucket tertinggal saat kapasitas kurang untuk 1 request penuh");
        assertEquals(3, rateLimitService.getTrackedBucketCounterForTest(),
                "trackedBucketCount wajib tetap sama dengan buckets.size()");

        // Uji paralel mendekati hard cap (cap=7, sudah terisi 3 -> hanya muat maksimal 1 login baru lagi = 6 bucket)
        ReflectionTestUtils.setField(rateLimitService, "maxTrackedBuckets", 7);
        int workers = 10;
        ExecutorService exec = Executors.newFixedThreadPool(workers);
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(workers);
        AtomicInteger allowed = new AtomicInteger(0);
        AtomicBoolean error = new AtomicBoolean(false);

        try {
            for (int i = 0; i < workers; i++) {
                final int idx = i;
                exec.submit(() -> {
                    ready.countDown();
                    try {
                        start.await(5, TimeUnit.SECONDS);
                        AuthRateLimitService.RateLimitDecision d =
                                rateLimitService.checkAndConsumeLogin("198.51.100." + (idx + 1), "race" + idx + "@unand.ac.id");
                        if (d.isAllowed()) {
                            allowed.incrementAndGet();
                        }
                    } catch (Throwable t) {
                        error.set(true);
                    } finally {
                        done.countDown();
                    }
                });
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertTrue(done.await(10, TimeUnit.SECONDS));
        } finally {
            exec.shutdownNow();
        }

        assertFalse(error.get(), "Tidak boleh ada exception saat alokasi paralel dekat hard cap");
        assertTrue(allowed.get() <= 1, "Hanya maksimal 1 login baru (3 bucket) yang muat di sisa 4 slot");
        assertTrue(rateLimitService.getTrackedBucketCount() <= 7, "Ukuran map tidak boleh melebihi hard cap");
        assertEquals(rateLimitService.getTrackedBucketCount(), rateLimitService.getTrackedBucketCounterForTest(),
                "trackedBucketCount wajib selalu konsisten dengan buckets.size() setelah rollback paralel");

        // Bucket aktif awal (user1) tetap utuh dan tidak ter-evict (sisa 4 percobaan lagi dari limit 5)
        for (int i = 0; i < 4; i++) {
            assertTrue(rateLimitService.checkAndConsumeLogin("192.0.2.10", "user1@unand.ac.id").isAllowed());
        }
        assertFalse(rateLimitService.checkAndConsumeLogin("192.0.2.10", "user1@unand.ac.id").isAllowed());
    }

    @Test
    @DisplayName("Anti Hard-Cap DoS Identifier Acak: IP yang sudah terblokir tidak boleh membuat bucket identifier/email/token baru")
    void testBlockedIpRandomIdentifierFloodDoesNotConsumeMapCapacity() {
        ReflectionTestUtils.setField(rateLimitService, "loginMaxPerIp", 3);
        ReflectionTestUtils.setField(rateLimitService, "forgotMaxPerIp", 2);
        ReflectionTestUtils.setField(rateLimitService, "resetMaxPerIp", 2);
        ReflectionTestUtils.setField(rateLimitService, "maxTrackedBuckets", 50);
        rateLimitService.validateConfiguration();

        // 1. Login flood: 3 percobaan awal lolos -> membentuk 1 ip + 3 acct + 3 id = 7 bucket
        String attackerLoginIp = "203.0.113.200";
        for (int i = 1; i <= 3; i++) {
            assertTrue(rateLimitService.checkAndConsumeLogin(attackerLoginIp, "seed" + i + "@unand.ac.id").isAllowed());
        }
        assertEquals(7, rateLimitService.getTrackedBucketCount());
        assertEquals(7, rateLimitService.getTrackedBucketCounterForTest());

        // 40 request berikutnya dari IP yang sudah melewati limit dengan 40 identifier acak baru -> semua 429 & 0 bucket baru
        for (int i = 1; i <= 40; i++) {
            assertFalse(rateLimitService.checkAndConsumeLogin(attackerLoginIp, "random-dos-" + i + "@unand.ac.id").isAllowed());
        }
        assertEquals(7, rateLimitService.getTrackedBucketCount(),
                "Request login yang ditolak oleh limit IP tidak boleh menambah kapasitas map dengan bucket identifier baru");
        assertEquals(7, rateLimitService.getTrackedBucketCounterForTest());

        // 2. Forgot-password flood: 2 percobaan lolos (+1 ip +2 email = 10 bucket), 20 email acak berikutnya -> 0 bucket baru
        String attackerForgotIp = "203.0.113.201";
        for (int i = 1; i <= 2; i++) {
            assertTrue(rateLimitService.checkAndConsumeForgotPassword(attackerForgotIp, "mail" + i + "@unand.ac.id").isAllowed());
        }
        assertEquals(10, rateLimitService.getTrackedBucketCount());
        for (int i = 1; i <= 20; i++) {
            assertFalse(rateLimitService.checkAndConsumeForgotPassword(attackerForgotIp, "flood-mail-" + i + "@unand.ac.id").isAllowed());
        }
        assertEquals(10, rateLimitService.getTrackedBucketCount(),
                "Request forgot-password yang ditolak tidak boleh membuat bucket email baru");
        assertEquals(10, rateLimitService.getTrackedBucketCounterForTest());

        // 3. Reset-password flood: 2 percobaan lolos (+1 ip +2 token = 13 bucket), 20 token acak berikutnya -> 0 bucket baru
        String attackerResetIp = "203.0.113.202";
        for (int i = 1; i <= 2; i++) {
            assertTrue(rateLimitService.checkAndConsumeResetPassword(attackerResetIp, "tok-seed-" + i).isAllowed());
        }
        assertEquals(13, rateLimitService.getTrackedBucketCount());
        for (int i = 1; i <= 20; i++) {
            assertFalse(rateLimitService.checkAndConsumeResetPassword(attackerResetIp, "tok-flood-" + i).isAllowed());
        }
        assertEquals(13, rateLimitService.getTrackedBucketCount(),
                "Request reset-password yang ditolak tidak boleh membuat bucket token baru");
        assertEquals(13, rateLimitService.getTrackedBucketCounterForTest());

        // Pengguna sah dari IP lain tetap dapat login karena hard cap tidak terkuras oleh flood penyerang
        assertTrue(rateLimitService.checkAndConsumeLogin("198.51.100.10", "sah@unand.ac.id").isAllowed());
        assertEquals(16, rateLimitService.getTrackedBucketCount());
        assertEquals(16, rateLimitService.getTrackedBucketCounterForTest());
    }

    @Test
    @DisplayName("Multi-Header X-Forwarded-For & Spoofing: Membaca seluruh header XFF dan menelusuri kanan-ke-kiri dengan aman")
    void testMultiHeaderXForwardedForAndSpoofing() {
        clientIpResolver.configureTrustedProxies("10.0.0.0/8, 172.16.0.5");

        // 1. Penyerang menyisipkan header XFF pertama palsu (1.2.3.4), reverse proxy menambahkan header XFF kedua (203.0.113.77)
        MockHttpServletRequest multiHeaderSpoof = requestFromIp("10.20.30.40");
        multiHeaderSpoof.addHeader("X-Forwarded-For", "1.2.3.4");
        multiHeaderSpoof.addHeader("X-Forwarded-For", "203.0.113.77");
        assertEquals("203.0.113.77", clientIpResolver.resolveClientIp(multiHeaderSpoof),
                "Multi-header XFF wajib menggabungkan semua header dan mengambil hop valid paling kanan di luar trusted proxy");

        // 2. Multi-header dengan rantai multi-proxy (header 1 spoof, header 2 IP klien asli, header 3 proxy tepercaya ke-2)
        MockHttpServletRequest multiHeaderChain = requestFromIp("10.20.30.40");
        multiHeaderChain.addHeader("X-Forwarded-For", "1.2.3.4, 9.9.9.9");
        multiHeaderChain.addHeader("X-Forwarded-For", "203.0.113.88");
        multiHeaderChain.addHeader("X-Forwarded-For", "172.16.0.5");
        assertEquals("203.0.113.88", clientIpResolver.resolveClientIp(multiHeaderChain));

        // 3. Klien non-proxy mengirim multi-header XFF -> seluruh header diabaikan, tetap pakai remoteAddr
        MockHttpServletRequest untrustedMultiHeader = requestFromIp("198.51.100.44");
        untrustedMultiHeader.addHeader("X-Forwarded-For", "1.2.3.4");
        untrustedMultiHeader.addHeader("X-Forwarded-For", "203.0.113.77");
        assertEquals("198.51.100.44", clientIpResolver.resolveClientIp(untrustedMultiHeader));

        // 4. Hop tidak valid di header kedua atau trailing comma -> hentikan traversal dengan aman ke trusted hop terakhir
        MockHttpServletRequest malformedSecondHeader = requestFromIp("10.20.30.40");
        malformedSecondHeader.addHeader("X-Forwarded-For", "203.0.113.77");
        malformedSecondHeader.addHeader("X-Forwarded-For", "evil-host");
        assertEquals("10.20.30.40", clientIpResolver.resolveClientIp(malformedSecondHeader));

        MockHttpServletRequest trailingCommaHeader = requestFromIp("10.20.30.40");
        trailingCommaHeader.addHeader("X-Forwarded-For", "203.0.113.77,");
        assertEquals("10.20.30.40", clientIpResolver.resolveClientIp(trailingCommaHeader));
    }

    @Test
    @DisplayName("Validasi Ketat IPv4, IPv6, IPv6-Mapped IPv4, dan CIDR (Valid & Invalid termasuk trailing slash)")
    void testIpv4Ipv6Ipv4MappedAndCidrValidation() {
        // 1. Valid IPv4, IPv6, dan CIDR IPv6
        clientIpResolver.configureTrustedProxies("10.0.0.0/8, 2001:db8:1::/48, ::1/128");

        // Proxy IPv6 tepercaya meneruskan klien IPv6 (bentuk terkompresi maupun penuh harus menghasilkan canonical yang sama)
        MockHttpServletRequest ipv6Short = requestFromIp("2001:db8:1::5");
        ipv6Short.addHeader("X-Forwarded-For", "2001:db8:2::42");
        MockHttpServletRequest ipv6Expanded = requestFromIp("2001:0db8:0001:0000:0000:0000:0000:0005");
        ipv6Expanded.addHeader("X-Forwarded-For", "2001:0db8:0002:0000:0000:0000:0000:0042");
        String resolvedShort = clientIpResolver.resolveClientIp(ipv6Short);
        String resolvedExpanded = clientIpResolver.resolveClientIp(ipv6Expanded);
        assertEquals("2001:db8:2:0:0:0:0:42", resolvedShort);
        assertEquals(resolvedShort, resolvedExpanded, "Representasi IPv6 berbeda untuk alamat sama harus kanonik identik");

        // Loopback IPv6 [::1] dan IPv4-mapped loopback ::ffff:127.0.0.1 dinormalisasi ke 127.0.0.1
        assertEquals("127.0.0.1", clientIpResolver.resolveClientIp(requestFromIp("[::1]")));
        assertEquals("127.0.0.1", clientIpResolver.resolveClientIp(requestFromIp("::ffff:127.0.0.1")));
        assertNotNull(ClientIpResolver.parseIpLiteral("fe80::1%eth0"));

        // 2. IPv6-mapped IPv4 cocok dengan CIDR IPv4 (10.0.0.0/8)
        MockHttpServletRequest mappedProxyReq = requestFromIp("::ffff:10.20.30.40");
        mappedProxyReq.addHeader("X-Forwarded-For", "::ffff:203.0.113.55");
        assertEquals("203.0.113.55", clientIpResolver.resolveClientIp(mappedProxyReq));

        // 3. CIDR IPv6-mapped IPv4 (::ffff:10.0.0.0/104) cocok dengan proxy IPv4 maupun ::ffff:10.x.x.x
        clientIpResolver.configureTrustedProxies("::ffff:10.0.0.0/104");
        MockHttpServletRequest ipv4ViaMappedCidr = requestFromIp("10.20.30.40");
        ipv4ViaMappedCidr.addHeader("X-Forwarded-For", "203.0.113.66");
        assertEquals("203.0.113.66", clientIpResolver.resolveClientIp(ipv4ViaMappedCidr));

        // 4. CIDR dan literal IP tidak valid wajib ditolak (termasuk trailing slash "10.0.0.0/")
        String[] invalidCidrs = {
                "10.0.0.0/",
                "2001:db8::/",
                "/24",
                "/",
                "10.0.0.0/24/8",
                "10.0.0.0/33",
                "10.0.0.0/-1",
                "10.0.0.0/+8",
                "10.0.0.0/abc",
                "2001:db8::/129",
                "10.0.0.256",
                "010.0.0.1",
                "10.0.0.1:8080",
                ":::",
                "2001:db8:::1",
                "2001::db8::1",
                "1:2:3:4:5:6:7::8",
                "2001:db800::1",
                "::ffff:999.0.0.1",
                "fe80::1%",
                "[10.0.0.1]",
                "10.0.0.1%eth0",
                "localhost"
        };
        for (String invalid : invalidCidrs) {
            assertThrows(IllegalStateException.class,
                    () -> clientIpResolver.configureTrustedProxies(invalid),
                    "Konfigurasi trusted proxy invalid wajib ditolak: '" + invalid + "'");
        }
    }
}
