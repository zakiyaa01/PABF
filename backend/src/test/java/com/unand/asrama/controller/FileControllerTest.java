package com.unand.asrama.controller;

import com.unand.asrama.config.WebMvcConfig;
import com.unand.asrama.entity.Izin;
import com.unand.asrama.entity.Presensi;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.IzinRepository;
import com.unand.asrama.repository.PresensiRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FileControllerTest {

    @InjectMocks
    private FileController fileController;

    @Mock
    private PresensiRepository presensiRepository;

    @Mock
    private IzinRepository izinRepository;

    @TempDir
    Path tempUploadDir;

    private User fasilA;
    private User fasilB;
    private User penghuniA;
    private User penghuniB;
    private Presensi presensiA;
    private Izin izinA;

    @BeforeEach
    void setUp() throws IOException {
        MockitoAnnotations.openMocks(this);
        ReflectionTestUtils.setField(fileController, "uploadBaseDir", tempUploadDir.toString());

        Files.createDirectories(tempUploadDir.resolve("presensi"));
        Files.createDirectories(tempUploadDir.resolve("izin"));

        Files.write(tempUploadDir.resolve("presensi").resolve("presensi_a.jpg"),
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0});
        Files.write(tempUploadDir.resolve("izin").resolve("bukti_a.pdf"),
                "%PDF-1.4\n%sample\n".getBytes(StandardCharsets.UTF_8));

        fasilA = new User();
        fasilA.setId(201);
        fasilA.setRole(User.Role.Fasil);

        fasilB = new User();
        fasilB.setId(202);
        fasilB.setRole(User.Role.Fasil);

        penghuniA = new User();
        penghuniA.setId(301);
        penghuniA.setRole(User.Role.Penghuni);
        penghuniA.setFasil(fasilA);

        penghuniB = new User();
        penghuniB.setId(302);
        penghuniB.setRole(User.Role.Penghuni);
        penghuniB.setFasil(fasilB);

        presensiA = new Presensi(penghuniA, LocalDate.now(), LocalDateTime.now(),
                Presensi.JenisPresensi.SUBUH, Presensi.StatusPresensi.Hadir, "Hadir");
        presensiA.setId(1001);
        presensiA.setFotoWajah("/uploads/presensi/presensi_a.jpg");

        izinA = new Izin(penghuniA, LocalDate.now(), LocalDate.now(),
                Izin.KategoriIzin.Sakit, "Sakit", "/uploads/izin/bukti_a.pdf");
        izinA.setId(2001);

        when(presensiRepository.findFirstByFotoWajahEndingWith("presensi_a.jpg")).thenReturn(Optional.of(presensiA));
        when(izinRepository.findFirstByFileBuktiEndingWith("bukti_a.pdf")).thenReturn(Optional.of(izinA));
    }

    private MockHttpServletRequest buildRequest(String uri, Integer userId, String role) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", uri);
        if (userId != null) {
            req.setAttribute("authenticatedUserId", userId);
        }
        if (role != null) {
            req.setAttribute("authenticatedUserRole", role);
        }
        return req;
    }

    @Test
    @DisplayName("Akses Diizinkan: Admin, Fasil binaan, dan Penghuni pemilik mendapat 200 OK dengan header keamanan")
    void testAuthorizedAccessAllowed() {
        // Admin -> 200 OK untuk foto presensi & bukti izin
        ResponseEntity<Resource> adminPresensi = fileController.getUploadedFile(
                buildRequest("/uploads/presensi/presensi_a.jpg", 100, "Admin"));
        assertEquals(200, adminPresensi.getStatusCode().value());
        assertEquals(MediaType.IMAGE_JPEG, adminPresensi.getHeaders().getContentType());
        assertEquals("nosniff", adminPresensi.getHeaders().getFirst("X-Content-Type-Options"));

        ResponseEntity<Resource> adminIzin = fileController.getUploadedFile(
                buildRequest("/uploads/izin/bukti_a.pdf", 100, "Admin"));
        assertEquals(200, adminIzin.getStatusCode().value());
        assertEquals(MediaType.APPLICATION_PDF, adminIzin.getHeaders().getContentType());

        // Fasil binaan (Fasil A) -> 200 OK
        ResponseEntity<Resource> fasilPresensi = fileController.getUploadedFile(
                buildRequest("/uploads/presensi/presensi_a.jpg", 201, "Fasil"));
        assertEquals(200, fasilPresensi.getStatusCode().value());

        ResponseEntity<Resource> fasilIzin = fileController.getUploadedFile(
                buildRequest("/uploads/izin/bukti_a.pdf", 201, "Fasil"));
        assertEquals(200, fasilIzin.getStatusCode().value());

        // Pemilik file (Penghuni A) -> 200 OK
        ResponseEntity<Resource> ownerPresensi = fileController.getUploadedFile(
                buildRequest("/uploads/presensi/presensi_a.jpg", 301, "Penghuni"));
        assertEquals(200, ownerPresensi.getStatusCode().value());

        ResponseEntity<Resource> ownerIzin = fileController.getUploadedFile(
                buildRequest("/uploads/izin/bukti_a.pdf", 301, "Penghuni"));
        assertEquals(200, ownerIzin.getStatusCode().value());
    }

    @Test
    @DisplayName("Akses Ditolak (Anti-IDOR): Unauthenticated=401; Penghuni lain, Fasil lain, suffix collision & direktori ilegal=403")
    void testUnauthorizedAndIdorRejected() {
        // Unauthenticated -> 401
        assertEquals(401, fileController.getUploadedFile(
                buildRequest("/uploads/izin/bukti_a.pdf", null, null)).getStatusCode().value());

        // Penghuni lain (Penghuni B) mengakses file milik Penghuni A -> 403
        assertEquals(403, fileController.getUploadedFile(
                buildRequest("/uploads/presensi/presensi_a.jpg", 302, "Penghuni")).getStatusCode().value());
        assertEquals(403, fileController.getUploadedFile(
                buildRequest("/uploads/izin/bukti_a.pdf", 302, "Penghuni")).getStatusCode().value());

        // Fasil lain (Fasil B) mengakses file milik binaan Fasil A -> 403
        assertEquals(403, fileController.getUploadedFile(
                buildRequest("/uploads/presensi/presensi_a.jpg", 202, "Fasil")).getStatusCode().value());
        assertEquals(403, fileController.getUploadedFile(
                buildRequest("/uploads/izin/bukti_a.pdf", 202, "Fasil")).getStatusCode().value());

        // Suffix collision (nama parsial 'a.jpg' tidak boleh lolos meski repository mengembalikan presensi_a.jpg) -> 403
        when(presensiRepository.findFirstByFotoWajahEndingWith("a.jpg")).thenReturn(Optional.of(presensiA));
        assertEquals(403, fileController.getUploadedFile(
                buildRequest("/uploads/presensi/a.jpg", 301, "Penghuni")).getStatusCode().value());

        // File tidak terdaftar di DB bagi Penghuni/Fasil -> 403
        when(izinRepository.findFirstByFileBuktiEndingWith("orphan.pdf")).thenReturn(Optional.empty());
        assertEquals(403, fileController.getUploadedFile(
                buildRequest("/uploads/izin/orphan.pdf", 301, "Penghuni")).getStatusCode().value());

        // Direktori di luar whitelist / dotfile / nested subfolder -> 403
        assertEquals(403, fileController.getUploadedFile(
                buildRequest("/uploads/other/secret.txt", 100, "Admin")).getStatusCode().value());
        assertEquals(403, fileController.getUploadedFile(
                buildRequest("/uploads/izin/.env", 100, "Admin")).getStatusCode().value());
        assertEquals(403, fileController.getUploadedFile(
                buildRequest("/uploads/izin/nested/bukti_a.pdf", 100, "Admin")).getStatusCode().value());
    }

    @Test
    @DisplayName("Path Traversal Protection: Pola .., %2e%2e, %2f, dan backslash wajib ditolak 400 Bad Request")
    void testPathTraversalRejected() {
        assertEquals(400, fileController.getUploadedFile(
                buildRequest("/uploads/../application.properties", 100, "Admin")).getStatusCode().value());
        assertEquals(400, fileController.getUploadedFile(
                buildRequest("/uploads/..%2Fapplication.properties", 100, "Admin")).getStatusCode().value());
        assertEquals(400, fileController.getUploadedFile(
                buildRequest("/uploads/izin/..%2f..%2fapplication.properties", 100, "Admin")).getStatusCode().value());
        assertEquals(400, fileController.getUploadedFile(
                buildRequest("/uploads/izin/%2e%2e/presensi/presensi_a.jpg", 100, "Admin")).getStatusCode().value());
        assertEquals(400, fileController.getUploadedFile(
                buildRequest("/uploads/izin/..\\presensi_a.jpg", 100, "Admin")).getStatusCode().value());
        assertEquals(400, fileController.getUploadedFile(
                buildRequest("/uploads/izin/..%5cpresensi_a.jpg", 100, "Admin")).getStatusCode().value());
    }

    @Test
    @DisplayName("Static Resource Guard: application.properties tidak mengekspos file:uploads/ & WebMvcConfig tidak mendaftarkan /uploads/**")
    void testNoStaticUploadExposureConfigured() throws IOException {
        Properties props = new Properties();
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("application.properties")) {
            assertNotNull(is, "application.properties harus ditemukan di classpath");
            props.load(is);
        }

        String staticLocations = props.getProperty("spring.web.resources.static-locations", "");
        assertFalse(staticLocations.toLowerCase().contains("uploads"),
                "spring.web.resources.static-locations tidak boleh mengekspos direktori uploads!");
        assertEquals("classpath:/static/", staticLocations.trim());

        String uploadDir = props.getProperty("app.upload.dir", "");
        assertEquals("${APP_UPLOAD_DIR:uploads}", uploadDir.trim());

        // Pastikan WebMvcConfig tidak mendaftarkan resource handler /uploads/**
        WebMvcConfig config = new WebMvcConfig();
        ResourceHandlerRegistry registry = mock(ResourceHandlerRegistry.class);
        config.addResourceHandlers(registry);
        verifyNoInteractions(registry);
    }
}
