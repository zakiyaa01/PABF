package com.unand.asrama.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;

@Service
public class WatermarkService {

    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024; // 5 MB
    private static final int MAX_BASE64_LENGTH = 7_500_000;
    private static final int MAX_DIMENSION = 4096;
    private static final long MAX_PIXELS = 16_000_000L;
    private static final ZoneId ZONE_WIB = ZoneId.of("Asia/Jakarta");

    @Value("${app.upload.dir:uploads}")
    private String uploadBaseDir = "uploads";

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public String processAndSaveWatermarkedPhoto(
            String base64Image,
            String nim,
            String nama,
            String namaGedung,
            Double latitude,
            Double longitude,
            Double accuracyMeters,
            Double distanceMeters,
            LocalDateTime serverTimestamp
    ) {
        if (base64Image == null || base64Image.trim().isEmpty()) {
            return null;
        }

        String trimmedInput = base64Image.trim();
        if (trimmedInput.length() > MAX_BASE64_LENGTH) {
            throw new IllegalArgumentException("Ukuran foto presensi melebihi batas maksimal 5MB.");
        }

        String cleanBase64 = trimmedInput;
        int commaIdx = trimmedInput.indexOf(',');
        if (commaIdx >= 0) {
            String header = trimmedInput.substring(0, commaIdx).trim().toLowerCase(Locale.ROOT);
            if (!header.equals("data:image/jpeg;base64")
                    && !header.equals("data:image/jpg;base64")
                    && !header.equals("data:image/png;base64")) {
                throw new IllegalArgumentException("Format foto presensi tidak valid. Hanya JPG/JPEG atau PNG yang diperbolehkan.");
            }
            cleanBase64 = trimmedInput.substring(commaIdx + 1).trim();
        }

        byte[] imageBytes;
        try {
            imageBytes = Base64.getDecoder().decode(cleanBase64);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Format Base64 foto presensi tidak valid.");
        }

        if (imageBytes.length == 0) {
            throw new IllegalArgumentException("Data foto presensi kosong.");
        }
        if (imageBytes.length > MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("Ukuran foto presensi melebihi batas maksimal 5MB.");
        }
        if (!isJpeg(imageBytes) && !isPng(imageBytes)) {
            throw new IllegalArgumentException("Signature file foto presensi tidak valid. Hanya gambar JPG/JPEG atau PNG yang diperbolehkan.");
        }

        BufferedImage originalImage = readValidatedImage(imageBytes);
        int width = originalImage.getWidth();
        int height = originalImage.getHeight();

        // Create canvas for drawing watermark
        BufferedImage watermarked = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2d = watermarked.createGraphics();
        try {
            // Draw original image
            g2d.drawImage(originalImage, 0, 0, width, height, null);
            g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            // Watermark Banner Dimensions
            int bannerHeight = Math.max(90, (int) (height * 0.18));
            int bannerY = height - bannerHeight;

            // Semi-transparent dark background banner
            g2d.setColor(new Color(15, 23, 42, 210)); // Dark navy slate with alpha
            g2d.fillRect(0, bannerY, width, bannerHeight);

            // Accent border line (Gold / Royal Blue)
            g2d.setColor(new Color(245, 158, 11)); // Amber / Gold
            g2d.setStroke(new BasicStroke(Math.max(2, (float) (height * 0.005))));
            g2d.drawLine(0, bannerY, width, bannerY);

            // Font configurations
            int baseFontSize = Math.max(12, (int) (bannerHeight * 0.16));
            Font titleFont = new Font("SansSerif", Font.BOLD, (int) (baseFontSize * 1.15));
            Font textFont = new Font("SansSerif", Font.PLAIN, baseFontSize);

            int textX = Math.max(15, (int) (width * 0.03));
            int lineSpacing = (int) (baseFontSize * 1.35);
            int currentY = bannerY + (int) (bannerHeight * 0.25);

            // Line 1: Header / Branding
            g2d.setFont(titleFont);
            g2d.setColor(new Color(251, 191, 36)); // Light Amber
            g2d.drawString("SIA-ASRAMA UNIVERSITAS ANDALAS | GEOTAGGED", textX, currentY);

            // Line 2: Identity & Gedung
            currentY += lineSpacing;
            g2d.setFont(textFont);
            g2d.setColor(Color.WHITE);
            String line2 = "NIM: " + (nim != null ? nim : "-") + " | " + (nama != null ? nama : "-") + " | " + (namaGedung != null ? namaGedung : "-");
            g2d.drawString(line2, textX, currentY);

            // Line 3: Server Timestamp (Asia/Jakarta)
            currentY += lineSpacing;
            g2d.setColor(new Color(226, 232, 240));
            String formattedTime = serverTimestamp != null
                    ? serverTimestamp.format(FORMATTER)
                    : LocalDateTime.now(ZONE_WIB).format(FORMATTER);
            String line3 = "Waktu Server: " + formattedTime + " WIB (Anti-Jam HP)";
            g2d.drawString(line3, textX, currentY);

            // Line 4: Geolocation Coordinates & Precision
            currentY += lineSpacing;
            g2d.setColor(new Color(148, 163, 184));
            String line4 = String.format("Koordinat: %.6f, %.6f | Akurasi: %.1fm | Jarak Gedung: %.1fm",
                    latitude != null ? latitude : 0.0,
                    longitude != null ? longitude : 0.0,
                    accuracyMeters != null ? accuracyMeters : 0.0,
                    distanceMeters != null ? distanceMeters : 0.0);
            g2d.drawString(line4, textX, currentY);
        } finally {
            g2d.dispose();
        }

        try {
            Path baseDir = Paths.get(uploadBaseDir != null && !uploadBaseDir.isBlank() ? uploadBaseDir : "uploads")
                    .toAbsolutePath()
                    .normalize();
            Path presensiDir = baseDir.resolve("presensi").normalize();
            if (!presensiDir.startsWith(baseDir)) {
                throw new SecurityException("Direktori penyimpanan foto presensi tidak valid.");
            }
            Files.createDirectories(presensiDir);

            String safeNim = sanitizeNim(nim);
            String filename = "presensi_" + safeNim + "_" + System.currentTimeMillis() + "_"
                    + UUID.randomUUID().toString().substring(0, 8) + ".jpg";
            Path outputPath = presensiDir.resolve(filename).normalize();
            if (!outputPath.startsWith(presensiDir)) {
                throw new SecurityException("Nama file foto presensi tidak valid.");
            }

            boolean written = ImageIO.write(watermarked, "jpg", outputPath.toFile());
            if (!written) {
                throw new IllegalStateException("Gagal menyimpan foto presensi ter-watermark.");
            }
            return "/uploads/presensi/" + filename;
        } catch (IOException ex) {
            throw new IllegalStateException("Gagal menulis file foto presensi ke penyimpanan.", ex);
        }
    }

