package com.unand.asrama.service;

import com.unand.asrama.dto.PresensiRequest;
import com.unand.asrama.entity.Gedung;
import com.unand.asrama.entity.Kamar;
import com.unand.asrama.entity.Presensi;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.AuditLogRepository;
import com.unand.asrama.repository.PresensiRepository;
import com.unand.asrama.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class PresensiValidationTest {

    @InjectMocks
    private PresensiService presensiService;

    @Mock
    private PresensiRepository presensiRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private AuditLogRepository auditLogRepository;

    @Mock
    private WatermarkService watermarkService;

    private User penghuniGedungA;
    private User penghuniGedungB;
    private Gedung gedungA;
    private Gedung gedungB;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        ReflectionTestUtils.setField(presensiService, "enforceTimeWindow", true);
        ReflectionTestUtils.setField(presensiService, "enforceGeofence", true);
        ReflectionTestUtils.setField(presensiService, "enforceDeviceBinding", false);

        // Gedung A: Lat -0.914231, Long 100.466012
        gedungA = new Gedung("Gedung Putra A", new BigDecimal("-0.914231"), new BigDecimal("100.466012"), 50.0, "70:3a:0e:aa:bb:cc");
        gedungA.setId(1);
        Kamar kamarA = new Kamar("A.101", 1, "Lorong 1", gedungA);

        penghuniGedungA = new User();
        penghuniGedungA.setId(101);
        penghuniGedungA.setEmail("farhan@unand.ac.id");
        penghuniGedungA.setNim("2211521001");
        penghuniGedungA.setNama("Muhammad Farhan");
        penghuniGedungA.setRole(User.Role.Penghuni);
        penghuniGedungA.setKamar(kamarA);
        penghuniGedungA.setIsActive(true);

        // Gedung B: Lat -0.914800, Long 100.466500 (~83 meter dari Gedung A)
        gedungB = new Gedung("Gedung Putri B", new BigDecimal("-0.914800"), new BigDecimal("100.466500"), 50.0, "70:3a:0e:aa:bb:dd");
        gedungB.setId(2);
        Kamar kamarB = new Kamar("B.201", 2, "Lorong 2", gedungB);

        penghuniGedungB = new User();
        penghuniGedungB.setId(102);
        penghuniGedungB.setEmail("siti@unand.ac.id");
        penghuniGedungB.setNim("2211522002");
        penghuniGedungB.setNama("Siti Aminah");
        penghuniGedungB.setRole(User.Role.Penghuni);
        penghuniGedungB.setKamar(kamarB);
        penghuniGedungB.setIsActive(true);
    }

    // ==========================================
    // 1. PENGUJIAN WAKTU PRESENSI (TIME-GATED)
    // ==========================================

    @Test
    @DisplayName("Subuh 03.59 WIB: Ditolak")
    void testSubuh_03_59_Rejected() {
        LocalTime time = LocalTime.of(3, 59, 59);
        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                presensiService.validateTimeWindow(time, Presensi.JenisPresensi.SUBUH));
        assertEquals("Presensi Subuh hanya dapat dilakukan pada pukul 04.00–06.00 WIB.", ex.getMessage());
    }

    @Test
    @DisplayName("Subuh 04.00 WIB: Diterima")
    void testSubuh_04_00_Accepted() {
        LocalTime time = LocalTime.of(4, 0, 0);
        assertDoesNotThrow(() -> presensiService.validateTimeWindow(time, Presensi.JenisPresensi.SUBUH));
    }

    @Test
    @DisplayName("Subuh 06.00 WIB: Diterima")
    void testSubuh_06_00_Accepted() {
        LocalTime time = LocalTime.of(6, 0, 30);
        assertDoesNotThrow(() -> presensiService.validateTimeWindow(time, Presensi.JenisPresensi.SUBUH));
    }

    @Test
    @DisplayName("Subuh 06.01 WIB: Ditolak")
    void testSubuh_06_01_Rejected() {
        LocalTime time = LocalTime.of(6, 1, 0);
        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                presensiService.validateTimeWindow(time, Presensi.JenisPresensi.SUBUH));
        assertEquals("Presensi Subuh hanya dapat dilakukan pada pukul 04.00–06.00 WIB.", ex.getMessage());
    }

    @Test
    @DisplayName("Malam 17.59 WIB: Ditolak")
    void testMalam_17_59_Rejected() {
        LocalTime time = LocalTime.of(17, 59, 59);
        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                presensiService.validateTimeWindow(time, Presensi.JenisPresensi.MALAM));
        assertEquals("Presensi Malam hanya dapat dilakukan pada pukul 18.00–20.30 WIB.", ex.getMessage());
    }

    @Test
    @DisplayName("Malam 18.00 WIB: Diterima")
    void testMalam_18_00_Accepted() {
        LocalTime time = LocalTime.of(18, 0, 0);
        assertDoesNotThrow(() -> presensiService.validateTimeWindow(time, Presensi.JenisPresensi.MALAM));
    }

    @Test
    @DisplayName("Malam 20.30 WIB: Diterima")
    void testMalam_20_30_Accepted() {
        LocalTime time = LocalTime.of(20, 30, 45);
        assertDoesNotThrow(() -> presensiService.validateTimeWindow(time, Presensi.JenisPresensi.MALAM));
    }

    @Test
    @DisplayName("Malam 20.31 WIB: Ditolak")
    void testMalam_20_31_Rejected() {
        LocalTime time = LocalTime.of(20, 31, 0);
        RuntimeException ex = assertThrows(RuntimeException.class, () ->
                presensiService.validateTimeWindow(time, Presensi.JenisPresensi.MALAM));
        assertEquals("Presensi Malam hanya dapat dilakukan pada pukul 18.00–20.30 WIB.", ex.getMessage());
    }

    // ==========================================
    // 2. PENGUJIAN GEOFENCING BERDASARKAN GEDUNG
    // ==========================================

    @Test
    @DisplayName("Geofencing Jarak 10 meter: Diterima")
    void testGeofence_10m_Accepted() {
        // Koordinat tepat di gedung: -0.914231, 100.466012
        // Geser sedikit ~10 meter (+0.00009 pada latitude)
        double lat10m = -0.914231 + 0.00009;
        double lon10m = 100.466012;

        when(userRepository.findByEmail("farhan@unand.ac.id")).thenReturn(Optional.of(penghuniGedungA));

        Map<String, Object> result = presensiService.validateLocationForUser("farhan@unand.ac.id", null, lat10m, lon10m);
        assertTrue((Boolean) result.get("valid"));
        assertEquals("Lokasi Anda valid. Silakan lanjutkan presensi.", result.get("message"));
    }

    @Test
    @DisplayName("Geofencing Jarak 49 meter: Diterima")
    void testGeofence_49m_Accepted() {
        // 1 derajat lat ~ 111,139 m -> 49m ~ 0.0004408 derajat
        double lat49m = -0.914231 + 0.000440;
        double lon49m = 100.466012;

        when(userRepository.findByEmail("farhan@unand.ac.id")).thenReturn(Optional.of(penghuniGedungA));

        Map<String, Object> result = presensiService.validateLocationForUser("farhan@unand.ac.id", null, lat49m, lon49m);
        assertTrue((Boolean) result.get("valid"));
        assertEquals("Lokasi Anda valid. Silakan lanjutkan presensi.", result.get("message"));
    }

    @Test
    @DisplayName("Geofencing Jarak 50 meter: Diterima")
    void testGeofence_50m_Accepted() {
        // 50m ~ 0.0004498 derajat
        double lat50m = -0.914231 + 0.000449;
        double lon50m = 100.466012;

        when(userRepository.findByEmail("farhan@unand.ac.id")).thenReturn(Optional.of(penghuniGedungA));

        Map<String, Object> result = presensiService.validateLocationForUser("farhan@unand.ac.id", null, lat50m, lon50m);
        assertTrue((Boolean) result.get("valid"));
        assertEquals("Lokasi Anda valid. Silakan lanjutkan presensi.", result.get("message"));
    }

    @Test
    @DisplayName("Geofencing Jarak 51 meter: Ditolak dengan format pesan 'Anda berada di luar radius presensi. Jarak Anda dari gedung asrama adalah 51 meter.'")
    void testGeofence_51m_Rejected() {
        // 51m ~ 0.0004588 derajat
        double lat51m = -0.914231 + 0.000459;
        double lon51m = 100.466012;

        when(userRepository.findByEmail("farhan@unand.ac.id")).thenReturn(Optional.of(penghuniGedungA));

        Map<String, Object> result = presensiService.validateLocationForUser("farhan@unand.ac.id", null, lat51m, lon51m);
        assertFalse((Boolean) result.get("valid"));
        assertEquals("Anda berada di luar radius presensi. Jarak Anda dari gedung asrama adalah 51 meter.", result.get("message"));
    }

    @Test
    @DisplayName("GPS Tidak Aktif / Null: Ditolak")
    void testGeofence_GpsNull_Rejected() {
        when(userRepository.findByEmail("farhan@unand.ac.id")).thenReturn(Optional.of(penghuniGedungA));

        Map<String, Object> result = presensiService.validateLocationForUser("farhan@unand.ac.id", null, null, null);
        assertFalse((Boolean) result.get("valid"));
        assertEquals("Aktifkan GPS atau izinkan akses lokasi pada browser untuk melakukan presensi.", result.get("message"));
    }

    @Test
    @DisplayName("Koordinat Gedung Belum Terisi: Ditolak")
    void testGeofence_BuildingCoordMissing_Rejected() {
        // Kamar tanpa gedung
        User userTanpaGedung = new User();
        userTanpaGedung.setEmail("unknown@unand.ac.id");
        userTanpaGedung.setNama("Penghuni Tanpa Gedung");
        userTanpaGedung.setKamar(null);

        when(userRepository.findByEmail("unknown@unand.ac.id")).thenReturn(Optional.of(userTanpaGedung));

        Map<String, Object> result = presensiService.validateLocationForUser("unknown@unand.ac.id", null, -0.914231, 100.466012);
        assertFalse((Boolean) result.get("valid"));
        assertEquals("Koordinat gedung asrama belum tersedia. Silakan hubungi administrator.", result.get("message"));
    }

    @Test
    @DisplayName("Penghuni Gedung A divalidasi ke Gedung A (Diterima), bukan Gedung B (Ditolak)")
    void testGeofence_BuildingSeparation() {
        when(userRepository.findByEmail("farhan@unand.ac.id")).thenReturn(Optional.of(penghuniGedungA));
        when(userRepository.findByEmail("siti@unand.ac.id")).thenReturn(Optional.of(penghuniGedungB));

        // Farhan berada di koordinat Gedung A (-0.914231, 100.466012) -> VALID
        Map<String, Object> resFarhanAtGedungA = presensiService.validateLocationForUser(
                "farhan@unand.ac.id", null, -0.914231, 100.466012
        );
        assertTrue((Boolean) resFarhanAtGedungA.get("valid"));

        // Farhan berada di koordinat Gedung B (-0.914800, 100.466500) -> DITOLAK (jarak ~83m dari Gedung A)
        Map<String, Object> resFarhanAtGedungB = presensiService.validateLocationForUser(
                "farhan@unand.ac.id", null, -0.914800, 100.466500
        );
        assertFalse((Boolean) resFarhanAtGedungB.get("valid"));
        assertTrue(resFarhanAtGedungB.get("message").toString().contains("Anda berada di luar radius presensi"));

        // Siti Aminah berada di koordinat Gedung B -> VALID
        Map<String, Object> resSitiAtGedungB = presensiService.validateLocationForUser(
                "siti@unand.ac.id", null, -0.914800, 100.466500
        );
        assertTrue((Boolean) resSitiAtGedungB.get("valid"));

        // Siti Aminah berada di koordinat Gedung A -> DITOLAK
        Map<String, Object> resSitiAtGedungA = presensiService.validateLocationForUser(
                "siti@unand.ac.id", null, -0.914231, 100.466012
        );
        assertFalse((Boolean) resSitiAtGedungA.get("valid"));
    }

    // ==========================================
    // 3. PENGUJIAN KEAMANAN (ANTI-SPOOFING & BYPASS)
    // ==========================================

    @Test
    @DisplayName("Penghuni tidak boleh mengubah identitas pengguna (NIM spoofing): Ditolak SecurityException")
    void testAntiSpoofing_DifferentNim_SecurityException() {
        when(userRepository.findByEmail("farhan@unand.ac.id")).thenReturn(Optional.of(penghuniGedungA));

        PresensiRequest req = new PresensiRequest();
        req.setNim("2211522002"); // Mencoba memakai NIM Siti Aminah padahal login sebagai Farhan
        req.setJenisPresensi("SUBUH");
        req.setLatitude(BigDecimal.valueOf(-0.914231));
        req.setLongitude(BigDecimal.valueOf(100.466012));

        SecurityException ex = assertThrows(SecurityException.class, () ->
                presensiService.submitPresensi(req, "farhan@unand.ac.id"));
        assertTrue(ex.getMessage().contains("Pelanggaran Keamanan"));
    }

    @Test
    @DisplayName("Rekapitulasi getAllPresensi menggunakan pengurutan waktu absen terbaru (DESC)")
    void testGetAllPresensi_UsesDescendingOrder() {
        Presensi older = new Presensi(penghuniGedungA, java.time.LocalDate.now().minusDays(1),
                java.time.LocalDateTime.now().minusDays(1), Presensi.JenisPresensi.SUBUH, Presensi.StatusPresensi.Hadir, "Lama");
        Presensi newer = new Presensi(penghuniGedungA, java.time.LocalDate.now(),
                java.time.LocalDateTime.now(), Presensi.JenisPresensi.MALAM, Presensi.StatusPresensi.Hadir, "Baru");
        when(presensiRepository.findAllByOrderByWaktuAbsenDesc()).thenReturn(java.util.List.of(newer, older));

        java.util.List<Presensi> result = presensiService.getAllPresensi();
        assertEquals(2, result.size());
        assertEquals("Baru", result.get(0).getKeterangan());
        assertEquals("Lama", result.get(1).getKeterangan());
    }
}
