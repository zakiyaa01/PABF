package com.unand.asrama.service;

import com.unand.asrama.dto.KoreksiPresensiRequest;
import com.unand.asrama.dto.PresensiRequest;
import com.unand.asrama.entity.AuditLog;
import com.unand.asrama.entity.Gedung;
import com.unand.asrama.entity.Izin;
import com.unand.asrama.entity.Presensi;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.AuditLogRepository;
import com.unand.asrama.repository.IzinRepository;
import com.unand.asrama.repository.PresensiRepository;
import com.unand.asrama.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

@Service
public class PresensiService {

    @Autowired
    private PresensiRepository presensiRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired(required = false)
    private IzinRepository izinRepository;

    @Autowired
    private WatermarkService watermarkService;

    @Value("${app.presensi.enforce-time-window:true}")
    private boolean enforceTimeWindow;

    @Value("${app.presensi.enforce-geofence:true}")
    private boolean enforceGeofence;

    @Value("${app.presensi.enforce-device-binding:true}")
    private boolean enforceDeviceBinding;

    // Timezone & Server Time Window Definitions (Asia/Jakarta / WIB)
    public static final ZoneId ZONE_WIB = ZoneId.of("Asia/Jakarta");

    // Presensi Subuh: 04.00 - 06.00 WIB
    public static final LocalTime SUBUH_START = LocalTime.of(4, 0, 0);
    public static final LocalTime SUBUH_END = LocalTime.of(6, 0, 59, 999_999_999);

    // Presensi Malam: 18.00 - 20.30 WIB
    public static final LocalTime MALAM_START = LocalTime.of(18, 0, 0);
    public static final LocalTime MALAM_END = LocalTime.of(20, 30, 59, 999_999_999);

    /**
     * Validasi waktu presensi berbasis Server Time (WIB).
     * Subuh: 04.00 - 06.00 WIB.
     * Malam: 18.00 - 20.30 WIB.
     */
    public void validateTimeWindow(LocalTime currentTime, Presensi.JenisPresensi jenisPresensi) {
        if (!enforceTimeWindow) {
            return;
        }
        if (jenisPresensi == Presensi.JenisPresensi.SUBUH) {
            if (currentTime.isBefore(SUBUH_START) || currentTime.isAfter(SUBUH_END)) {
                throw new RuntimeException("Presensi Subuh hanya dapat dilakukan pada pukul 04.00–06.00 WIB.");
            }
        } else if (jenisPresensi == Presensi.JenisPresensi.MALAM) {
            if (currentTime.isBefore(MALAM_START) || currentTime.isAfter(MALAM_END)) {
                throw new RuntimeException("Presensi Malam hanya dapat dilakukan pada pukul 18.00–20.30 WIB.");
            }
        }
    }

    @Transactional
    public Presensi submitPresensi(PresensiRequest request) {
        return submitPresensi(request, (String) null);
    }

    @Deprecated
    @Transactional
    public Presensi submitPresensi(PresensiRequest request, boolean bypassTimeGate) {
        // Mekanisme bypass dihapus/diabaikan secara permanen demi kepatuhan keamanan
        return submitPresensi(request, (String) null);
    }

