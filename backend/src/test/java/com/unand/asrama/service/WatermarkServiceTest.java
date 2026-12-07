package com.unand.asrama.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class WatermarkServiceTest {

    @TempDir
    Path tempDir;

    private WatermarkService watermarkService;

    @BeforeEach
    void setUp() {
        watermarkService = new WatermarkService();
        ReflectionTestUtils.setField(watermarkService, "uploadBaseDir", tempDir.toString());
    }

    private String createValidPngBase64(int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(img, "png", baos));
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(baos.toByteArray());
    }

    @Test
    @DisplayName("Foto PNG valid berhasil diproses dengan watermark dan disimpan aman di direktori presensi")
    void testValidPngSavedWithWatermarkAndSanitizedNim() throws Exception {
        String validBase64 = createValidPngBase64(320, 240);
        String savedPath = watermarkService.processAndSaveWatermarkedPhoto(
                validBase64,
                "../2211521001/../../evil",
                "Farhan",
                "Gedung Putra A",
                -0.914231,
                100.466012,
                5.0,
                10.0,
                LocalDateTime.of(2026, 12, 7, 5, 0, 0)
        );

        assertNotNull(savedPath);
        assertTrue(savedPath.startsWith("/uploads/presensi/presensi_2211521001evil_"));
        assertTrue(savedPath.endsWith(".jpg"));
        assertFalse(savedPath.contains(".."));

        String filename = savedPath.substring("/uploads/presensi/".length());
        Path storedFile = tempDir.resolve("presensi").resolve(filename);
        assertTrue(Files.exists(storedFile));
        assertNotNull(ImageIO.read(storedFile.toFile()));
    }

    @Test
    @DisplayName("Raw bytes bukan gambar / MIME tidak valid / Base64 rusak ditolak (tidak ada saveRawFallback ke disk)")
    void testRejectsNonImageRawBytesAndInvalidMimeWithoutWritingDisk() throws Exception {
        String htmlPayload = "data:text/html;base64," + Base64.getEncoder().encodeToString("<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () ->
                watermarkService.processAndSaveWatermarkedPhoto(htmlPayload, "2211521001", "A", "G", 0.0, 0.0, 1.0, 1.0, null));

        String fakeJpgHeader = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString("NOT_A_REAL_JPEG".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () ->
                watermarkService.processAndSaveWatermarkedPhoto(fakeJpgHeader, "2211521001", "A", "G", 0.0, 0.0, 1.0, 1.0, null));

        // Magic byte JPEG palsu namun isi korup -> tetap ditolak, TIDAK boleh jatuh ke saveRawFallback
        byte[] corruptJpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00, 0x01, 0x02};
        String corruptBase64 = Base64.getEncoder().encodeToString(corruptJpeg);
        assertThrows(IllegalArgumentException.class, () ->
                watermarkService.processAndSaveWatermarkedPhoto(corruptBase64, "2211521001", "A", "G", 0.0, 0.0, 1.0, 1.0, null));

        Path presensiDir = tempDir.resolve("presensi");
        assertFalse(Files.exists(presensiDir), "File tidak valid tidak boleh menulis apa pun ke disk");
    }

    @Test
    @DisplayName("Payload melebihi batas ukuran 5MB ditolak sebelum alokasi gambar")
    void testRejectsOversizedPayload() {
        byte[] huge = new byte[5 * 1024 * 1024 + 10];
        huge[0] = (byte) 0xFF;
        huge[1] = (byte) 0xD8;
        huge[2] = (byte) 0xFF;
        String oversized = Base64.getEncoder().encodeToString(huge);

        assertThrows(IllegalArgumentException.class, () ->
                watermarkService.processAndSaveWatermarkedPhoto(oversized, "2211521001", "A", "G", 0.0, 0.0, 1.0, 1.0, null));
    }
}
