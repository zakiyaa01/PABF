package com.unand.asrama.controller;

import com.unand.asrama.dto.ApiResponse;
import com.unand.asrama.dto.UserManageRequest;
import com.unand.asrama.entity.FasilAlokasi;
import com.unand.asrama.entity.Gedung;
import com.unand.asrama.entity.Kamar;
import com.unand.asrama.entity.User;
import com.unand.asrama.service.AuthService;
import com.unand.asrama.service.MasterDataService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@CrossOrigin(origins = "*")
public class MasterDataController {

    @Autowired
    private MasterDataService masterDataService;

    @Autowired
    private AuthService authService;

    // --- User Master CRUD ---

    @GetMapping("/users")
    public ResponseEntity<ApiResponse<List<User>>> getAllUsers(@RequestParam(required = false) User.Role role) {
        try {
            List<User> list = masterDataService.getAllUsers(role);
            return ResponseEntity.ok(ApiResponse.success("Daftar pengguna berhasil diambil", list));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/users/{id}")
    public ResponseEntity<ApiResponse<User>> getUserById(@PathVariable Integer id) {
        try {
            User user = masterDataService.getUserById(id);
            return ResponseEntity.ok(ApiResponse.success("Data pengguna berhasil diambil", user));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/users")
    public ResponseEntity<ApiResponse<User>> createUser(@Valid @RequestBody UserManageRequest request) {
        try {
            User user = masterDataService.createUser(request);
            return ResponseEntity.ok(ApiResponse.success("Pengguna baru berhasil ditambahkan!", user));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PutMapping("/users/{id}")
    public ResponseEntity<ApiResponse<User>> updateUser(@PathVariable Integer id, @RequestBody UserManageRequest request) {
        try {
            User user = masterDataService.updateUser(id, request);
            return ResponseEntity.ok(ApiResponse.success("Data pengguna berhasil diperbarui!", user));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PatchMapping("/users/{id}/toggle-active")
    public ResponseEntity<ApiResponse<User>> toggleActive(@PathVariable Integer id, HttpServletRequest servletRequest) {
        try {
            Integer actorId = (Integer) servletRequest.getAttribute("authenticatedUserId");
            User user = masterDataService.toggleActive(id, actorId);
            String status = Boolean.TRUE.equals(user.getIsActive()) ? "diaktifkan" : "dinonaktifkan";
            return ResponseEntity.ok(ApiResponse.success("Akun berhasil " + status + "!", user));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/users/{id}/reset-password")
    public ResponseEntity<ApiResponse<String>> resetPassword(@PathVariable Integer id, @RequestBody Map<String, String> payload) {
        try {
            String newPassword = payload.get("newPassword");
            masterDataService.resetPassword(id, newPassword);
            return ResponseEntity.ok(ApiResponse.success("Password pengguna berhasil direset!", "SUCCESS"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/users/{id}/bind-device")
    public ResponseEntity<ApiResponse<String>> bindUserDevice(@PathVariable Integer id, @RequestBody Map<String, String> payload) {
        try {
            String deviceId = payload.get("deviceId");
            if (deviceId == null || deviceId.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(ApiResponse.error("Device ID wajib diisi!"));
            }
            authService.bindDevice(id, deviceId.trim());
            return ResponseEntity.ok(ApiResponse.success("Perangkat pengguna berhasil dikunci (Bind Device)!", "SUCCESS"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/users/{id}/unbind-device")
    public ResponseEntity<ApiResponse<String>> unbindUserDevice(@PathVariable Integer id) {
        try {
            authService.unbindDevice(id);
            return ResponseEntity.ok(ApiResponse.success("Ikatan perangkat pengguna berhasil dilepas (Unbind Device)!", "SUCCESS"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    // --- Dynamic Multi-Lorong & Multi-Gedung Fasil Allocation (fasil_alokasi) ---

    @GetMapping("/fasil/alokasi")
    public ResponseEntity<ApiResponse<List<FasilAlokasi>>> getAllFasilAlokasi() {
        try {
            return ResponseEntity.ok(ApiResponse.success("Daftar alokasi Fasilitator berhasil diambil", masterDataService.getAllFasilAlokasi()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/fasil/alokasi/rekonsiliasi")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getFasilAlokasiReconciliation() {
        try {
            return ResponseEntity.ok(ApiResponse.success(
                    "Status rekonsiliasi alokasi Fasilitator berhasil diambil",
                    masterDataService.getFasilAlokasiReconciliation()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping({"/fasil/assign-lorong", "/fasil/alokasi"})
    public ResponseEntity<ApiResponse<FasilAlokasi>> assignFasilToLorong(@RequestBody Map<String, Object> payload) {
        try {
            Integer fasilId = parseIntegerField(payload.get("fasilId"), "Fasilitator");
            Integer gedungId = parseIntegerField(payload.get("gedungId"), "Gedung");
            String lorong = payload.get("lorong") != null ? payload.get("lorong").toString().trim() : null;
            boolean confirmReconcile = payload.get("confirmReconcile") != null
                    && Boolean.parseBoolean(payload.get("confirmReconcile").toString());

            FasilAlokasi saved = masterDataService.assignFasilToLorong(fasilId, gedungId, lorong, confirmReconcile);
            return ResponseEntity.ok(ApiResponse.success(
                    "Fasilitator berhasil dialokasikan ke " + saved.getGedung().getNama() + " - " + saved.getLorong() + "!",
                    saved
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PutMapping("/fasil/alokasi/{id}")
    public ResponseEntity<ApiResponse<FasilAlokasi>> updateFasilAlokasi(
            @PathVariable Integer id,
            @RequestBody Map<String, Object> payload
    ) {
        try {
            Integer fasilId = parseIntegerField(payload.get("fasilId"), "Fasilitator");
            boolean confirmReconcile = payload.get("confirmReconcile") != null
                    && Boolean.parseBoolean(payload.get("confirmReconcile").toString());

            FasilAlokasi updated = masterDataService.updateFasilAlokasi(id, fasilId, confirmReconcile);
            return ResponseEntity.ok(ApiResponse.success("Alokasi Fasilitator berhasil diperbarui!", updated));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @DeleteMapping("/fasil/alokasi/{id}")
    public ResponseEntity<ApiResponse<String>> deleteFasilAlokasi(@PathVariable Integer id) {
        try {
            masterDataService.deleteFasilAlokasi(id);
            return ResponseEntity.ok(ApiResponse.success("Alokasi Fasilitator berhasil dilepas!", "DELETED"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    // --- System Analytics ---

    @GetMapping("/analytics")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getSystemAnalytics() {
        try {
            Map<String, Object> stats = masterDataService.getSystemAnalytics();
            return ResponseEntity.ok(ApiResponse.success("Data analitik sistem berhasil diambil", stats));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    // --- Excel Mass Import & Export ---

    @GetMapping("/penghuni/export-excel")
    public ResponseEntity<byte[]> exportPenghuniExcel() {
        try {
            byte[] excelBytes = masterDataService.exportPenghuniToExcel();
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=Master_Penghuni_Asrama_UNAND.xlsx")
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .body(excelBytes);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @PostMapping("/penghuni/import-excel")
    public ResponseEntity<ApiResponse<String>> importPenghuniExcel(@RequestParam("file") MultipartFile file) {
        try {
            int imported = masterDataService.importPenghuniFromExcel(file.getInputStream());
            return ResponseEntity.ok(ApiResponse.success("Berhasil mengimpor " + imported + " data mahasiswa dari Excel!", "SUCCESS"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error("Gagal impor Excel: " + e.getMessage()));
        }
    }

    // --- Gedung & Kamar CRUD Endpoints ---

    @GetMapping("/gedung")
    public ResponseEntity<ApiResponse<List<Gedung>>> getAllGedung() {
        return ResponseEntity.ok(ApiResponse.success("Data gedung berhasil diambil", masterDataService.getAllGedung()));
    }

    @PostMapping("/gedung")
    public ResponseEntity<ApiResponse<Gedung>> createGedung(@RequestBody Gedung gedung) {
        try {
            Gedung saved = masterDataService.createGedung(gedung);
            return ResponseEntity.ok(ApiResponse.success("Gedung berhasil ditambahkan!", saved));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PutMapping("/gedung/{id}")
    public ResponseEntity<ApiResponse<Gedung>> updateGedung(@PathVariable Integer id, @RequestBody Gedung gedung) {
        try {
            Gedung updated = masterDataService.updateGedung(id, gedung);
            return ResponseEntity.ok(ApiResponse.success("Data gedung berhasil diperbarui!", updated));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @DeleteMapping("/gedung/{id}")
    public ResponseEntity<ApiResponse<String>> deleteGedung(@PathVariable Integer id) {
        try {
            masterDataService.deleteGedung(id);
            return ResponseEntity.ok(ApiResponse.success("Gedung berhasil dihapus!", "DELETED"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/kamar")
    public ResponseEntity<ApiResponse<List<Kamar>>> getAllKamar() {
        return ResponseEntity.ok(ApiResponse.success("Data kamar berhasil diambil", masterDataService.getAllKamar()));
    }

    @PostMapping("/kamar")
    public ResponseEntity<ApiResponse<Kamar>> createKamar(@RequestBody Map<String, Object> payload) {
        try {
            String noKamar = payload.get("noKamar") != null ? payload.get("noKamar").toString() : null;
            Integer lantai = parseIntegerField(payload.get("lantai"), "Lantai");
            String lorong = payload.get("lorong") != null ? payload.get("lorong").toString() : null;
            Integer gedungId = extractGedungId(payload);

            Kamar saved = masterDataService.createKamar(noKamar, lantai, lorong, gedungId);
            return ResponseEntity.ok(ApiResponse.success("Kamar berhasil ditambahkan!", saved));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @PutMapping("/kamar/{id}")
    public ResponseEntity<ApiResponse<Kamar>> updateKamar(@PathVariable Integer id, @RequestBody Map<String, Object> payload) {
        try {
            String noKamar = payload.get("noKamar") != null ? payload.get("noKamar").toString() : null;
            Integer lantai = parseIntegerField(payload.get("lantai"), "Lantai");
            String lorong = payload.get("lorong") != null ? payload.get("lorong").toString() : null;
            Integer gedungId = extractGedungId(payload);

            Kamar updated = masterDataService.updateKamar(id, noKamar, lantai, lorong, gedungId);
            return ResponseEntity.ok(ApiResponse.success("Data kamar berhasil diperbarui!", updated));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    @DeleteMapping("/kamar/{id}")
    public ResponseEntity<ApiResponse<String>> deleteKamar(@PathVariable Integer id) {
        try {
            masterDataService.deleteKamar(id);
            return ResponseEntity.ok(ApiResponse.success("Kamar berhasil dihapus!", "DELETED"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(e.getMessage()));
        }
    }

    private Integer parseIntegerField(Object value, String fieldLabel) {
        if (value == null || value.toString().trim().isEmpty()) {
            throw new IllegalArgumentException(fieldLabel + " wajib diisi!");
        }
        try {
            return Integer.valueOf(value.toString().trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Format " + fieldLabel + " tidak valid!");
        }
    }

    private Integer extractGedungId(Map<String, Object> payload) {
        if (payload.get("gedungId") != null && !payload.get("gedungId").toString().trim().isEmpty()) {
            return parseIntegerField(payload.get("gedungId"), "Gedung");
        }
        Object gedungObj = payload.get("gedung");
        if (gedungObj instanceof Map<?, ?> map && map.get("id") != null) {
            return parseIntegerField(map.get("id"), "Gedung");
        }
        throw new IllegalArgumentException("Gedung kamar wajib dipilih!");
    }
}
