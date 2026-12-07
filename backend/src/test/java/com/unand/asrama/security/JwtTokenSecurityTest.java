package com.unand.asrama.security;

import com.unand.asrama.dto.LoginRequest;
import com.unand.asrama.dto.LoginResponse;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.PasswordResetTokenRepository;
import com.unand.asrama.repository.UserRepository;
import com.unand.asrama.service.AuthService;
import com.unand.asrama.service.PasswordResetDeliveryService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwtTokenSecurityTest {

    private static final String TEST_SIGNING_KEY = "unit-test-only-jwt-signing-key-minimum-32-bytes-long";

    private JwtTokenProvider tokenProvider;
    private TokenRevocationService tokenRevocationService;
    private JwtAuthenticationFilter jwtAuthenticationFilter;
    private AuthService authService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Mock
    private PasswordResetDeliveryService passwordResetDeliveryService;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @TempDir
    Path tempDir;

    private User activeUser;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        SecurityContextHolder.clearContext();

        tokenProvider = new JwtTokenProvider();
        ReflectionTestUtils.setField(tokenProvider, "jwtSecret", TEST_SIGNING_KEY);
        ReflectionTestUtils.setField(tokenProvider, "jwtAccessExpirationMs", 7_200_000L);
        ReflectionTestUtils.setField(tokenProvider, "jwtRefreshExpirationMs", 604_800_000L);
        tokenProvider.validateConfiguration();

        tokenRevocationService = new TokenRevocationService();
        ReflectionTestUtils.setField(tokenRevocationService, "storePathConfig",
                tempDir.resolve("revoked_tokens.tsv").toString());
        tokenRevocationService.loadFromDisk();

        jwtAuthenticationFilter = new JwtAuthenticationFilter();
        ReflectionTestUtils.setField(jwtAuthenticationFilter, "tokenProvider", tokenProvider);
        ReflectionTestUtils.setField(jwtAuthenticationFilter, "userRepository", userRepository);
        ReflectionTestUtils.setField(jwtAuthenticationFilter, "tokenRevocationService", tokenRevocationService);

        authService = new AuthService();
        ReflectionTestUtils.setField(authService, "userRepository", userRepository);
        ReflectionTestUtils.setField(authService, "passwordResetTokenRepository", passwordResetTokenRepository);
        ReflectionTestUtils.setField(authService, "passwordEncoder", passwordEncoder);
        ReflectionTestUtils.setField(authService, "tokenProvider", tokenProvider);
        ReflectionTestUtils.setField(authService, "tokenRevocationService", tokenRevocationService);
        ReflectionTestUtils.setField(authService, "passwordResetDeliveryService", passwordResetDeliveryService);
        ReflectionTestUtils.setField(authService, "jwtAccessExpirationMs", 7_200_000L);

        activeUser = new User();
        activeUser.setId(701);
        activeUser.setNim("2211521001");
        activeUser.setNama("Muhammad Farhan");
        activeUser.setEmail("farhan@unand.ac.id");
        activeUser.setRole(User.Role.Penghuni);
        activeUser.setPassword(passwordEncoder.encode("penghuni123"));
        activeUser.setIsActive(true);

        when(userRepository.findById(701)).thenReturn(Optional.of(activeUser));
        when(userRepository.findByEmail("farhan@unand.ac.id")).thenReturn(Optional.of(activeUser));
        when(userRepository.findByEmailOrNim("farhan@unand.ac.id", "farhan@unand.ac.id"))
                .thenReturn(Optional.of(activeUser));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Token Typing & Uniqueness: Access dan Refresh token memiliki tokenType terpisah serta jti unik")
    void testTokenTypingAndUniqueness() {
        String access1 = tokenProvider.generateAccessToken(activeUser);
        String access2 = tokenProvider.generateAccessToken(activeUser);
        String refresh1 = tokenProvider.generateRefreshToken(activeUser);
        String refresh2 = tokenProvider.generateRefreshToken(activeUser);

        assertTrue(tokenProvider.isAccessToken(access1));
        assertFalse(tokenProvider.isRefreshToken(access1));
        assertEquals(JwtTokenProvider.TOKEN_TYPE_ACCESS, tokenProvider.getTokenTypeFromToken(access1));

        assertTrue(tokenProvider.isRefreshToken(refresh1));
        assertFalse(tokenProvider.isAccessToken(refresh1));
        assertEquals(JwtTokenProvider.TOKEN_TYPE_REFRESH, tokenProvider.getTokenTypeFromToken(refresh1));

        assertNotEquals(access1, access2, "Setiap Access Token harus memiliki jti unik");
        assertNotEquals(refresh1, refresh2, "Setiap Refresh Token harus memiliki jti unik untuk rotasi");
    }

    @Test
    @DisplayName("JwtAuthenticationFilter: Menerima Access Token, menolak Refresh Token dan token tanpa tokenType (401)")
    void testFilterAcceptsOnlyAccessToken() throws Exception {
        String accessToken = tokenProvider.generateAccessToken(activeUser);
        String refreshToken = tokenProvider.generateRefreshToken(activeUser);

        // 1. Access Token valid -> diterima & SecurityContext terisi
        MockHttpServletRequest okReq = new MockHttpServletRequest("GET", "/api/auth/me");
        okReq.addHeader("Authorization", "Bearer " + accessToken);
        MockHttpServletResponse okRes = new MockHttpServletResponse();
        FilterChain okChain = mock(FilterChain.class);

        jwtAuthenticationFilter.doFilterInternal(okReq, okRes, okChain);
        verify(okChain).doFilter(okReq, okRes);
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals(701, okReq.getAttribute("authenticatedUserId"));

        // 2. Refresh Token dipakai sebagai Bearer token -> ditolak 401 & filter chain tidak dilanjutkan
        SecurityContextHolder.clearContext();
        MockHttpServletRequest refReq = new MockHttpServletRequest("GET", "/api/auth/me");
        refReq.addHeader("Authorization", "Bearer " + refreshToken);
        MockHttpServletResponse refRes = new MockHttpServletResponse();
        FilterChain refChain = mock(FilterChain.class);

        jwtAuthenticationFilter.doFilterInternal(refReq, refRes, refChain);
        assertEquals(401, refRes.getStatus());
        verify(refChain, never()).doFilter(any(), any());
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        // 3. Token valid secara tanda tangan tetapi tanpa klaim tokenType -> ditolak 401
        SecurityContextHolder.clearContext();
        String untypedJwt = Jwts.builder()
                .setSubject(activeUser.getEmail())
                .claim("id", activeUser.getId())
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + 60_000L))
                .signWith(Keys.hmacShaKeyFor(TEST_SIGNING_KEY.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
                .compact();

        MockHttpServletRequest untypedReq = new MockHttpServletRequest("GET", "/api/auth/me");
        untypedReq.addHeader("Authorization", "Bearer " + untypedJwt);
        MockHttpServletResponse untypedRes = new MockHttpServletResponse();
        FilterChain untypedChain = mock(FilterChain.class);

        jwtAuthenticationFilter.doFilterInternal(untypedReq, untypedRes, untypedChain);
        assertEquals(401, untypedRes.getStatus());
        verify(untypedChain, never()).doFilter(any(), any());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    @DisplayName("Endpoint Refresh: Menolak Access Token, menerima Refresh Token, & melakukan rotasi (token lama dicabut lintas restart)")
    void testRefreshRejectsAccessTokenAndRotatesRefreshToken() {
        LoginRequest loginReq = new LoginRequest("farhan@unand.ac.id", "penghuni123");
        LoginResponse loginRes = authService.login(loginReq);
        String initialAccess = loginRes.getToken();
        String initialRefresh = loginRes.getRefreshToken();

        // 1. Access Token dikirim ke refreshToken() -> DITOLAK
        RuntimeException accessEx = assertThrows(RuntimeException.class,
                () -> authService.refreshToken(initialAccess));
        assertTrue(accessEx.getMessage().contains("Refresh Token"));

        // 2. Refresh Token valid -> BERHASIL & menghasilkan pasangan token baru yang berbeda
        LoginResponse rotated1 = authService.refreshToken(initialRefresh);
        assertNotNull(rotated1.getToken());
        assertNotNull(rotated1.getRefreshToken());
        assertNotEquals(initialRefresh, rotated1.getRefreshToken());
        assertTrue(tokenProvider.isAccessToken(rotated1.getToken()));
        assertTrue(tokenProvider.isRefreshToken(rotated1.getRefreshToken()));

        // 3. Refresh Token lama tidak boleh dipakai ulang (sebelum maupun sesudah simulasi restart)
        RuntimeException replayEx = assertThrows(RuntimeException.class,
                () -> authService.refreshToken(initialRefresh));
        assertTrue(replayEx.getMessage().contains("dicabut") || replayEx.getMessage().contains("digunakan"));

        tokenRevocationService.loadFromDisk();
        assertThrows(RuntimeException.class, () -> authService.refreshToken(initialRefresh),
                "Refresh token lama hasil rotasi harus tetap ditolak setelah restart backend");

        // 4. Refresh Token baru masih dapat dipakai untuk rotasi berikutnya
        LoginResponse rotated2 = authService.refreshToken(rotated1.getRefreshToken());
        assertNotNull(rotated2.getToken());
        assertNotEquals(rotated1.getRefreshToken(), rotated2.getRefreshToken());
    }

    @Test
    @DisplayName("Logout & Revokasi: Logout mencabut Access Token dan Refresh Token secara persisten")
    void testLogoutRevokesBothAccessAndRefreshTokens() throws Exception {
        LoginResponse loginRes = authService.login(new LoginRequest("farhan@unand.ac.id", "penghuni123"));
        String accessToken = loginRes.getToken();
        String refreshToken = loginRes.getRefreshToken();

        authService.logoutToken(accessToken, refreshToken);

        // Simulasikan restart backend (reload revocation store dari disk)
        tokenRevocationService.loadFromDisk();

        // Access Token yang sudah di-logout ditolak 401 oleh filter
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/auth/me");
        req.addHeader("Authorization", "Bearer " + accessToken);
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        jwtAuthenticationFilter.doFilterInternal(req, res, chain);
        assertEquals(401, res.getStatus());
        verify(chain, never()).doFilter(any(), any());

        // Refresh Token yang sudah di-logout ditolak oleh refreshToken()
        assertThrows(RuntimeException.class, () -> authService.refreshToken(refreshToken));
    }

    @Test
    @DisplayName("Concurrent Refresh (Anti-Race Condition): Dari 8 request paralel dengan token sama, tepat 1 berhasil dan 7 ditolak")
    void testConcurrentRefreshWithSameTokenAllowsOnlyOneSuccess() throws Exception {
        LoginResponse loginRes = authService.login(new LoginRequest("farhan@unand.ac.id", "penghuni123"));
        String sharedRefreshToken = loginRes.getRefreshToken();

        // Simulasikan latensi DB I/O agar seluruh thread masuk bersamaan ke celah check-vs-consume
        when(userRepository.findById(701)).thenAnswer(inv -> {
            Thread.sleep(30);
            return Optional.of(activeUser);
        });

        int threadCount = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);
        List<LoginResponse> successfulResponses = Collections.synchronizedList(new ArrayList<>());

        try {
            for (int i = 0; i < threadCount; i++) {
                executor.submit(() -> {
                    readyLatch.countDown();
                    try {
                        startLatch.await(5, TimeUnit.SECONDS);
                        LoginResponse res = authService.refreshToken(sharedRefreshToken);
                        successfulResponses.add(res);
                        successCount.incrementAndGet();
                    } catch (RuntimeException ex) {
                        failureCount.incrementAndGet();
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }

            assertTrue(readyLatch.await(5, TimeUnit.SECONDS), "Semua worker thread harus siap");
            startLatch.countDown(); // Lepas seluruh thread secara serentak
            assertTrue(doneLatch.await(15, TimeUnit.SECONDS), "Semua worker thread harus selesai");
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, successCount.get(), "Tepat satu request paralel yang boleh berhasil melakukan rotasi");
        assertEquals(threadCount - 1, failureCount.get(), "Seluruh request paralel lainnya harus ditolak");
        assertEquals(1, successfulResponses.size());

        // Token lama tetap ditolak saat dipakai ulang (sebelum & sesudah simulasi restart)
        assertThrows(RuntimeException.class, () -> authService.refreshToken(sharedRefreshToken));
        tokenRevocationService.loadFromDisk();
        assertThrows(RuntimeException.class, () -> authService.refreshToken(sharedRefreshToken));

        // Token baru hasil rotasi pemenang tetap valid untuk rotasi berikutnya
        String winnerNewRefresh = successfulResponses.get(0).getRefreshToken();
        assertNotNull(winnerNewRefresh);
        assertNotEquals(sharedRefreshToken, winnerNewRefresh);
        when(userRepository.findById(701)).thenReturn(Optional.of(activeUser));
        assertDoesNotThrow(() -> authService.refreshToken(winnerNewRefresh));
    }
}