    @Transactional
    public Presensi submitPresensi(PresensiRequest request, String authenticatedEmail) {
        // 1. Identify User EKSKLUSIF dari sesi terautentikasi (JWT)
        if (authenticatedEmail == null || authenticatedEmail.trim().isEmpty()) {
            throw new SecurityException("Autentikasi JWT diperlukan untuk melakukan presensi!");
        }
        User user = userRepository.findByEmail(authenticatedEmail.trim())
                .orElseThrow(() -> new RuntimeException("Penghuni tidak ditemukan di database!"));

        // Keamanan anti-spoofing: cegah request memakai NIM atau userId pengguna lain
        if (request.getNim() != null && !request.getNim().trim().isEmpty()) {
            if (user.getNim() == null || !user.getNim().equalsIgnoreCase(request.getNim().trim())) {
                throw new SecurityException("Pelanggaran Keamanan: Anda tidak diizinkan melakukan presensi menggunakan akun penghuni lain!");
            }
        }
        if (request.getUserId() != null && !user.getId().equals(request.getUserId())) {
            throw new SecurityException("Pelanggaran Keamanan: Anda tidak diizinkan melakukan presensi menggunakan akun penghuni lain!");
        }

        if (Boolean.FALSE.equals(user.getIsActive())) {
            throw new RuntimeException("Akun Anda telah dinonaktifkan oleh Admin Asrama.");
        }

        // 2. Anti-Spoofing & Emulator Detection
        if (Boolean.TRUE.equals(request.getIsMockLocation())) {
            throw new SecurityException("Deteksi Pelanggaran: Fake GPS / Mock Location terdeteksi aktif! Presensi ditolak.");
        }
        if (Boolean.TRUE.equals(request.getIsEmulator())) {
            throw new SecurityException("Deteksi Lingkungan Ilegal: Terdeteksi dijalankan pada Emulator! Presensi wajib menggunakan perangkat HP fisik.");
        }

        // 3. Biometric Device Binding & Single-Device Lock
        if (request.getDeviceDeviceId() != null && !request.getDeviceDeviceId().trim().isEmpty()) {
            String incomingDeviceId = request.getDeviceDeviceId().trim();
            if (user.getDeviceId() == null || user.getDeviceId().trim().isEmpty()) {
                user.setDeviceId(incomingDeviceId);
                userRepository.save(user);
            } else if (enforceDeviceBinding && user.getRole() == User.Role.Penghuni && !user.getDeviceId().equalsIgnoreCase(incomingDeviceId)) {
                throw new SecurityException("Single-Device Lock: Akun NIM " + user.getNim() +
                        " telah terikat pada perangkat lain (ID: " + user.getDeviceId() + "). Penitipan presensi dilarang!");
            }
        }

        // 4. Server Time-Gated Window (Zona Waktu Asia/Jakarta secara konsisten)
        ZonedDateTime nowWib = ZonedDateTime.now(ZONE_WIB);
        LocalDate today = nowWib.toLocalDate();
        LocalDateTime now = nowWib.toLocalDateTime();
        LocalTime currentTime = nowWib.toLocalTime();

        Presensi.JenisPresensi jenisPresensi;
        if (request.getJenisPresensi() != null && request.getJenisPresensi().equalsIgnoreCase("MALAM")) {
            jenisPresensi = Presensi.JenisPresensi.MALAM;
        } else {
            jenisPresensi = Presensi.JenisPresensi.SUBUH;
        }

        // Validasi waktu server: Menolak presensi jika di luar jadwal
        validateTimeWindow(currentTime, jenisPresensi);

        // 5. Auto-Lock & Duplicate Presence Prevention
        Optional<Presensi> existing = presensiRepository.findByUserIdAndTanggalAndJenisPresensi(
                user.getId(), today, jenisPresensi
        );
        if (existing.isPresent()) {
            throw new RuntimeException("Tombol Terkunci (Auto-Lock): Anda sudah berhasil mencatat Presensi " +
                    jenisPresensi + " untuk hari ini (" + today + ")!");
        }

        // 6. Validasi Geofencing Berdasarkan Gedung Asrama Penghuni
        // Identifikasi gedung asrama tempat penghuni terdaftar: user -> kamar -> gedung
        if (user.getKamar() == null || user.getKamar().getGedung() == null) {
            throw new RuntimeException("Koordinat gedung asrama belum tersedia. Silakan hubungi administrator.");
        }

        Gedung gedung = user.getKamar().getGedung();
        if (gedung.getLatitude() == null || gedung.getLongitude() == null) {
            throw new RuntimeException("Koordinat gedung asrama belum tersedia. Silakan hubungi administrator.");
        }

        // Validasi ketersediaan koordinat GPS dari penghuni
        if (request.getLatitude() == null || request.getLongitude() == null) {
            throw new RuntimeException("Aktifkan GPS atau izinkan akses lokasi pada browser untuk melakukan presensi.");
        }

        double userLat = request.getLatitude().doubleValue();
        double userLon = request.getLongitude().doubleValue();

        // Validasi koordinat tidak di luar batas geografis atau default (0,0)
        if (userLat < -90.0 || userLat > 90.0 || userLon < -180.0 || userLon > 180.0 || (userLat == 0.0 && userLon == 0.0)) {
            throw new RuntimeException("Aktifkan GPS atau izinkan akses lokasi pada browser untuk melakukan presensi.");
        }

        double centerLat = gedung.getLatitude().doubleValue();
        double centerLon = gedung.getLongitude().doubleValue();
        String namaGedung = gedung.getNama() != null ? gedung.getNama() : "Gedung Asrama";

        // Hitung jarak menggunakan rumus Haversine
        double distance = calculateHaversineDistanceMeters(centerLat, centerLon, userLat, userLon);
        final double MAX_RADIUS = 50.0; // Maksimal 50 meter

        if (enforceGeofence && distance > MAX_RADIUS) {
            long roundedDistance = Math.round(distance);
            throw new RuntimeException(String.format("Anda berada di luar radius presensi. Jarak Anda dari gedung asrama adalah %d meter.", roundedDistance));
        }

        // 7. Dynamic Geotagging & Watermarking on Selfie Photo
        String savedPhotoPath = null;
        if (request.getPhotoBase64() != null && !request.getPhotoBase64().trim().isEmpty()) {
            savedPhotoPath = watermarkService.processAndSaveWatermarkedPhoto(
                    request.getPhotoBase64(),
                    user.getNim(),
                    user.getNama(),
                    namaGedung,
                    userLat,
                    userLon,
                    request.getAccuracyMeters(),
                    distance,
                    now
            );
        }

        // 8. Build & Save Presensi Record (Status: Hadir)
        Presensi presensi = new Presensi();
        presensi.setUser(user);
        presensi.setTanggal(today);
        presensi.setWaktuAbsen(now);
        presensi.setJenisPresensi(jenisPresensi);
        presensi.setStatus(Presensi.StatusPresensi.Hadir);
        presensi.setLatitude(BigDecimal.valueOf(userLat));
        presensi.setLongitude(BigDecimal.valueOf(userLon));
        presensi.setAccuracyMeters(request.getAccuracyMeters() != null ? request.getAccuracyMeters() : 5.0);
        presensi.setDistanceMeters(distance);
        presensi.setIsMockLocation(request.getIsMockLocation());
        presensi.setIsEmulator(request.getIsEmulator());
        presensi.setWifiBssid(request.getWifiBssid());
        presensi.setDeviceId(request.getDeviceDeviceId() != null ? request.getDeviceDeviceId() : user.getDeviceId());
        presensi.setDeviceTimestamp(request.getDeviceTimestamp() != null ? request.getDeviceTimestamp() : now.toString());
        presensi.setFotoWajah(savedPhotoPath);
        presensi.setKeterangan(request.getKeterangan() != null ? request.getKeterangan() : (jenisPresensi + " - Sukses"));

        return presensiRepository.save(presensi);
    }

