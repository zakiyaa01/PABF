package com.unand.asrama.controller;

import com.unand.asrama.entity.Izin;
import com.unand.asrama.entity.Presensi;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.IzinRepository;
import com.unand.asrama.repository.PresensiRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import java.util.regex.Pattern;

@RestController
public class FileController {

    private static final Pattern ALLOWED_SUBPATH_PATTERN =
            Pattern.compile("^(presensi|izin)/[A-Za-z0-9][A-Za-z0-9._-]*$");

    @Autowired
    private PresensiRepository presensiRepository;

    @Autowired
    private IzinRepository izinRepository;

    @Value("${app.upload.dir:uploads}")
    private String uploadBaseDir;

    @GetMapping("/uploads/**")
    public ResponseEntity<Resource> getUploadedFile(HttpServletRequest request) {
        try {
            Integer authUserId = (Integer) request.getAttribute("authenticatedUserId");
            String authRole = (String) request.getAttribute("authenticatedUserRole");

            if (authUserId == null || authRole == null || authRole.isBlank()) {
                return ResponseEntity.status(401).build();
            }

            String rawUri = request.getRequestURI();
            if (rawUri == null) {
                return ResponseEntity.badRequest().build();
            }

            int idx = rawUri.indexOf("/uploads/");
            if (idx == -1) {
                return ResponseEntity.notFound().build();
            }

            String rawSubPath = rawUri.substring(idx + "/uploads/".length());
            String decodedSubPath;
            try {
                decodedSubPath = URLDecoder.decode(rawSubPath, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ex) {
                return ResponseEntity.badRequest().build();
            }

            // Tolak seluruh pola path traversal (baik raw maupun URL-encoded)
            if (containsTraversalSequence(rawSubPath) || containsTraversalSequence(decodedSubPath)) {
                return ResponseEntity.badRequest().build();
            }

            // Hanya izinkan subpath whitelist presensi/<filename> atau izin/<filename>
            if (!ALLOWED_SUBPATH_PATTERN.matcher(decodedSubPath).matches()) {
                return ResponseEntity.status(403).build();
            }

            // Pemeriksaan otorisasi berbasis role & kepemilikan WAJIB sebelum menyentuh filesystem
            if (!isAuthorizedForFile(decodedSubPath, authUserId, authRole)) {
                return ResponseEntity.status(403).build();
            }

            Path baseDir = resolveBaseDirectory();
            Path targetPath = baseDir.resolve(decodedSubPath).normalize();
            if (!targetPath.startsWith(baseDir)) {
                return ResponseEntity.badRequest().build();
            }

            if (!Files.exists(targetPath) || !Files.isRegularFile(targetPath)) {
                return ResponseEntity.notFound().build();
            }

            // Cegah symlink escape keluar dari direktori upload yang dikonfigurasi
            Path realBaseDir = baseDir.toRealPath();
            Path realTargetPath = targetPath.toRealPath();
            if (!realTargetPath.startsWith(realBaseDir)) {
                return ResponseEntity.badRequest().build();
            }

            byte[] data = Files.readAllBytes(realTargetPath);
            ByteArrayResource resource = new ByteArrayResource(data);

            String fileName = realTargetPath.getFileName().toString();
            String contentType = resolveContentType(fileName, realTargetPath);

            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(contentType))
                    .cacheControl(CacheControl.noStore().cachePrivate())
                    .header("X-Content-Type-Options", "nosniff")
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + fileName + "\"")
                    .body(resource);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    private boolean containsTraversalSequence(String path) {
        if (path == null || path.isEmpty()) {
            return true;
        }
        String lower = path.toLowerCase();
        return lower.contains("..")
                || lower.contains("\\")
                || lower.contains("\0")
                || lower.contains("%2e")
                || lower.contains("%2f")
                || lower.contains("%5c");
    }

    private Path resolveBaseDirectory() {
        String configuredDir = (uploadBaseDir != null && !uploadBaseDir.isBlank())
                ? uploadBaseDir.trim()
                : "uploads";
        return Paths.get(configuredDir).toAbsolutePath().normalize();
    }

    private String resolveContentType(String fileName, Path path) throws IOException {
        String lower = fileName.toLowerCase();
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".pdf")) {
            return "application/pdf";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        String probed = Files.probeContentType(path);
        return probed != null ? probed : "application/octet-stream";
    }

    boolean isAuthorizedForFile(String subPath, Integer authUserId, String authRole) {
        if ("Admin".equalsIgnoreCase(authRole)) {
            return true;
        }

        String fileName = Paths.get(subPath).getFileName().toString();

        if (subPath.startsWith("presensi/")) {
            Optional<Presensi> presensiOpt = presensiRepository.findFirstByFotoWajahEndingWith(fileName);
            if (presensiOpt.isEmpty()) {
                return false;
            }
            String storedPath = presensiOpt.get().getFotoWajah();
            if (!matchesExactFileName(storedPath, fileName)) {
                return false;
            }
            return canAccessOwner(presensiOpt.get().getUser(), authUserId, authRole);
        }

        if (subPath.startsWith("izin/")) {
            Optional<Izin> izinOpt = izinRepository.findFirstByFileBuktiEndingWith(fileName);
            if (izinOpt.isEmpty()) {
                return false;
            }
            String storedPath = izinOpt.get().getFileBukti();
            if (!matchesExactFileName(storedPath, fileName)) {
                return false;
            }
            return canAccessOwner(izinOpt.get().getUser(), authUserId, authRole);
        }

        return false;
    }

    private boolean matchesExactFileName(String storedPath, String requestedFileName) {
        if (storedPath == null || storedPath.isBlank() || requestedFileName == null) {
            return false;
        }
        String normalized = storedPath.replace("\\", "/").trim();
        return normalized.equals(requestedFileName) || normalized.endsWith("/" + requestedFileName);
    }

    private boolean canAccessOwner(User owner, Integer authUserId, String authRole) {
        if (owner == null || authUserId == null) {
            return false;
        }
        if ("Penghuni".equalsIgnoreCase(authRole)) {
            return authUserId.equals(owner.getId());
        }
        if ("Fasil".equalsIgnoreCase(authRole)) {
            return owner.getFasil() != null && authUserId.equals(owner.getFasil().getId());
        }
        return false;
    }
}