    private BufferedImage readValidatedImage(byte[] imageBytes) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(imageBytes))) {
            if (iis == null) {
                throw new IllegalArgumentException("Stream foto presensi tidak dapat dibaca.");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("Format gambar foto presensi tidak dikenali. Hanya JPG/JPEG atau PNG yang diperbolehkan.");
            }
            ImageReader reader = readers.next();
            try {
                String formatName = reader.getFormatName();
                if (formatName == null
                        || (!formatName.equalsIgnoreCase("jpeg")
                        && !formatName.equalsIgnoreCase("jpg")
                        && !formatName.equalsIgnoreCase("png"))) {
                    throw new IllegalArgumentException("Format gambar foto presensi tidak didukung.");
                }
                reader.setInput(iis, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0
                        || width > MAX_DIMENSION || height > MAX_DIMENSION
                        || (long) width * height > MAX_PIXELS) {
                    throw new IllegalArgumentException("Dimensi foto presensi tidak valid atau melebihi batas maksimal (4096x4096).");
                }
                BufferedImage img = reader.read(0);
                if (img == null) {
                    throw new IllegalArgumentException("File foto presensi rusak atau tidak dapat didekode.");
                }
                return img;
            } finally {
                reader.dispose();
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("File foto presensi rusak atau tidak valid.");
        }
    }

    private static boolean isJpeg(byte[] bytes) {
        return bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF;
    }

    private static boolean isPng(byte[] bytes) {
        return bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A;
    }

    private static String sanitizeNim(String nim) {
        if (nim == null || nim.isBlank()) {
            return "user";
        }
        String sanitized = nim.replaceAll("[^a-zA-Z0-9_-]", "");
        if (sanitized.isEmpty()) {
            return "user";
        }
        return sanitized.length() > 40 ? sanitized.substring(0, 40) : sanitized;
    }
}
