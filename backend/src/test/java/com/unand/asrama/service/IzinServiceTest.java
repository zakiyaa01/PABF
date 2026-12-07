package com.unand.asrama.service;

import com.unand.asrama.dto.IzinRequest;
import com.unand.asrama.dto.KeputusanIzinRequest;
import com.unand.asrama.entity.AuditLog;
import com.unand.asrama.entity.Izin;
import com.unand.asrama.entity.Presensi;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.AuditLogRepository;
import com.unand.asrama.repository.IzinRepository;
import com.unand.asrama.repository.PresensiRepository;
import com.unand.asrama.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IzinServiceTest {

    @InjectMocks
    private IzinService izinService;

    @Mock
    private IzinRepository izinRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PresensiRepository presensiRepository;

    @Mock
    private AuditLogRepository auditLogRepository;

    @Mock
    private NotificationService notificationService;

    @TempDir
    Path tempUploadDir;

    private User penghuni;
    private User fasil;

    private static final String VALID_JPEG_BASE64 = "data:image/jpeg;base64," +
            Base64.getEncoder().encodeToString(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10});
    private static final String VALID_PNG_BASE64 = "data:image/png;base64," +
            Base64.getEncoder().encodeToString(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00});
    private static final String VALID_PDF_BASE64 = "data:application/pdf;base64," +
            Base64.getEncoder().encodeToString("%PDF-1.4\n1 0 obj\n<<>>\nendobj\n".getBytes(StandardCharsets.UTF_8));

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        ReflectionTestUtils.setField(izinService, "uploadBaseDir", tempUploadDir.toString());

        fasil = new User();
        fasil.setId(201);
        fasil.setEmail("fasil@unand.ac.id");
        fasil.setNim("FAS001");
        fasil.setNama("Fasilitator Utama");
        fasil.setRole(User.Role.Fasil);
        fasil.setIsActive(true);

        penghuni = new User();
        penghuni.setId(101);
        penghuni.setEmail("farhan@unand.ac.id");
        penghuni.setNim("2211521001");
        penghuni.setNama("Muhammad Farhan");
        penghuni.setRole(User.Role.Penghuni);
        penghuni.setFasil(fasil);
        penghuni.setIsActive(true);
    }

    @Test
    @DisplayName("Tanggal mulai sebelum hari ini: Ditolak")
    void testTglMulaiSebelumHariIni_Rejected() {
        when(userRepository.findById(101)).thenReturn(Optional.of(penghuni));

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));
        LocalDate yesterday = today.minusDays(1);

        IzinRequest req = new IzinRequest();
        req.setUserId(101);
        req.setTglMulai(yesterday);
        req.setTglSelesai(today);
        req.setAlasan("Sakit kemarin");
        req.setFileBuktiBase64(VALID_JPEG_BASE64);

        RuntimeException ex = assertThrows(RuntimeException.class, () -> izinService.submitIzin(req, null));
        assertTrue(ex.getMessage().contains("tidak boleh sebelum hari ini"));
    }

    @Test
    @DisplayName("Tanggal selesai sebelum tanggal mulai: Ditolak")
    void testTglSelesaiSebelumTglMulai_Rejected() {
        when(userRepository.findById(101)).thenReturn(Optional.of(penghuni));

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));
        LocalDate tomorrow = today.plusDays(1);

        IzinRequest req = new IzinRequest();
        req.setUserId(101);
        req.setTglMulai(tomorrow);
        req.setTglSelesai(today);
        req.setAlasan("Pulang kampung");
        req.setFileBuktiBase64(VALID_JPEG_BASE64);

        RuntimeException ex = assertThrows(RuntimeException.class, () -> izinService.submitIzin(req, null));
        assertTrue(ex.getMessage().contains("tidak boleh sebelum tanggal mulai"));
    }

    @Test
    @DisplayName("Wajib bukti izin: Pengajuan tanpa file bukti ditolak")
    void testMissingBuktiIzin_Rejected() {
        when(userRepository.findById(101)).thenReturn(Optional.of(penghuni));
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));

        IzinRequest req = new IzinRequest();
        req.setUserId(101);
        req.setTglMulai(today);
        req.setTglSelesai(today);
        req.setAlasan("Sakit demam");
        req.setFileBuktiBase64("");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> izinService.submitIzin(req, null));
        assertTrue(ex.getMessage().contains("wajib diunggah"));
    }

    @Test
    @DisplayName("Format bukti izin tidak valid (TXT / spoofed JPEG): Ditolak")
    void testInvalidFormatBuktiIzin_Rejected() {
        when(userRepository.findById(101)).thenReturn(Optional.of(penghuni));
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));

        // 1. MIME text/plain
        IzinRequest reqTxt = new IzinRequest();
        reqTxt.setUserId(101);
        reqTxt.setTglMulai(today);
        reqTxt.setTglSelesai(today);
        reqTxt.setAlasan("Uji format txt");
        reqTxt.setFileBuktiBase64("data:text/plain;base64," +
                Base64.getEncoder().encodeToString("ini bukan gambar".getBytes(StandardCharsets.UTF_8)));

        IllegalArgumentException ex1 = assertThrows(IllegalArgumentException.class, () -> izinService.submitIzin(reqTxt, null));
        assertTrue(ex1.getMessage().contains("tidak didukung"));

        // 2. Spoofed MIME image/jpeg dengan isi teks palsu (magic bytes tidak cocok)
        IzinRequest reqSpoof = new IzinRequest();
        reqSpoof.setUserId(101);
        reqSpoof.setTglMulai(today);
        reqSpoof.setTglSelesai(today);
        reqSpoof.setAlasan("Uji spoofed jpeg");
        reqSpoof.setFileBuktiBase64("data:image/jpeg;base64," +
                Base64.getEncoder().encodeToString("NOT_A_REAL_JPEG".getBytes(StandardCharsets.UTF_8)));

        IllegalArgumentException ex2 = assertThrows(IllegalArgumentException.class, () -> izinService.submitIzin(reqSpoof, null));
        assertTrue(ex2.getMessage().contains("Isi file bukti izin tidak valid"));
    }

    @Test
    @DisplayName("Ukuran bukti izin > 5 MB: Ditolak")
    void testOversizedBuktiIzin_Rejected() {
        when(userRepository.findById(101)).thenReturn(Optional.of(penghuni));
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));

        byte[] oversized = new byte[(int) (IzinService.MAX_BUKTI_SIZE_BYTES + 1)];
        oversized[0] = (byte) 0xFF;
        oversized[1] = (byte) 0xD8;
        oversized[2] = (byte) 0xFF;

        IzinRequest req = new IzinRequest();
        req.setUserId(101);
        req.setTglMulai(today);
        req.setTglSelesai(today);
        req.setAlasan("Uji file besar");
        req.setFileBuktiBase64("data:image/jpeg;base64," + Base64.getEncoder().encodeToString(oversized));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> izinService.submitIzin(req, null));
        assertTrue(ex.getMessage().contains("5 MB"));
    }

    @Test
    @DisplayName("Upload valid JPG, PNG, dan PDF <= 5 MB: Diterima dan tersimpan dengan ekstensi benar")
    void testValidUploadsJpgPngPdf_Accepted() {
        when(userRepository.findById(101)).thenReturn(Optional.of(penghuni));
        when(izinRepository.save(any(Izin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));
        LocalDate nextWeek = today.plusDays(7);

        IzinRequest reqJpg = new IzinRequest();
        reqJpg.setUserId(101);
        reqJpg.setTglMulai(today);
        reqJpg.setTglSelesai(nextWeek);
        reqJpg.setAlasan("Dispensasi lomba");
        reqJpg.setFileBuktiBase64(VALID_JPEG_BASE64);
        Izin savedJpg = izinService.submitIzin(reqJpg, null);
        assertNotNull(savedJpg.getFileBukti());
        assertTrue(savedJpg.getFileBukti().startsWith("/uploads/izin/"));
        assertTrue(savedJpg.getFileBukti().endsWith(".jpg"));

        IzinRequest reqPng = new IzinRequest();
        reqPng.setUserId(101);
        reqPng.setTglMulai(today);
        reqPng.setTglSelesai(today);
        reqPng.setAlasan("Surat sakit PNG");
        reqPng.setFileBuktiBase64(VALID_PNG_BASE64);
        Izin savedPng = izinService.submitIzin(reqPng, null);
        assertTrue(savedPng.getFileBukti().endsWith(".png"));

        IzinRequest reqPdf = new IzinRequest();
        reqPdf.setUserId(101);
        reqPdf.setTglMulai(today);
        reqPdf.setTglSelesai(today);
        reqPdf.setAlasan("Surat dispensasi PDF");
        reqPdf.setFileBuktiBase64(VALID_PDF_BASE64);
        Izin savedPdf = izinService.submitIzin(reqPdf, null);
        assertTrue(savedPdf.getFileBukti().endsWith(".pdf"));
    }

    @Test
    @DisplayName("Verifikasi izin hari ini mencatat nama Fasilitator dan IP Address ke AuditLog")
    void testReviewIzinRecordsFasilNameAndIpAddressInAuditLog() {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));
        Izin izin = new Izin(penghuni, today, today, Izin.KategoriIzin.Sakit, "Demam tinggi", "/uploads/izin/bukti.pdf");
        izin.setId(501);

        when(izinRepository.findById(501)).thenReturn(Optional.of(izin));
        when(userRepository.findById(201)).thenReturn(Optional.of(fasil));
        when(izinRepository.save(any(Izin.class))).thenAnswer(inv -> inv.getArgument(0));
        when(presensiRepository.findByUserIdAndTanggalAndJenisPresensi(any(), any(), any())).thenReturn(Optional.empty());
        when(presensiRepository.save(any(Presensi.class))).thenAnswer(inv -> {
            Presensi p = inv.getArgument(0);
            p.setId(888);
            return p;
        });
        when(auditLogRepository.save(any(AuditLog.class))).thenAnswer(inv -> inv.getArgument(0));

        KeputusanIzinRequest decision = new KeputusanIzinRequest();
        decision.setStatus(Izin.StatusIzin.Disetujui);
        decision.setCatatanFasil("Disetujui sesuai surat dokter");

        Izin reviewed = izinService.reviewIzinSecured(501, decision, 201, "Fasil", "192.168.1.55");
        assertEquals(Izin.StatusIzin.Disetujui, reviewed.getStatus());
        assertEquals("Fasilitator Utama", reviewed.getFasil().getNama());

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository, atLeastOnce()).save(captor.capture());
        AuditLog savedLog = captor.getValue();
        assertEquals(201, savedLog.getFasilId());
        assertEquals("Fasilitator Utama", savedLog.getFasilNama());
        assertEquals("192.168.1.55", savedLog.getIpAddress());
        assertEquals("Izin", savedLog.getStatusBaru());
    }
}
