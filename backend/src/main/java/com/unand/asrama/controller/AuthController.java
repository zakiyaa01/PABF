package com.unand.asrama.controller;

import com.unand.asrama.dto.ApiResponse;
import com.unand.asrama.dto.LoginRequest;
import com.unand.asrama.dto.LoginResponse;
import com.unand.asrama.entity.User;
import com.unand.asrama.security.AuthRateLimitService;
import com.unand.asrama.security.ClientIpResolver;
import com.unand.asrama.service.AuthService;
import com.unand.asrama.service.MasterDataService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @Autowired
    private AuthService authService;

    @Autowired
    private MasterDataService masterDataService;

    @Autowired
    private AuthRateLimitService authRateLimitService;

    @Autowired
    private ClientIpResolver clientIpResolver;

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<LoginResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest servletRequest
    ) {
        String clientIp = clientIpResolver.resolveClientIp(servletRequest);
        AuthRateLimitService.RateLimitDecision decision =
                authRateLimitService.checkAndConsumeLogin(clientIp, request.getIdentifier());
        if (!decision.isAllowed()) {
            return buildTooManyRequestsResponse(
                    "Terlalu banyak percobaan login. Silakan coba lagi dalam "
                            + decision.getRetryAfterSeconds() + " detik.",
                    decision.getRetryAfterSeconds()
            );
        }
        try {
            LoginResponse response = authService.login(request);
            authRateLimitService.resetLoginAccountLimit(clientIp, request.getIdentifier());
            return ResponseEntity.ok(ApiResponse.success("Login berhasil! Selamat datang di SIA-Asrama UNAND.", response));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<LoginResponse>> refreshToken(@RequestBody Map<String, String> payload) {
        try {
            String refreshToken = payload.get("refreshToken");
            if (refreshToken == null || refreshToken.isEmpty()) {
                return ResponseEntity.badRequest().body(ApiResponse.error("Refresh token wajib disertakan!"));
            }
            LoginResponse response = authService.refreshToken(refreshToken);
            return ResponseEntity.ok(ApiResponse.success("Token berhasil diperbarui!", response));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<String>> logout(
            @RequestBody(required = false) Map<String, String> payload,
            HttpServletRequest servletRequest
    ) {
        String authHeader = servletRequest.getHeader("Authorization");
        String accessToken = (authHeader != null && authHeader.startsWith("Bearer "))
                ? authHeader.substring(7).trim()
                : null;
        String refreshToken = payload != null ? payload.get("refreshToken") : null;
        authService.logoutToken(accessToken, refreshToken);
        return ResponseEntity.ok(ApiResponse.success("Logout berhasil! Sesi telah diakhiri dan token dicabut.", "OK"));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<String>> forgotPassword(
            @RequestBody Map<String, String> payload,
            HttpServletRequest servletRequest
    ) {
        String email = payload != null ? payload.get("email") : null;
        String clientIp = clientIpResolver.resolveClientIp(servletRequest);
        AuthRateLimitService.RateLimitDecision decision =
                authRateLimitService.checkAndConsumeForgotPassword(clientIp, email);
        if (!decision.isAllowed()) {
            return buildTooManyRequestsResponse(
                    "Terlalu banyak permintaan pemulihan kata sandi. Silakan coba lagi dalam "
                            + decision.getRetryAfterSeconds() + " detik.",
                    decision.getRetryAfterSeconds()
            );
        }
        try {
            authService.requestPasswordReset(email);
            return ResponseEntity.ok(ApiResponse.success(
                    "Jika alamat email terdaftar dan akun Anda aktif, instruksi pemulihan kata sandi akan dikirim ke email tersebut.",
                    "OK"
            ));
        } catch (IllegalArgumentException iae) {
            return ResponseEntity.badRequest().body(ApiResponse.error(iae.getMessage()));
        } catch (IllegalStateException ise) {
            return ResponseEntity.status(503).body(ApiResponse.error(ise.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(503).body(ApiResponse.error(
                    "Layanan pemulihan kata sandi sedang mengalami gangguan. Silakan coba beberapa saat lagi."
            ));
        }
    }

    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<String>> resetPassword(
            @RequestBody Map<String, String> payload,
            HttpServletRequest servletRequest
    ) {
        String token = payload != null ? payload.get("token") : null;
        String newPassword = payload != null ? payload.get("newPassword") : null;
        String clientIp = clientIpResolver.resolveClientIp(servletRequest);
        AuthRateLimitService.RateLimitDecision decision =
                authRateLimitService.checkAndConsumeResetPassword(clientIp, token);
        if (!decision.isAllowed()) {
            return buildTooManyRequestsResponse(
                    "Terlalu banyak percobaan reset kata sandi. Silakan coba lagi dalam "
                            + decision.getRetryAfterSeconds() + " detik.",
                    decision.getRetryAfterSeconds()
            );
        }
        try {
            authService.resetPasswordWithToken(token, newPassword);
            return ResponseEntity.ok(ApiResponse.success(
                    "Kata sandi berhasil direset! Silakan login menggunakan kata sandi baru Anda.",
                    "OK"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<LoginResponse>> getOwnProfile(HttpServletRequest servletRequest) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            if (authUserId == null) {
                return ResponseEntity.status(401).body(ApiResponse.error("Autentikasi diperlukan."));
            }
            User user = authService.getUserById(authUserId);
            return ResponseEntity.ok(ApiResponse.success("Data profil berhasil diambil", new LoginResponse(user)));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PutMapping("/profile")
    public ResponseEntity<ApiResponse<LoginResponse>> updateOwnProfile(
            @RequestBody Map<String, Object> payload,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            if (authUserId == null) {
                return ResponseEntity.status(401).body(ApiResponse.error("Autentikasi diperlukan."));
            }
            if (payload == null) {
                return ResponseEntity.badRequest().body(ApiResponse.error("Data profil tidak boleh kosong!"));
            }
            // Tolak manipulasi field sensitif/terlindungi atau akun pengguna lain
            if (payload.containsKey("id") && payload.get("id") != null
                    && !authUserId.toString().equals(payload.get("id").toString())) {
                return ResponseEntity.status(403).body(ApiResponse.error("Akses ditolak: Anda hanya dapat mengubah profil Anda sendiri!"));
            }
            if (payload.containsKey("role") || payload.containsKey("isActive")
                    || payload.containsKey("nim") || payload.containsKey("email")
                    || payload.containsKey("deviceId") || payload.containsKey("kamarId")
                    || payload.containsKey("kamar") || payload.containsKey("fasilId")
                    || payload.containsKey("fasil") || payload.containsKey("lorongBinaan")
                    || payload.containsKey("password")) {
                return ResponseEntity.status(403).body(ApiResponse.error(
                        "Akses ditolak: Field role, NIM, email, status akun, kamar, fasilitator, kata sandi, atau perangkat tidak dapat diubah melalui endpoint profil!"
                ));
            }

            String nama = payload.get("nama") != null ? payload.get("nama").toString() : null;
            String asal = payload.get("asal") != null ? payload.get("asal").toString() : null;
            String jenisKelamin = payload.get("jenisKelamin") != null ? payload.get("jenisKelamin").toString() : null;

            User updated = authService.updateOwnProfile(authUserId, nama, asal, jenisKelamin);
            return ResponseEntity.ok(ApiResponse.success("Profil berhasil diperbarui!", new LoginResponse(updated)));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/change-password")
    public ResponseEntity<ApiResponse<String>> changePassword(
            @RequestBody Map<String, String> payload,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            if (authUserId == null) {
                return ResponseEntity.status(401).body(ApiResponse.error("Autentikasi diperlukan."));
            }
            String oldPassword = payload != null ? payload.get("oldPassword") : null;
            String newPassword = payload != null ? payload.get("newPassword") : null;
            authService.changeOwnPassword(authUserId, oldPassword, newPassword);
            return ResponseEntity.ok(ApiResponse.success(
                    "Kata sandi berhasil diperbarui! Seluruh sesi lama telah dicabut, silakan login kembali.",
                    "OK"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/bind-device")
    public ResponseEntity<ApiResponse<String>> bindDevice(@RequestBody Map<String, Object> payload) {
        try {
            if (payload.get("userId") == null || payload.get("deviceId") == null) {
                return ResponseEntity.badRequest().body(ApiResponse.error("userId dan deviceId wajib diisi!"));
            }
            Integer userId = Integer.valueOf(payload.get("userId").toString());
            String deviceId = payload.get("deviceId").toString().trim();
            if (deviceId.isEmpty()) {
                return ResponseEntity.badRequest().body(ApiResponse.error("Device ID tidak boleh kosong!"));
            }
            authService.bindDevice(userId, deviceId);
            return ResponseEntity.ok(ApiResponse.success("Perangkat berhasil dikunci (Single-Device Lock)!", "SUCCESS"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/unbind-device/{userId}")
    public ResponseEntity<ApiResponse<String>> unbindDevice(@PathVariable Integer userId) {
        try {
            authService.unbindDevice(userId);
            return ResponseEntity.ok(ApiResponse.success("Kunci perangkat berhasil dilepas!", "SUCCESS"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/me/{id}")
    public ResponseEntity<ApiResponse<LoginResponse>> getProfile(
            @PathVariable Integer id,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");

            if (authUserId == null) {
                return ResponseEntity.status(401).body(ApiResponse.error("Autentikasi diperlukan."));
            }
            if (!"Admin".equalsIgnoreCase(authRole) && !authUserId.equals(id)) {
                return ResponseEntity.status(403).body(ApiResponse.error("Akses ditolak: Anda hanya dapat mengakses profil Anda sendiri."));
            }

            User user = authService.getUserById(id);
            return ResponseEntity.ok(ApiResponse.success("Data profil berhasil diambil", new LoginResponse(user)));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('FASIL', 'ADMIN')")
    @GetMapping("/my-alokasi")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMyAlokasi(HttpServletRequest servletRequest) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            if (authUserId == null) {
                return ResponseEntity.status(401).body(ApiResponse.error("Autentikasi diperlukan."));
            }
            Map<String, Object> data = masterDataService.getEffectiveWilayahBinaanForFasil(authUserId);
            return ResponseEntity.ok(ApiResponse.success("Wilayah binaan berhasil diambil", data));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    private <T> ResponseEntity<ApiResponse<T>> buildTooManyRequestsResponse(String message, long retryAfterSeconds) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1L, retryAfterSeconds)))
                .body(ApiResponse.error(message));
    }
}
