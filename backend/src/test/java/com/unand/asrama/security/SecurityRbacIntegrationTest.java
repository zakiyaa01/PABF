package com.unand.asrama.security;

import com.unand.asrama.config.DataInitializer;
import com.unand.asrama.entity.AuditLog;
import com.unand.asrama.entity.FasilAlokasi;
import com.unand.asrama.entity.Gedung;
import com.unand.asrama.entity.Izin;
import com.unand.asrama.entity.Kamar;
import com.unand.asrama.entity.PasswordResetToken;
import com.unand.asrama.entity.Presensi;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.AuditLogRepository;
import com.unand.asrama.repository.FasilAlokasiRepository;
import com.unand.asrama.repository.GedungRepository;
import com.unand.asrama.repository.IzinRepository;
import com.unand.asrama.repository.KamarRepository;
import com.unand.asrama.repository.PasswordResetTokenRepository;
import com.unand.asrama.repository.PresensiRepository;
import com.unand.asrama.repository.UserRepository;
import com.unand.asrama.service.PasswordResetDeliveryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "app.security.revocation-store-path=target/test-revoked-tokens.tsv",
        "app.jwt.secret=test-only-jwt-signing-key-for-automated-tests-min-32-bytes",
        "app.cors.allowed-origins=http://localhost:5173,http://127.0.0.1:5173"
})
class SecurityRbacIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private TokenRevocationService tokenRevocationService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private DataInitializer dataInitializer;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private PresensiRepository presensiRepository;

    @MockitoBean
    private IzinRepository izinRepository;

    @MockitoBean
    private AuditLogRepository auditLogRepository;

    @MockitoBean
    private GedungRepository gedungRepository;

    @MockitoBean
    private KamarRepository kamarRepository;

    @MockitoBean
    private FasilAlokasiRepository fasilAlokasiRepository;

    @MockitoBean
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @MockitoBean
    private PasswordResetDeliveryService passwordResetDeliveryService;

    private User dummyAdmin;
    private User dummyFasilA;
    private User dummyFasilB;
    private User dummyPenghuniA;
    private User dummyPenghuniB;
    private User dummyInactiveUser;

    private Presensi presensiA;
    private Presensi presensiB;
    private Izin izinA;
    private Izin izinB;

    private String tokenAdmin;
    private String tokenFasilA;
    private String tokenFasilB;
    private String tokenPenghuniA;
    private String tokenPenghuniB;
    private String tokenInactive;

    @BeforeEach
    void setUp() {
        Gedung gedungA = new Gedung("Dummy Gedung A", new BigDecimal("-0.914231"), new BigDecimal("100.466012"), 50.0, "aa:bb:cc");
        gedungA.setId(901);
        Kamar kamarA = new Kamar("DA.101", 1, "Lorong Dummy A", gedungA);
        kamarA.setId(901);

        when(gedungRepository.findById(901)).thenReturn(Optional.of(gedungA));
        when(gedungRepository.findAll()).thenReturn(List.of(gedungA));
        when(kamarRepository.findByGedungId(901)).thenReturn(List.of(kamarA));
        when(kamarRepository.findAll()).thenReturn(List.of(kamarA));
        when(fasilAlokasiRepository.findByGedungIdAndLorongIgnoreCase(901, "Lorong Dummy A")).thenReturn(Optional.empty());
        when(fasilAlokasiRepository.findAllByOrderByGedungIdAscLorongAsc()).thenReturn(List.of());
        when(fasilAlokasiRepository.findByFasilIdOrderByGedungIdAscLorongAsc(901)).thenReturn(List.of());
        when(fasilAlokasiRepository.save(any(FasilAlokasi.class))).thenAnswer(inv -> {
            FasilAlokasi fa = inv.getArgument(0);
            fa.setId(9501);
            return fa;
        });

        dummyAdmin = new User();
        dummyAdmin.setId(900);
        dummyAdmin.setNim("DUMMY_ADM");
        dummyAdmin.setNama("Dummy Admin");
        dummyAdmin.setEmail("dummy.admin@unand.ac.id");
        dummyAdmin.setPassword(passwordEncoder.encode("admin123"));
        dummyAdmin.setRole(User.Role.Admin);
        dummyAdmin.setIsActive(true);

        dummyFasilA = new User();
        dummyFasilA.setId(901);
        dummyFasilA.setNim("DUMMY_FAS_A");
        dummyFasilA.setNama("Dummy Fasil A");
        dummyFasilA.setEmail("dummy.fasila@unand.ac.id");
        dummyFasilA.setPassword(passwordEncoder.encode("fasil123"));
        dummyFasilA.setRole(User.Role.Fasil);
        dummyFasilA.setIsActive(true);

        dummyFasilB = new User();
        dummyFasilB.setId(902);
        dummyFasilB.setNim("DUMMY_FAS_B");
        dummyFasilB.setNama("Dummy Fasil B");
        dummyFasilB.setEmail("dummy.fasilb@unand.ac.id");
        dummyFasilB.setPassword(passwordEncoder.encode("fasil123"));
        dummyFasilB.setRole(User.Role.Fasil);
        dummyFasilB.setIsActive(true);

        dummyPenghuniA = new User();
        dummyPenghuniA.setId(903);
        dummyPenghuniA.setNim("9911520001");
        dummyPenghuniA.setNama("Dummy Penghuni A");
        dummyPenghuniA.setEmail("dummy.penghunia@unand.ac.id");
        dummyPenghuniA.setPassword(passwordEncoder.encode("penghuni123"));
        dummyPenghuniA.setRole(User.Role.Penghuni);
        dummyPenghuniA.setKamar(kamarA);
        dummyPenghuniA.setFasil(dummyFasilA);
        dummyPenghuniA.setIsActive(true);

        dummyPenghuniB = new User();
        dummyPenghuniB.setId(904);
        dummyPenghuniB.setNim("9911520002");
        dummyPenghuniB.setNama("Dummy Penghuni B");
        dummyPenghuniB.setEmail("dummy.penghunib@unand.ac.id");
        dummyPenghuniB.setPassword(passwordEncoder.encode("penghuni123"));
        dummyPenghuniB.setRole(User.Role.Penghuni);
        dummyPenghuniB.setKamar(kamarA);
        dummyPenghuniB.setFasil(dummyFasilB);
        dummyPenghuniB.setIsActive(true);

        dummyInactiveUser = new User();
        dummyInactiveUser.setId(905);
        dummyInactiveUser.setNim("9911520003");
        dummyInactiveUser.setNama("Dummy Inactive User");
        dummyInactiveUser.setEmail("dummy.inactive@unand.ac.id");
        dummyInactiveUser.setPassword(passwordEncoder.encode("inactive123"));
        dummyInactiveUser.setRole(User.Role.Penghuni);
        dummyInactiveUser.setIsActive(false);

        presensiA = new Presensi(dummyPenghuniA, LocalDate.now(), LocalDateTime.now(), Presensi.JenisPresensi.SUBUH, Presensi.StatusPresensi.Alpha, "Alpha");
        presensiA.setId(9101);
        presensiA.setFotoWajah("/uploads/presensi/dummy_a.jpg");

        presensiB = new Presensi(dummyPenghuniB, LocalDate.now(), LocalDateTime.now(), Presensi.JenisPresensi.SUBUH, Presensi.StatusPresensi.Alpha, "Alpha");
        presensiB.setId(9102);
        presensiB.setFotoWajah("/uploads/presensi/dummy_b.jpg");

        izinA = new Izin(dummyPenghuniA, LocalDate.now(), LocalDate.now().plusDays(1), Izin.KategoriIzin.Sakit, "Demam", "/uploads/izin/bukti_a.jpg");
        izinA.setId(9201);

        izinB = new Izin(dummyPenghuniB, LocalDate.now(), LocalDate.now().plusDays(1), Izin.KategoriIzin.Dispensasi, "Lomba", "/uploads/izin/bukti_b.jpg");
        izinB.setId(9202);

        tokenAdmin = jwtTokenProvider.generateAccessToken(dummyAdmin);
        tokenFasilA = jwtTokenProvider.generateAccessToken(dummyFasilA);
        tokenFasilB = jwtTokenProvider.generateAccessToken(dummyFasilB);
        tokenPenghuniA = jwtTokenProvider.generateAccessToken(dummyPenghuniA);
        tokenPenghuniB = jwtTokenProvider.generateAccessToken(dummyPenghuniB);
        tokenInactive = jwtTokenProvider.generateAccessToken(dummyInactiveUser);

        when(userRepository.findById(900)).thenReturn(Optional.of(dummyAdmin));
        when(userRepository.findById(901)).thenReturn(Optional.of(dummyFasilA));
        when(userRepository.findById(902)).thenReturn(Optional.of(dummyFasilB));
        when(userRepository.findById(903)).thenReturn(Optional.of(dummyPenghuniA));
        when(userRepository.findById(904)).thenReturn(Optional.of(dummyPenghuniB));
        when(userRepository.findById(905)).thenReturn(Optional.of(dummyInactiveUser));

        when(userRepository.findByEmail("dummy.admin@unand.ac.id")).thenReturn(Optional.of(dummyAdmin));
        when(userRepository.findByEmail("dummy.fasila@unand.ac.id")).thenReturn(Optional.of(dummyFasilA));
        when(userRepository.findByEmail("dummy.fasilb@unand.ac.id")).thenReturn(Optional.of(dummyFasilB));
        when(userRepository.findByEmail("dummy.penghunia@unand.ac.id")).thenReturn(Optional.of(dummyPenghuniA));
        when(userRepository.findByEmail("dummy.penghunib@unand.ac.id")).thenReturn(Optional.of(dummyPenghuniB));
        when(userRepository.findByEmail("dummy.inactive@unand.ac.id")).thenReturn(Optional.of(dummyInactiveUser));

        when(userRepository.findAll()).thenReturn(List.of(dummyAdmin, dummyFasilA, dummyPenghuniA));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        when(presensiRepository.findById(9101)).thenReturn(Optional.of(presensiA));
        when(presensiRepository.findById(9102)).thenReturn(Optional.of(presensiB));
        when(presensiRepository.findByUserFasilIdOrderByWaktuAbsenDesc(901)).thenReturn(List.of(presensiA));
        when(presensiRepository.findByUserFasilIdAndTanggalBetweenOrderByWaktuAbsenDesc(any(), any(), any())).thenReturn(List.of(presensiA));
        when(presensiRepository.findByTanggalBetweenOrderByWaktuAbsenDesc(any(), any())).thenReturn(List.of(presensiA, presensiB));
        when(presensiRepository.findAllByOrderByWaktuAbsenDesc()).thenReturn(List.of(presensiA, presensiB));
        when(presensiRepository.findByUserIdOrderByWaktuAbsenDesc(903)).thenReturn(List.of(presensiA));
        when(presensiRepository.save(any(Presensi.class))).thenAnswer(inv -> inv.getArgument(0));
        when(presensiRepository.findFirstByFotoWajahEndingWith("dummy_b.jpg")).thenReturn(Optional.of(presensiB));

        when(izinRepository.findById(9201)).thenReturn(Optional.of(izinA));
        when(izinRepository.findById(9202)).thenReturn(Optional.of(izinB));
        when(izinRepository.findByUserFasilIdOrderByCreatedAtDesc(901)).thenReturn(List.of(izinA));
        when(izinRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(izinA, izinB));
        when(izinRepository.findByUserIdOrderByCreatedAtDesc(903)).thenReturn(List.of(izinA));
        when(izinRepository.save(any(Izin.class))).thenAnswer(inv -> inv.getArgument(0));
        when(izinRepository.findFirstByFileBuktiEndingWith("bukti_a.jpg")).thenReturn(Optional.of(izinA));
        when(izinRepository.findFirstByFileBuktiEndingWith("bukti_b.jpg")).thenReturn(Optional.of(izinB));

        AuditLog logA = new AuditLog(presensiA, 901, "Dummy Fasil A", "Alpha", "Hadir", "127.0.0.1", "Test");
        logA.setId(9301);
        when(auditLogRepository.findByPresensiUserFasilIdOrderByTimestampDesc(901)).thenReturn(List.of(logA));
        when(auditLogRepository.findByPresensiIdOrderByTimestampDesc(9101)).thenReturn(List.of(logA));
        when(auditLogRepository.findAllByOrderByTimestampDesc()).thenReturn(List.of(logA));
        when(auditLogRepository.save(any(AuditLog.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    // 1. Endpoint tanpa token wajib 401
    @Test
    @DisplayName("Tanpa JWT: endpoint presensi, izin, admin, bind-device, audit, dan uploads harus 401")
    void testUnauthenticatedBlocked() throws Exception {
        mockMvc.perform(get("/api/presensi")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/izin")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/unbind-device/903")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/presensi/audit-logs")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/uploads/presensi/dummy_b.jpg")).andExpect(status().isUnauthorized());
    }

    // 2. Akun nonaktif tidak boleh memakai JWT lama
    @Test
    @DisplayName("Akun nonaktif dengan JWT lama yang masih valid secara kriptografis harus ditolak 401")
    void testInactiveUserJwtRejected() throws Exception {
        mockMvc.perform(get("/api/presensi/user/905")
                        .header("Authorization", "Bearer " + tokenInactive))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    // 3. RBAC Admin & Bind/Unbind Device
    @Test
    @DisplayName("RBAC: Admin endpoint & Bind/Unbind Device ditolak 403 bagi Penghuni dan Fasil, 200 bagi Admin")
    void testAdminAndBindDeviceRbac() throws Exception {
        mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk());

        String bindBody = "{\"userId\":903,\"deviceId\":\"NEW_DEV_01\"}";
        mockMvc.perform(post("/api/auth/bind-device")
                        .header("Authorization", "Bearer " + tokenPenghuniA)
                        .contentType(MediaType.APPLICATION_JSON).content(bindBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/auth/bind-device")
                        .header("Authorization", "Bearer " + tokenFasilA)
                        .contentType(MediaType.APPLICATION_JSON).content(bindBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/auth/bind-device")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON).content(bindBody))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/admin/users/903/unbind-device")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk());
    }

    // 4. Identity Spoofing & Penghuni Scoping
    @Test
    @DisplayName("Identity Spoofing: Penghuni A tidak boleh presensi/izin/melihat data atas nama Penghuni B")
    void testIdentitySpoofingBlocked() throws Exception {
        // Spoof NIM saat presensi
        String spoofPresensi = "{\"nim\":\"9911520002\",\"jenisPresensi\":\"SUBUH\",\"latitude\":-0.914231,\"longitude\":100.466012}";
        mockMvc.perform(post("/api/presensi")
                        .header("Authorization", "Bearer " + tokenPenghuniA)
                        .contentType(MediaType.APPLICATION_JSON).content(spoofPresensi))
                .andExpect(status().isForbidden());

        // Spoof userId saat ajukan izin
        String spoofIzin = "{\"userId\":904,\"tglMulai\":\"" + LocalDate.now() + "\",\"tglSelesai\":\"" + LocalDate.now() + "\",\"alasan\":\"Uji\"}";
        mockMvc.perform(post("/api/izin")
                        .header("Authorization", "Bearer " + tokenPenghuniA)
                        .contentType(MediaType.APPLICATION_JSON).content(spoofIzin))
                .andExpect(status().isForbidden());

        // Lihat riwayat presensi/izin/profil penghuni lain -> 403
        mockMvc.perform(get("/api/presensi/user/904").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/izin/user/904").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/auth/me/904").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isForbidden());

        // Lihat data sendiri -> 200
        mockMvc.perform(get("/api/presensi/user/903").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/izin/user/903").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/auth/me/903").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isOk());
    }

    // 5. Fasil Scoping: Presensi, Koreksi, Export, Izin, Audit Log
    @Test
    @DisplayName("Fasil Scoping: Fasil A hanya boleh melihat/koreksi/verifikasi/export data binaannya, ditolak 403 untuk binaan Fasil B")
    void testFasilScopingAndIsolation() throws Exception {
        // GET /api/presensi untuk Fasil A hanya mengembalikan binaan Fasil A (1 record, bukan 2)
        mockMvc.perform(get("/api/presensi").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(9101));

        // Manipulasi URL binaan Fasil lain -> 403
        mockMvc.perform(get("/api/presensi/fasil/binaan/902").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/izin/fasil/902").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isForbidden());

        // Koreksi presensi milik binaan Fasil B -> 403; milik binaan sendiri -> 200
        String koreksiBody = "{\"statusBaru\":\"Hadir\",\"alasan\":\"Verifikasi hadir\"}";
        mockMvc.perform(patch("/api/presensi/9102/koreksi")
                        .header("Authorization", "Bearer " + tokenFasilA)
                        .contentType(MediaType.APPLICATION_JSON).content(koreksiBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/presensi/9101/koreksi")
                        .header("Authorization", "Bearer " + tokenFasilA)
                        .contentType(MediaType.APPLICATION_JSON).content(koreksiBody))
                .andExpect(status().isOk());

        // Verifikasi izin milik binaan Fasil B -> 403; milik binaan sendiri -> 200
        String izinDecision = "{\"status\":\"Disetujui\",\"catatanFasil\":\"Disetujui\"}";
        mockMvc.perform(patch("/api/izin/9202/keputusan")
                        .header("Authorization", "Bearer " + tokenFasilA)
                        .contentType(MediaType.APPLICATION_JSON).content(izinDecision))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/izin/9201/keputusan")
                        .header("Authorization", "Bearer " + tokenFasilA)
                        .contentType(MediaType.APPLICATION_JSON).content(izinDecision))
                .andExpect(status().isOk());

        // GET /api/izin untuk Fasil A hanya mengembalikan izin binaan Fasil A (1 record)
        mockMvc.perform(get("/api/izin").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(9201));

        // Audit log: Penghuni -> 403, Fasil A akses presensi binaan Fasil B -> 403, akses milik sendiri -> 200
        mockMvc.perform(get("/api/presensi/audit-logs").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/presensi/9102/audit-logs").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/presensi/9101/audit-logs").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isOk());

        // Export Excel Fasil A hanya mengekspor binaan Fasil A
        mockMvc.perform(get("/api/presensi/export/excel").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isOk());
        verify(presensiRepository).findByUserFasilIdAndTanggalBetweenOrderByWaktuAbsenDesc(any(), any(), any());

        // Admin tetap bisa mengakses seluruh data presensi & izin
        mockMvc.perform(get("/api/presensi").header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
        mockMvc.perform(get("/api/izin").header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    // 6. Akses File Upload berdasarkan hak akses (Admin, Fasil binaan, Fasil lain, Pemilik, Penghuni lain)
    @Test
    @DisplayName("File Upload Security: Matriks akses bukti izin (Admin/Fasil binaan/Pemilik=200, Fasil lain/Penghuni lain=403, Path Traversal=400)")
    void testFileAccessControl() throws Exception {
        mockMvc.perform(get("/uploads/presensi/dummy_b.jpg").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/uploads/izin/bukti_b.jpg").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/uploads/..%2Fapplication.properties").header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isBadRequest());

        // Uji matriks akses file bukti izin PDF nyata (dibuat sementara & dibersihkan di finally)
        Path tempIzinDir = Paths.get("uploads", "izin");
        Files.createDirectories(tempIzinDir);
        String tempFileName = "test_rbac_bukti_a.pdf";
        Path tempFile = tempIzinDir.resolve(tempFileName);
        Files.write(tempFile, "%PDF-1.4\n%test\n".getBytes(StandardCharsets.UTF_8));
        try {
            Izin izinPdfA = new Izin(dummyPenghuniA, LocalDate.now(), LocalDate.now(), Izin.KategoriIzin.Sakit, "Test PDF", "/uploads/izin/" + tempFileName);
            izinPdfA.setId(9299);
            when(izinRepository.findFirstByFileBuktiEndingWith(tempFileName)).thenReturn(Optional.of(izinPdfA));

            // Admin -> 200 (application/pdf)
            mockMvc.perform(get("/uploads/izin/" + tempFileName).header("Authorization", "Bearer " + tokenAdmin))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_PDF));
            // Fasil binaan (Fasil A) -> 200
            mockMvc.perform(get("/uploads/izin/" + tempFileName).header("Authorization", "Bearer " + tokenFasilA))
                    .andExpect(status().isOk());
            // Pemilik izin (Penghuni A) -> 200
            mockMvc.perform(get("/uploads/izin/" + tempFileName).header("Authorization", "Bearer " + tokenPenghuniA))
                    .andExpect(status().isOk());
            // Fasil lain (Fasil B) -> 403
            mockMvc.perform(get("/uploads/izin/" + tempFileName).header("Authorization", "Bearer " + tokenFasilB))
                    .andExpect(status().isForbidden());
            // Penghuni lain (Penghuni B) -> 403
            mockMvc.perform(get("/uploads/izin/" + tempFileName).header("Authorization", "Bearer " + tokenPenghuniB))
                    .andExpect(status().isForbidden());
            // Unauthenticated -> 401
            mockMvc.perform(get("/uploads/izin/" + tempFileName))
                    .andExpect(status().isUnauthorized());
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    // 7. Audit Log mencatat nama Fasilitator dari JWT & IP Address serta relasi Bukti Izin di Rekap
    @Test
    @DisplayName("Tahap 3: Audit Log mencatat nama Fasilitator (JWT) + IP Address & Rekap Presensi menampilkan relasi buktiIzinUrl")
    void testAuditLogActorIpAndRekapBuktiIzinLink() throws Exception {
        // Koreksi presensi dengan X-Forwarded-For dan query param palsu (harus diabaikan, nama diambil dari JWT)
        String koreksiBody = "{\"statusBaru\":\"Hadir\",\"alasan\":\"Konfirmasi hadir manual\"}";
        mockMvc.perform(patch("/api/presensi/9101/koreksi?fasilNama=Palsu&fasilId=999")
                        .header("Authorization", "Bearer " + tokenFasilA)
                        .header("X-Forwarded-For", "203.0.113.45")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(koreksiBody))
                .andExpect(status().isOk());

        ArgumentCaptor<AuditLog> auditCaptor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository, atLeastOnce()).save(auditCaptor.capture());
        AuditLog recorded = auditCaptor.getValue();
        assertEquals(901, recorded.getFasilId());
        assertEquals("Dummy Fasil A", recorded.getFasilNama());
        assertEquals("203.0.113.45", recorded.getIpAddress());
        assertEquals("Konfirmasi hadir manual", recorded.getAlasan());

        // Relasi Bukti Izin pada Rekap Presensi
        presensiA.setStatus(Presensi.StatusPresensi.Izin);
        izinA.setStatus(Izin.StatusIzin.Disetujui);
        when(izinRepository.findByUserIdAndStatusAndTglMulaiLessThanEqualAndTglSelesaiGreaterThanEqual(
                903, Izin.StatusIzin.Disetujui, presensiA.getTanggal(), presensiA.getTanggal()))
                .thenReturn(List.of(izinA));

        mockMvc.perform(get("/api/presensi").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].buktiIzinUrl").value("/uploads/izin/bukti_a.jpg"))
                .andExpect(jsonPath("$.data[0].izinId").value(9201));
    }

    // 8. Tahap 4: Master Data RBAC, Perbaikan ClassCastException assign-lorong, & Self-Deactivation Guard
    @Test
    @DisplayName("Tahap 4: assign-lorong menerima fasilId/gedungId String (tanpa ClassCastException), RBAC Master Data, & proteksi self-deactivate")
    void testTahap4MasterDataRbacAndAssignFasilStringIds() throws Exception {
        // Penghuni & Fasil ditolak 403 pada endpoint Master Data
        mockMvc.perform(get("/api/admin/fasil/alokasi").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/fasil/alokasi").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/fasil/alokasi/rekonsiliasi").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/gedung/901").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isForbidden());

        // Fasil dapat mengakses /api/auth/my-alokasi (200), Penghuni ditolak (403)
        mockMvc.perform(get("/api/auth/my-alokasi").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/auth/my-alokasi").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isForbidden());

        // Admin assign-lorong dengan String "901" (sebelumnya menyebabkan ClassCastException) -> 200 OK
        String assignStringIds = "{\"fasilId\":\"901\",\"gedungId\":\"901\",\"lorong\":\"Lorong Dummy A\",\"confirmReconcile\":true}";
        mockMvc.perform(post("/api/admin/fasil/assign-lorong")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignStringIds))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Admin mencoba menonaktifkan akunnya sendiri (id=900) -> ditolak 400
        mockMvc.perform(patch("/api/admin/users/900/toggle-active")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        // Admin menonaktifkan Penghuni A (id=903) -> 200, lalu JWT lama Penghuni A langsung ditolak 401
        mockMvc.perform(patch("/api/admin/users/903/toggle-active")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isActive").value(false));

        mockMvc.perform(get("/api/presensi/user/903")
                        .header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isUnauthorized());
    }

    // 9. Tahap 5: Profil Pengguna, Anti-Manipulasi Role, Ubah Password + Cabut JWT, Forgot Password, & Persistent Logout
    @Test
    @DisplayName("Tahap 5: Profil sendiri=200, manipulasi role/akun lain=403, forgot-password anti-enumeration, ubah password & logout cabut JWT lintas restart")
    void testTahap5ProfilePasswordResetAndPersistentLogout() throws Exception {
        // 1. GET /api/auth/me untuk ADMIN, FASIL, PENGHUNI -> 200; tanpa JWT -> 401
        mockMvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(900));
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenFasilA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(901));
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(903));

        // 2. PUT /api/auth/profile: ubah field aman sendiri -> 200; ubah role atau id orang lain -> 403
        mockMvc.perform(put("/api/auth/profile")
                        .header("Authorization", "Bearer " + tokenPenghuniA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nama\":\"Penghuni A Updated\",\"asal\":\"Padang\",\"jenisKelamin\":\"L\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nama").value("Penghuni A Updated"));

        mockMvc.perform(put("/api/auth/profile")
                        .header("Authorization", "Bearer " + tokenPenghuniA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nama\":\"Hack\",\"role\":\"Admin\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/auth/profile")
                        .header("Authorization", "Bearer " + tokenPenghuniA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":904,\"nama\":\"Ubah Orang Lain\"}"))
                .andExpect(status().isForbidden());

        // 3. Forgot password (Email-Only): kosong/NIM -> 400; email ada & tidak ada -> 200 generik identik (anti-enumeration)
        when(userRepository.findByEmail("unknown@unand.ac.id")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("dummy.penghunia@unand.ac.id"))
                .thenReturn(Optional.of(dummyPenghuniA));
        when(passwordResetTokenRepository.findByUserIdAndUsedAtIsNull(903)).thenReturn(List.of());
        when(passwordResetTokenRepository.save(any(PasswordResetToken.class))).thenAnswer(inv -> inv.getArgument(0));

        // Tolak input kosong & input NIM (bukan email)
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"9911520001\"}"))
                .andExpect(status().isBadRequest());

        String expectedGenericMsg = "Jika alamat email terdaftar dan akun Anda aktif, instruksi pemulihan kata sandi akan dikirim ke email tersebut.";
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"unknown@unand.ac.id\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(expectedGenericMsg))
                .andExpect(jsonPath("$.data").value("OK"));

        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"dummy.penghunia@unand.ac.id\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(expectedGenericMsg))
                .andExpect(jsonPath("$.data").value("OK"));

        // Tangkap token mentah yang dikirim ke deliveryService & uji reset password end-to-end
        ArgumentCaptor<String> sentTokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(passwordResetDeliveryService).deliverResetToken(any(User.class), sentTokenCaptor.capture(), any(LocalDateTime.class));
        String capturedRawToken = sentTokenCaptor.getValue();
        String capturedHash = TokenRevocationService.sha256Hex(capturedRawToken);
        PasswordResetToken storedResetEntity = new PasswordResetToken(
                dummyPenghuniA, capturedHash, LocalDateTime.now(java.time.ZoneId.of("Asia/Jakarta")).plusMinutes(15)
        );
        when(passwordResetTokenRepository.findByTokenHash(capturedHash)).thenReturn(Optional.of(storedResetEntity));

        // Reset password dengan token valid -> 200 OK, lalu token tidak bisa dipakai ulang -> 400
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + capturedRawToken + "\",\"newPassword\":\"resetBaru2026\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + capturedRawToken + "\",\"newPassword\":\"cobaUlang2026\"}"))
                .andExpect(status().isBadRequest());

        // JWT lama (sebelum reset) langsung ditolak 401; JWT baru setelah reset -> 200
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenPenghuniA))
                .andExpect(status().isUnauthorized());

        String tokenAfterReset = jwtTokenProvider.generateAccessToken(dummyPenghuniA);
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenAfterReset))
                .andExpect(status().isOk());

        // 4. Ubah password mencabut JWT sebelumnya -> 401; JWT baru dengan password baru -> 200
        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", "Bearer " + tokenAfterReset)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"resetBaru2026\",\"newPassword\":\"baruAman2026\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenAfterReset))
                .andExpect(status().isUnauthorized());

        String freshTokenAfterChange = jwtTokenProvider.generateAccessToken(dummyPenghuniA);
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + freshTokenAfterChange))
                .andExpect(status().isOk());

        // 5. Logout mencabut JWT secara persisten (tetap 401 setelah simulasi reload/restart dari disk)
        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer " + freshTokenAfterChange))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + freshTokenAfterChange))
                .andExpect(status().isUnauthorized());

        tokenRevocationService.loadFromDisk();
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + freshTokenAfterChange))
                .andExpect(status().isUnauthorized());
    }

    // 10. Hardening Keamanan: CORS origin eksplisit (tanpa wildcard '*') & penolakan password whitespace-only
    @Test
    @DisplayName("Security Hardening: CORS hanya mengizinkan origin eksplisit (bukan '*') & reset-password menolak whitespace-only")
    void testCorsExplicitOriginsAndWhitespacePasswordRejected() throws Exception {
        // Origin terdaftar diizinkan dengan header origin eksplisit (bukan '*') + credentials=true
        mockMvc.perform(options("/api/auth/forgot-password")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        // Origin asing tidak boleh mendapatkan header Access-Control-Allow-Origin
        mockMvc.perform(options("/api/auth/forgot-password")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));

        // Reset password dengan whitespace-only harus ditolak 400
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"sample-token\",\"newPassword\":\"      \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }
}
