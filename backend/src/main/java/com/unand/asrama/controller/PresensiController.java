package com.unand.asrama.controller;

import com.unand.asrama.dto.ApiResponse;
import com.unand.asrama.dto.KoreksiPresensiRequest;
import com.unand.asrama.dto.PresensiRequest;
import com.unand.asrama.entity.AuditLog;
import com.unand.asrama.entity.Presensi;
import com.unand.asrama.service.MasterDataService;
import com.unand.asrama.service.PresensiService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/presensi")
@CrossOrigin(origins = "*")
public class PresensiController {

    @Autowired
    private PresensiService presensiService;

    @Autowired
    private MasterDataService masterDataService;

    @PostMapping
    public ResponseEntity<ApiResponse<Presensi>> submitPresensi(
            @Valid @RequestBody PresensiRequest request,
            Principal principal,
            HttpServletRequest servletRequest
    ) {
        try {
            String authenticatedEmail = extractEmail(principal, servletRequest);
            if (authenticatedEmail == null) {
                return ResponseEntity.status(401).body(ApiResponse.error("Autentikasi diperlukan untuk melakukan presensi."));
            }

            Presensi presensi = presensiService.submitPresensi(request, authenticatedEmail);
            return ResponseEntity.ok(ApiResponse.success(
                    "Presensi " + presensi.getJenisPresensi() + " berhasil dicatat! Status: " + presensi.getStatus(),
                    presensi
            ));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/validate-location")
    public ResponseEntity<ApiResponse<Map<String, Object>>> validateLocation(
            @RequestBody Map<String, Object> body,
            Principal principal,
            HttpServletRequest servletRequest
    ) {
        try {
            String email = extractEmail(principal, servletRequest);
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            if (email == null || authUserId == null) {
                return ResponseEntity.status(401).body(ApiResponse.error("Autentikasi diperlukan."));
            }

            Integer requestedUserId = body.get("userId") != null ? Integer.parseInt(body.get("userId").toString()) : null;
            if (requestedUserId != null && !authUserId.equals(requestedUserId)) {
                return ResponseEntity.status(403).body(ApiResponse.error("Pelanggaran Keamanan: Anda tidak diizinkan memvalidasi lokasi pengguna lain!"));
            }

            Double lat = body.get("latitude") != null ? Double.parseDouble(body.get("latitude").toString()) : null;
            Double lon = body.get("longitude") != null ? Double.parseDouble(body.get("longitude").toString()) : null;

            Map<String, Object> result = presensiService.validateLocationForUser(email, authUserId, lat, lon);
            return ResponseEntity.ok(ApiResponse.success(result.get("message").toString(), result));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/status-hari-ini/{userId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getStatusHariIni(
            @PathVariable Integer userId,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");
            presensiService.assertCanAccessUserData(userId, authUserId, authRole);

            Map<String, Object> status = presensiService.getStatusPresensiHariIni(userId);
            return ResponseEntity.ok(ApiResponse.success("Status presensi hari ini berhasil diambil", status));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/user/{userId}")
    public ResponseEntity<ApiResponse<List<Presensi>>> getPresensiUser(
            @PathVariable Integer userId,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");
            presensiService.assertCanAccessUserData(userId, authUserId, authRole);

            List<Presensi> list = presensiService.getPresensiUser(userId);
            return ResponseEntity.ok(ApiResponse.success("Riwayat presensi berhasil diambil", list));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('FASIL', 'ADMIN')")
    @GetMapping("/fasil/binaan/{fasilId}")
    public ResponseEntity<ApiResponse<List<Presensi>>> getPresensiFasilBinaan(
            @PathVariable Integer fasilId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tanggal,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");

            if ("Fasil".equalsIgnoreCase(authRole) && !authUserId.equals(fasilId)) {
                return ResponseEntity.status(403).body(ApiResponse.error(
                        "Akses ditolak: Fasilitator tidak diperbolehkan mengakses data binaan Fasilitator lain!"
                ));
            }

            List<Presensi> list = presensiService.getPresensiFasilBinaan(fasilId, tanggal);
            return ResponseEntity.ok(ApiResponse.success("Presensi penghuni binaan berhasil diambil", list));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('FASIL', 'ADMIN')")
    @PatchMapping("/{id}/koreksi")
    public ResponseEntity<ApiResponse<Presensi>> koreksiPresensi(
            @PathVariable Integer id,
            @Valid @RequestBody KoreksiPresensiRequest request,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer actorId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String actorRole = (String) servletRequest.getAttribute("authenticatedUserRole");
            String actorNama = (String) servletRequest.getAttribute("authenticatedUserNama");
            String ipAddress = extractClientIp(servletRequest);

            Presensi updated = presensiService.koreksiPresensiSecured(
                    id, request, actorId, actorRole, actorNama != null ? actorNama : "Fasilitator", ipAddress
            );
            return ResponseEntity.ok(ApiResponse.success("Koreksi presensi berhasil dicatat ke Audit Trail Log!", updated));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('FASIL', 'ADMIN')")
    @GetMapping("/{id}/audit-logs")
    public ResponseEntity<ApiResponse<List<AuditLog>>> getAuditLogs(
            @PathVariable Integer id,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");
            List<AuditLog> logs = presensiService.getAuditLogsForPresensiSecured(id, authUserId, authRole);
            return ResponseEntity.ok(ApiResponse.success("Audit log presensi berhasil diambil", logs));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('FASIL', 'ADMIN')")
    @GetMapping("/audit-logs")
    public ResponseEntity<ApiResponse<List<AuditLog>>> getAllAuditLogs(HttpServletRequest servletRequest) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");
            List<AuditLog> logs = presensiService.getAllAuditLogsForRole(authUserId, authRole);
            return ResponseEntity.ok(ApiResponse.success("Audit log berhasil diambil", logs));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PreAuthorize("hasAnyRole('FASIL', 'ADMIN')")
    @GetMapping("/export/excel")
    public ResponseEntity<byte[]> exportPresensiExcel(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");

            byte[] excelBytes = "Fasil".equalsIgnoreCase(authRole)
                    ? masterDataService.exportPresensiToExcelForFasil(authUserId, start, end)
                    : masterDataService.exportPresensiToExcel(start, end);

            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=Rekap_Presensi_Asrama_UNAND.xlsx")
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .body(excelBytes);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @PreAuthorize("hasAnyRole('FASIL', 'ADMIN')")
    @GetMapping
    public ResponseEntity<ApiResponse<List<Presensi>>> getAllPresensi(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tanggal,
            HttpServletRequest servletRequest
    ) {
        try {
            Integer authUserId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            String authRole = (String) servletRequest.getAttribute("authenticatedUserRole");

            List<Presensi> list;
            if ("Fasil".equalsIgnoreCase(authRole)) {
                list = presensiService.getPresensiFasilBinaan(authUserId, tanggal);
            } else if (tanggal != null) {
                list = presensiService.getPresensiByDate(tanggal);
            } else {
                list = presensiService.getAllPresensi();
            }
            return ResponseEntity.ok(ApiResponse.success("Data presensi berhasil diambil", list));
        } catch (SecurityException se) {
            return ResponseEntity.status(403).body(ApiResponse.error(se.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    private String extractEmail(Principal principal, HttpServletRequest servletRequest) {
        if (principal != null && principal.getName() != null) {
            return principal.getName();
        }
        Object attr = servletRequest.getAttribute("authenticatedEmail");
        return attr != null ? attr.toString() : null;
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
