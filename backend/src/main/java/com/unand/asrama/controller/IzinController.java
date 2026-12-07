package com.unand.asrama.controller;

import com.unand.asrama.dto.ApiResponse;
import com.unand.asrama.dto.IzinRequest;
import com.unand.asrama.dto.KeputusanIzinRequest;
import com.unand.asrama.entity.Izin;
import com.unand.asrama.service.IzinService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/izin")
@CrossOrigin(origins = "*")
public class IzinController {

    @Autowired
    private IzinService izinService;

    @PostMapping
    public ResponseEntity<ApiResponse<Izin>> submitIzin(
            @Valid @RequestBody IzinRequest request,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");
            Izin izin = izinService.submitIzinSecured(request, authUserId, authRole, null);
            return ResponseEntity.ok(ApiResponse.success("Pengajuan izin berhasil dikirim ke Fasilitator!", izin));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/user/{userId}")
    public ResponseEntity<ApiResponse<List<Izin>>> getIzinUser(
            @PathVariable Integer userId,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");
            izinService.assertCanAccessUserIzin(userId, authUserId, authRole);

            List<Izin> list = izinService.getIzinUser(userId);
            return ResponseEntity.ok(ApiResponse.success("Daftar izin berhasil diambil", list));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('FASIL', 'ADMIN')")
    @GetMapping("/fasil/{fasilId}")
    public ResponseEntity<ApiResponse<List<Izin>>> getIzinFasil(
            @PathVariable Integer fasilId,
            @RequestParam(required = false) Izin.StatusIzin status,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");

            if ("Fasil".equalsIgnoreCase(authRole) && !authUserId.equals(fasilId)) {
                return ResponseEntity.status(403).body(ApiResponse.error(
                        "Akses ditolak: Fasilitator tidak diperbolehkan mengakses daftar izin binaan Fasilitator lain!"
                ));
            }

            List<Izin> list = izinService.getIzinFasilBinaan(fasilId, status);
            return ResponseEntity.ok(ApiResponse.success("Daftar izin penghuni binaan berhasil diambil", list));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('FASIL', 'ADMIN')")
    @GetMapping
    public ResponseEntity<ApiResponse<List<Izin>>> getAllIzin(HttpServletRequest servletRequest) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");

            List<Izin> list = "Fasil".equalsIgnoreCase(authRole)
                    ? izinService.getIzinFasilBinaan(authUserId, null)
                    : izinService.getAllIzin();

            return ResponseEntity.ok(ApiResponse.success("Daftar pengajuan izin berhasil diambil", list));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('FASIL', 'ADMIN')")
    @PatchMapping("/{id}/keputusan")
    public ResponseEntity<ApiResponse<Izin>> reviewIzin(
            @PathVariable Integer id,
            @Valid @RequestBody KeputusanIzinRequest request,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer actorId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String actorRole = (String) servletRequest.getAttribute("authenticatedUserRole");
            String ipAddress = extractClientIp(servletRequest);

            Izin updated = izinService.reviewIzinSecured(id, request, actorId, actorRole, ipAddress);
            return ResponseEntity.ok(ApiResponse.success(
                    "Status izin berhasil diperbarui menjadi: " + updated.getStatus(),
                    updated
            ));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        String ip = (forwarded != null && !forwarded.isBlank())
                ? forwarded.split(",")[0].trim()
                : request.getRemoteAddr();
        if ("0:0:0:0:0:0:0:1".equals(ip) || "::1".equals(ip)) {
            return "127.0.0.1";
        }
        return ip;
    }
}
