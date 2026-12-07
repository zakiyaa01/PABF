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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

@RestController
@CrossOrigin(origins = "*")
public class FileController {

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

            if (authUserId == null || authRole == null) {
                return ResponseEntity.status(401).build();
            }

            String uri = request.getRequestURI();
            int idx = uri.indexOf("/uploads/");
            if (idx == -1) {
                return ResponseEntity.notFound().build();
            }
            String subPath = uri.substring(idx + "/uploads/".length());
            // Sanitize / prevent path traversal
            if (subPath.contains("..") || subPath.contains("\\")) {
                return ResponseEntity.badRequest().build();
            }
            if (!subPath.matches("^(presensi|izin)/[A-Za-z0-9._-]+$")) {
                return ResponseEntity.status(403).build();
            }

            // Ownership / RBAC authorization check
            if (!isAuthorizedForFile(subPath, authUserId, authRole)) {
                return ResponseEntity.status(403).build();
            }

            Path[] candidatePaths = new Path[] {
                Paths.get(uploadBaseDir, subPath),
                Paths.get("uploads", subPath),
                Paths.get("backend", "uploads", subPath),
                Paths.get("..", "uploads", subPath),
                Paths.get("c:/Users/USER/Downloads/PRESENSI ASRAMA UNAND/uploads", subPath),
                Paths.get("c:/Users/USER/Downloads/PRESENSI ASRAMA UNAND/backend/uploads", subPath)
            };

            Path foundPath = null;
            for (Path p : candidatePaths) {
                if (Files.exists(p) && Files.isRegularFile(p)) {
                    foundPath = p;
                    break;
                }
            }

            if (foundPath == null) {
                return ResponseEntity.notFound().build();
            }

            byte[] data = Files.readAllBytes(foundPath);
            ByteArrayResource resource = new ByteArrayResource(data);

            String fileName = foundPath.getFileName().toString().toLowerCase();
            String contentType;
            if (fileName.endsWith(".png")) {
                contentType = "image/png";
            } else if (fileName.endsWith(".pdf")) {
                contentType = "application/pdf";
            } else if (fileName.endsWith(".jpg") || fileName.endsWith(".jpeg")) {
                contentType = "image/jpeg";
            } else {
                contentType = Files.probeContentType(foundPath);
                if (contentType == null) {
                    contentType = "application/octet-stream";
                }
            }

            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(contentType))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + foundPath.getFileName().toString() + "\"")
                    .body(resource);
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    private boolean isAuthorizedForFile(String subPath, Integer authUserId, String authRole) {
        if ("Admin".equalsIgnoreCase(authRole)) {
            return true;
        }

        String fileName = Paths.get(subPath).getFileName().toString();

        if (subPath.startsWith("presensi/")) {
            Optional<Presensi> presensiOpt = presensiRepository.findFirstByFotoWajahEndingWith(fileName);
            if (presensiOpt.isEmpty()) {
                return false;
            }
            return canAccessOwner(presensiOpt.get().getUser(), authUserId, authRole);
        }

        if (subPath.startsWith("izin/")) {
            Optional<Izin> izinOpt = izinRepository.findFirstByFileBuktiEndingWith(fileName);
            if (izinOpt.isEmpty()) {
                return false;
            }
            return canAccessOwner(izinOpt.get().getUser(), authUserId, authRole);
        }

        return false;
    }

    private boolean canAccessOwner(User owner, Integer authUserId, String authRole) {
        if (owner == null) {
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
