package com.unand.asrama.service;

import com.unand.asrama.entity.FasilAlokasi;
import com.unand.asrama.entity.Gedung;
import com.unand.asrama.entity.Kamar;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.FasilAlokasiRepository;
import com.unand.asrama.repository.GedungRepository;
import com.unand.asrama.repository.KamarRepository;
import com.unand.asrama.repository.PresensiRepository;
import com.unand.asrama.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MasterDataServiceTest {

    @InjectMocks
    private MasterDataService masterDataService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private GedungRepository gedungRepository;

    @Mock
    private KamarRepository kamarRepository;

    @Mock
    private PresensiRepository presensiRepository;

    @Mock
    private FasilAlokasiRepository fasilAlokasiRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private Gedung gedungA;
    private Gedung gedungB;
    private Kamar kamarA1;
    private Kamar kamarB1;
    private User admin;
    private User fasil1;
    private User fasil2;
    private User penghuniA1;
    private User penghuniA2Conflict;
    private User penghuniB1;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);

        gedungA = new Gedung("Gedung Asrama Putra A", new BigDecimal("-0.914231"), new BigDecimal("100.466012"), 50.0, null);
        gedungA.setId(1);
        gedungB = new Gedung("Gedung Asrama Putri B", new BigDecimal("-0.914800"), new BigDecimal("100.466500"), 50.0, null);
        gedungB.setId(2);

        kamarA1 = new Kamar("A.101", 1, "Lorong 1", gedungA);
        kamarA1.setId(1);
        kamarB1 = new Kamar("B.101", 1, "Lorong 1", gedungB); // Nama lorong sama, gedung berbeda!
        kamarB1.setId(2);

        admin = new User();
        admin.setId(1);
        admin.setNama("Admin");
        admin.setRole(User.Role.Admin);
        admin.setIsActive(true);

        fasil1 = new User();
        fasil1.setId(2);
        fasil1.setNim("FAS001");
        fasil1.setNama("Fasilitator Utama");
        fasil1.setRole(User.Role.Fasil);
        fasil1.setIsActive(true);

        fasil2 = new User();
        fasil2.setId(12);
        fasil2.setNim("FAS002");
        fasil2.setNama("fasiluhi");
        fasil2.setRole(User.Role.Fasil);
        fasil2.setIsActive(true);

        penghuniA1 = new User();
        penghuniA1.setId(5);
        penghuniA1.setNim("2211521001");
        penghuniA1.setNama("Farhan");
        penghuniA1.setRole(User.Role.Penghuni);
        penghuniA1.setKamar(kamarA1);
        penghuniA1.setFasil(fasil1);
        penghuniA1.setIsActive(true);

        penghuniA2Conflict = new User();
        penghuniA2Conflict.setId(11);
        penghuniA2Conflict.setNim("0987654321");
        penghuniA2Conflict.setNama("AKI");
        penghuniA2Conflict.setRole(User.Role.Penghuni);
        penghuniA2Conflict.setKamar(kamarA1);
        penghuniA2Conflict.setFasil(fasil2);
        penghuniA2Conflict.setIsActive(true);

        penghuniB1 = new User();
        penghuniB1.setId(4);
        penghuniB1.setNim("2211522002");
        penghuniB1.setNama("Siti");
        penghuniB1.setRole(User.Role.Penghuni);
        penghuniB1.setKamar(kamarB1);
        penghuniB1.setFasil(fasil2);
        penghuniB1.setIsActive(true);
    }

    @Test
    @DisplayName("Alokasi Multi-Gedung: Nama lorong sama di gedung berbeda terisolasi & 1 Fasil bisa membina keduanya")
    void testMultiGedungSameLorongNameIsolated() {
        when(userRepository.findById(2)).thenReturn(Optional.of(fasil1));
        when(gedungRepository.findById(1)).thenReturn(Optional.of(gedungA));
        when(gedungRepository.findById(2)).thenReturn(Optional.of(gedungB));
        when(kamarRepository.findByGedungId(1)).thenReturn(List.of(kamarA1));
        when(kamarRepository.findByGedungId(2)).thenReturn(List.of(kamarB1));
        when(fasilAlokasiRepository.findByGedungIdAndLorongIgnoreCase(1, "Lorong 1")).thenReturn(Optional.empty());
        when(fasilAlokasiRepository.findByGedungIdAndLorongIgnoreCase(2, "Lorong 1")).thenReturn(Optional.empty());
        when(userRepository.findByRole(User.Role.Penghuni)).thenReturn(List.of(penghuniA1, penghuniB1));
        when(fasilAlokasiRepository.save(any(FasilAlokasi.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(fasilAlokasiRepository.findByFasilIdOrderByGedungIdAscLorongAsc(2))
                .thenReturn(List.of(new FasilAlokasi(fasil1, gedungA, "Lorong 1")));

        // Alokasikan fasil1 ke Gedung A - Lorong 1
        FasilAlokasi allocA = masterDataService.assignFasilToLorong(2, 1, "Lorong 1", false);
        assertEquals(1, allocA.getGedung().getId());
        assertEquals("Lorong 1", allocA.getLorong());
        // Penghuni di Gedung B - Lorong 1 TIDAK boleh ikut tertimpa ke fasil1!
        assertEquals(12, penghuniB1.getFasil().getId());

        // Selanjutnya fasil1 juga bisa membina Gedung B - Lorong 1 bila dikonfirmasi
        FasilAlokasi allocB = masterDataService.assignFasilToLorong(2, 2, "Lorong 1", true);
        assertEquals(2, allocB.getGedung().getId());
        assertEquals(2, penghuniB1.getFasil().getId());
    }

    @Test
    @DisplayName("Alokasi ditolak bila lorong sudah teralokasi (UNIQUE gedung_id, lorong) atau ada konflik tanpa konfirmasi")
    void testDuplicateAndConflictGuard() {
        when(userRepository.findById(2)).thenReturn(Optional.of(fasil1));
        when(gedungRepository.findById(1)).thenReturn(Optional.of(gedungA));
        when(kamarRepository.findByGedungId(1)).thenReturn(List.of(kamarA1));
        when(userRepository.findByRole(User.Role.Penghuni)).thenReturn(List.of(penghuniA1, penghuniA2Conflict));

        // 1. Konflik data lama (AKI milik fasil2) tanpa confirmReconcile=true -> ditolak!
        when(fasilAlokasiRepository.findByGedungIdAndLorongIgnoreCase(1, "Lorong 1")).thenReturn(Optional.empty());
        IllegalStateException conflictEx = assertThrows(IllegalStateException.class,
                () -> masterDataService.assignFasilToLorong(2, 1, "Lorong 1", false));
        assertTrue(conflictEx.getMessage().contains("KONFLIK ALOKASI LAMA"));
        assertTrue(conflictEx.getMessage().contains("AKI"));

        // 2. Sudah ada alokasi di (gedung_id=1, Lorong 1) -> ditolak!
        when(fasilAlokasiRepository.findByGedungIdAndLorongIgnoreCase(1, "Lorong 1"))
                .thenReturn(Optional.of(new FasilAlokasi(fasil2, gedungA, "Lorong 1")));
        IllegalArgumentException dupEx = assertThrows(IllegalArgumentException.class,
                () -> masterDataService.assignFasilToLorong(2, 1, "Lorong 1", true));
        assertTrue(dupEx.getMessage().contains("sudah dialokasikan"));
    }

    @Test
    @DisplayName("Rekonsiliasi mendeteksi KONFLIK pada Gedung A - Lorong 1 dan BELUM_DIKONFIRMASI pada Gedung B")
    void testReconciliationDetectsLegacyConflict() {
        when(kamarRepository.findAll()).thenReturn(List.of(kamarA1, kamarB1));
        when(userRepository.findByRole(User.Role.Penghuni)).thenReturn(List.of(penghuniA1, penghuniA2Conflict, penghuniB1));
        when(fasilAlokasiRepository.findAllByOrderByGedungIdAscLorongAsc()).thenReturn(Collections.emptyList());

        List<Map<String, Object>> report = masterDataService.getFasilAlokasiReconciliation();
        assertEquals(2, report.size());
        assertEquals("KONFLIK", report.get(0).get("status"));
        assertEquals("Gedung Asrama Putra A", report.get(0).get("gedungNama"));
        assertEquals("BELUM_DIKONFIRMASI", report.get(1).get("status"));
        assertEquals("Gedung Asrama Putri B", report.get(1).get("gedungNama"));
    }

    @Test
    @DisplayName("CRUD Gedung: Validasi koordinat/nama duplikat & proteksi hapus bila masih dipakai kamar/alokasi")
    void testGedungCrudValidationAndDeleteProtection() {
        when(gedungRepository.findAll()).thenReturn(List.of(gedungA));

        // Duplikat nama -> ditolak
        Gedung dup = new Gedung("Gedung Asrama Putra A", new BigDecimal("-0.91"), new BigDecimal("100.46"), 50.0, null);
        assertThrows(IllegalArgumentException.class, () -> masterDataService.createGedung(dup));

        // Latitude tidak valid (>90) -> ditolak
        Gedung badLat = new Gedung("Gedung C", new BigDecimal("120.0"), new BigDecimal("100.46"), 50.0, null);
        assertThrows(IllegalArgumentException.class, () -> masterDataService.createGedung(badLat));

        // Hapus gedung yang masih punya kamar -> ditolak
        when(gedungRepository.findById(1)).thenReturn(Optional.of(gedungA));
        when(kamarRepository.findByGedungId(1)).thenReturn(List.of(kamarA1));
        IllegalStateException delEx = assertThrows(IllegalStateException.class, () -> masterDataService.deleteGedung(1));
        assertTrue(delEx.getMessage().contains("masih memiliki 1 kamar"));

        // Hapus gedung kosong -> berhasil
        when(gedungRepository.findById(2)).thenReturn(Optional.of(gedungB));
        when(kamarRepository.findByGedungId(2)).thenReturn(Collections.emptyList());
        when(fasilAlokasiRepository.findByGedungId(2)).thenReturn(Collections.emptyList());
        assertDoesNotThrow(() -> masterDataService.deleteGedung(2));
        verify(gedungRepository).delete(gedungB);
    }

    @Test
    @DisplayName("CRUD Kamar: Validasi duplikat & proteksi hapus bila masih ditempati pengguna")
    void testKamarCrudValidationAndDeleteProtection() {
        when(gedungRepository.findById(1)).thenReturn(Optional.of(gedungA));
        when(kamarRepository.findByNoKamarAndGedungId("A.101", 1)).thenReturn(Optional.of(kamarA1));

        // Duplikat nomor kamar di gedung sama -> ditolak
        assertThrows(IllegalArgumentException.class,
                () -> masterDataService.createKamar("A.101", 1, "Lorong 1", 1));

        // Lantai < 1 -> ditolak
        assertThrows(IllegalArgumentException.class,
                () -> masterDataService.createKamar("A.102", 0, "Lorong 1", 1));

        // Hapus kamar yang masih ditempati penghuni -> ditolak
        when(kamarRepository.findById(1)).thenReturn(Optional.of(kamarA1));
        when(userRepository.findByKamarId(1)).thenReturn(List.of(penghuniA1));
        IllegalStateException delEx = assertThrows(IllegalStateException.class, () -> masterDataService.deleteKamar(1));
        assertTrue(delEx.getMessage().contains("masih digunakan"));
    }

    @Test
    @DisplayName("Status Akun: Admin tidak boleh menonaktifkan akun sendiri; akun lain dapat dinonaktifkan & diaktifkan")
    void testToggleActiveAndPreventSelfDeactivation() {
        when(userRepository.findById(1)).thenReturn(Optional.of(admin));
        when(userRepository.findById(5)).thenReturn(Optional.of(penghuniA1));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        IllegalArgumentException selfEx = assertThrows(IllegalArgumentException.class,
                () -> masterDataService.toggleActive(1, 1));
        assertTrue(selfEx.getMessage().contains("akunnya sendiri"));

        User deactivated = masterDataService.toggleActive(5, 1);
        assertFalse(deactivated.getIsActive());

        User reactivated = masterDataService.toggleActive(5, 1);
        assertTrue(reactivated.getIsActive());
    }
}