    public static double calculateHaversineDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
        final int EARTH_RADIUS = 6371000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS * c;
    }

    @Transactional
    public Presensi koreksiPresensi(Integer presensiId, KoreksiPresensiRequest request, Integer fasilId, String fasilNama, String ipAddress) {
        Presensi presensi = presensiRepository.findById(presensiId)
                .orElseThrow(() -> new RuntimeException("Data presensi ID " + presensiId + " tidak ditemukan!"));

        String statusLama = presensi.getStatus().name();
        String statusBaru = request.getStatusBaru().name();

        presensi.setStatus(request.getStatusBaru());
        presensi.setKeterangan((presensi.getKeterangan() != null ? presensi.getKeterangan() + " | " : "") +
                "[Koreksi Fasil " + fasilNama + ": " + request.getAlasan() + "]");

        Presensi updated = presensiRepository.save(presensi);

        // Immutable Audit Trail Log entry
        AuditLog auditLog = new AuditLog(
                updated,
                fasilId != null ? fasilId : 0,
                fasilNama != null ? fasilNama : "Fasilitator",
                statusLama,
                statusBaru,
                ipAddress,
                request.getAlasan()
        );
        auditLogRepository.save(auditLog);

        return updated;
    }

    public List<Presensi> getPresensiUser(Integer userId) {
        return enrichWithBuktiIzin(presensiRepository.findByUserIdOrderByWaktuAbsenDesc(userId));
    }

    public List<Presensi> getAllPresensi() {
        return enrichWithBuktiIzin(presensiRepository.findAllByOrderByWaktuAbsenDesc());
    }

    public List<Presensi> getPresensiByDate(LocalDate date) {
        return enrichWithBuktiIzin(presensiRepository.findByTanggalOrderByWaktuAbsenDesc(date));
    }

    public List<Presensi> getPresensiByDateRange(LocalDate start, LocalDate end) {
        return enrichWithBuktiIzin(presensiRepository.findByTanggalBetweenOrderByWaktuAbsenDesc(start, end));
    }

    public List<Presensi> getPresensiFasilBinaan(Integer fasilId, LocalDate tanggal) {
        List<Presensi> list = (tanggal != null)
                ? presensiRepository.findByUserFasilIdAndTanggalOrderByWaktuAbsenDesc(fasilId, tanggal)
                : presensiRepository.findByUserFasilIdOrderByWaktuAbsenDesc(fasilId);
        return enrichWithBuktiIzin(list);
    }

    private List<Presensi> enrichWithBuktiIzin(List<Presensi> list) {
        if (list == null || list.isEmpty() || izinRepository == null) {
            return list;
        }
        Map<String, Izin> cache = new HashMap<>();
        for (Presensi p : list) {
            if (p.getUser() == null || p.getUser().getId() == null || p.getTanggal() == null) {
                continue;
            }
            if (p.getStatus() != Presensi.StatusPresensi.Izin && p.getStatus() != Presensi.StatusPresensi.Sakit) {
                continue;
            }
            String key = p.getUser().getId() + "|" + p.getTanggal();
            Izin matched;
            if (cache.containsKey(key)) {
                matched = cache.get(key);
            } else {
                List<Izin> approved = izinRepository.findByUserIdAndStatusAndTglMulaiLessThanEqualAndTglSelesaiGreaterThanEqual(
                        p.getUser().getId(), Izin.StatusIzin.Disetujui, p.getTanggal(), p.getTanggal()
                );
                matched = null;
                if (approved != null && !approved.isEmpty()) {
                    matched = approved.stream()
                            .filter(i -> i.getFileBukti() != null && !i.getFileBukti().isBlank())
                            .max(Comparator.comparing(Izin::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                            .orElse(approved.stream()
                                    .max(Comparator.comparing(Izin::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                                    .orElse(null));
                }
                cache.put(key, matched);
            }
            if (matched != null) {
                p.setIzinId(matched.getId());
                p.setIzinKategori(matched.getKategori() != null ? matched.getKategori().name() : null);
                if (matched.getFileBukti() != null && !matched.getFileBukti().isBlank()) {
                    p.setBuktiIzinUrl(matched.getFileBukti());
                }
            }
        }
        return list;
    }

    public Map<String, Object> getStatusPresensiHariIni(Integer userId) {
        LocalDate today = LocalDate.now(ZONE_WIB);
        LocalTime now = LocalTime.now(ZONE_WIB);

        Optional<Presensi> subuh = presensiRepository.findByUserIdAndTanggalAndJenisPresensi(
                userId, today, Presensi.JenisPresensi.SUBUH
        );
        Optional<Presensi> malam = presensiRepository.findByUserIdAndTanggalAndJenisPresensi(
                userId, today, Presensi.JenisPresensi.MALAM
        );

        Map<String, Object> result = new HashMap<>();
        result.put("today", today.toString());
        result.put("currentTime", now.toString().substring(0, 5));

        boolean isSubuhActive = !now.isBefore(SUBUH_START) && !now.isAfter(SUBUH_END);
        boolean isMalamActive = !now.isBefore(MALAM_START) && !now.isAfter(MALAM_END);

        Map<String, Object> subuhInfo = new HashMap<>();
        subuhInfo.put("sudahPresensi", subuh.isPresent());
        subuhInfo.put("record", subuh.orElse(null));
        subuhInfo.put("isActiveWindow", isSubuhActive);
        subuhInfo.put("isGracePeriod", false);
        subuhInfo.put("startTime", "04:00");
        subuhInfo.put("endTime", "06:00");
        result.put("subuh", subuhInfo);

        Map<String, Object> malamInfo = new HashMap<>();
        malamInfo.put("sudahPresensi", malam.isPresent());
        malamInfo.put("record", malam.orElse(null));
        malamInfo.put("isActiveWindow", isMalamActive);
        malamInfo.put("isGracePeriod", false);
        malamInfo.put("startTime", "18:00");
        malamInfo.put("endTime", "20:30");
        result.put("malam", malamInfo);

        // Building / Gedung details
        User user = userRepository.findById(userId).orElse(null);
        if (user != null && user.getKamar() != null && user.getKamar().getGedung() != null) {
            Gedung g = user.getKamar().getGedung();
            Map<String, Object> gedungInfo = new HashMap<>();
            gedungInfo.put("id", g.getId());
            gedungInfo.put("nama", g.getNama());
            gedungInfo.put("latitude", g.getLatitude());
            gedungInfo.put("longitude", g.getLongitude());
            gedungInfo.put("radiusMeter", 50.0);
            result.put("gedung", gedungInfo);
        } else {
            result.put("gedung", null);
        }

        return result;
    }

    public Map<String, Object> validateLocationForUser(String authenticatedEmail, Integer userId, Double latitude, Double longitude) {
        User user = null;
        if (authenticatedEmail != null && !authenticatedEmail.trim().isEmpty()) {
            user = userRepository.findByEmail(authenticatedEmail.trim()).orElse(null);
            if (user != null && userId != null && !user.getId().equals(userId)) {
                throw new SecurityException("Pelanggaran Keamanan: Anda tidak diizinkan memvalidasi lokasi atas nama penghuni lain!");
            }
        } else if (userId != null) {
            user = userRepository.findById(userId).orElse(null);
        }
        if (user == null) {
            throw new RuntimeException("Penghuni tidak ditemukan di database!");
        }

        Map<String, Object> resp = new HashMap<>();
        if (user.getKamar() == null || user.getKamar().getGedung() == null ||
            user.getKamar().getGedung().getLatitude() == null || user.getKamar().getGedung().getLongitude() == null) {
            resp.put("valid", false);
            resp.put("distance", null);
            resp.put("namaGedung", null);
            resp.put("message", "Koordinat gedung asrama belum tersedia. Silakan hubungi administrator.");
            return resp;
        }

        Gedung gedung = user.getKamar().getGedung();
        resp.put("namaGedung", gedung.getNama());
        resp.put("centerLat", gedung.getLatitude().doubleValue());
        resp.put("centerLon", gedung.getLongitude().doubleValue());

        if (latitude == null || longitude == null || (latitude == 0.0 && longitude == 0.0)) {
            resp.put("valid", false);
            resp.put("distance", null);
            resp.put("message", "Aktifkan GPS atau izinkan akses lokasi pada browser untuk melakukan presensi.");
            return resp;
        }

        double userLat = latitude;
        double userLon = longitude;
        if (userLat < -90.0 || userLat > 90.0 || userLon < -180.0 || userLon > 180.0) {
            resp.put("valid", false);
            resp.put("distance", null);
            resp.put("message", "Aktifkan GPS atau izinkan akses lokasi pada browser untuk melakukan presensi.");
            return resp;
        }

        double distance = calculateHaversineDistanceMeters(gedung.getLatitude().doubleValue(), gedung.getLongitude().doubleValue(), userLat, userLon);
        long roundedDistance = Math.round(distance);
        resp.put("distance", roundedDistance);

        if (distance > 50.0) {
            resp.put("valid", false);
            resp.put("message", String.format("Anda berada di luar radius presensi. Jarak Anda dari gedung asrama adalah %d meter.", roundedDistance));
        } else {
            resp.put("valid", true);
            resp.put("message", "Lokasi Anda valid. Silakan lanjutkan presensi.");
        }
        return resp;
    }

    public void assertCanAccessUserData(Integer targetUserId, Integer authUserId, String authRole) {
        if (authUserId == null || authRole == null) {
            throw new SecurityException("Autentikasi diperlukan.");
        }
        if ("Admin".equalsIgnoreCase(authRole)) {
            return;
        }
        if ("Penghuni".equalsIgnoreCase(authRole)) {
            if (!authUserId.equals(targetUserId)) {
                throw new SecurityException("Akses ditolak: Anda hanya dapat mengakses data presensi milik Anda sendiri.");
            }
            return;
        }
        if ("Fasil".equalsIgnoreCase(authRole)) {
            User target = userRepository.findById(targetUserId)
                    .orElseThrow(() -> new RuntimeException("Pengguna tidak ditemukan!"));
            if (target.getFasil() == null || !authUserId.equals(target.getFasil().getId())) {
                throw new SecurityException("Akses ditolak: Penghuni tersebut bukan merupakan binaan Anda.");
            }
            return;
        }
        throw new SecurityException("Akses ditolak.");
    }

    @Transactional
    public Presensi koreksiPresensiSecured(Integer presensiId, KoreksiPresensiRequest request,
                                           Integer actorId, String actorRole, String actorNama, String ipAddress) {
        if (actorId == null || actorRole == null) {
            throw new SecurityException("Autentikasi diperlukan untuk melakukan koreksi presensi.");
        }
        Presensi presensi = presensiRepository.findById(presensiId)
                .orElseThrow(() -> new RuntimeException("Data presensi ID " + presensiId + " tidak ditemukan!"));

        if ("Fasil".equalsIgnoreCase(actorRole)) {
            User pemilik = presensi.getUser();
            if (pemilik == null || pemilik.getFasil() == null || !actorId.equals(pemilik.getFasil().getId())) {
                throw new SecurityException("Akses ditolak: Anda hanya dapat mengoreksi presensi penghuni binaan Anda!");
            }
        } else if (!"Admin".equalsIgnoreCase(actorRole)) {
            throw new SecurityException("Akses ditolak: Hanya Fasilitator atau Admin yang dapat mengoreksi presensi.");
        }

        User actor = userRepository.findById(actorId).orElse(null);
        String authoritativeActorNama = (actor != null && actor.getNama() != null && !actor.getNama().isBlank())
                ? actor.getNama()
                : (actorNama != null && !actorNama.isBlank() ? actorNama : "Fasilitator");

        String normalizedIp = (ipAddress == null || ipAddress.isBlank() || "0:0:0:0:0:0:0:1".equals(ipAddress) || "::1".equals(ipAddress))
                ? "127.0.0.1"
                : ipAddress.trim();

        return koreksiPresensi(presensiId, request, actorId, authoritativeActorNama, normalizedIp);
    }

    public List<AuditLog> getAuditLogsForPresensiSecured(Integer presensiId, Integer authUserId, String authRole) {
        if ("Admin".equalsIgnoreCase(authRole)) {
            return auditLogRepository.findByPresensiIdOrderByTimestampDesc(presensiId);
        }
        if ("Fasil".equalsIgnoreCase(authRole)) {
            Presensi presensi = presensiRepository.findById(presensiId)
                    .orElseThrow(() -> new RuntimeException("Data presensi ID " + presensiId + " tidak ditemukan!"));
            if (presensi.getUser() == null || presensi.getUser().getFasil() == null
                    || !authUserId.equals(presensi.getUser().getFasil().getId())) {
                throw new SecurityException("Akses ditolak: Anda hanya dapat melihat audit log penghuni binaan Anda!");
            }
            return auditLogRepository.findByPresensiIdOrderByTimestampDesc(presensiId);
        }
        throw new SecurityException("Akses ditolak: Anda tidak berwenang mengakses Audit Log.");
    }

    public List<AuditLog> getAllAuditLogsForRole(Integer authUserId, String authRole) {
        if ("Admin".equalsIgnoreCase(authRole)) {
            return auditLogRepository.findAllByOrderByTimestampDesc();
        }
        if ("Fasil".equalsIgnoreCase(authRole)) {
            return auditLogRepository.findByPresensiUserFasilIdOrderByTimestampDesc(authUserId);
        }
        throw new SecurityException("Akses ditolak: Anda tidak berwenang mengakses Audit Log.");
    }

    public List<AuditLog> getAuditLogsForPresensi(Integer presensiId) {
        return auditLogRepository.findByPresensiIdOrderByTimestampDesc(presensiId);
    }

    public List<AuditLog> getAllAuditLogs() {
        return auditLogRepository.findAllByOrderByTimestampDesc();
    }
}
