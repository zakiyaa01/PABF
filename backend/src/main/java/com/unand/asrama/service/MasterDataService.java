package com.unand.asrama.service;

import com.unand.asrama.dto.UserManageRequest;
import com.unand.asrama.entity.FasilAlokasi;
import com.unand.asrama.entity.Gedung;
import com.unand.asrama.entity.Kamar;
import com.unand.asrama.entity.Presensi;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.FasilAlokasiRepository;
import com.unand.asrama.repository.GedungRepository;
import com.unand.asrama.repository.KamarRepository;
import com.unand.asrama.repository.PresensiRepository;
import com.unand.asrama.repository.UserRepository;
import com.unand.asrama.security.TokenRevocationService;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class MasterDataService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GedungRepository gedungRepository;

    @Autowired
    private KamarRepository kamarRepository;

    @Autowired
    private PresensiRepository presensiRepository;

    @Autowired
    private FasilAlokasiRepository fasilAlokasiRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired(required = false)
    private TokenRevocationService tokenRevocationService;

    public List<User> getAllUsers(User.Role role) {
        if (role != null) {
            return userRepository.findByRole(role);
        }
        return userRepository.findAll();
    }

    public User getUserById(Integer id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Pengguna ID " + id + " tidak ditemukan!"));
    }

    @Transactional
    public User createUser(UserManageRequest request) {
        if (request.getEmail() != null && userRepository.findByEmail(request.getEmail()).isPresent()) {
            throw new RuntimeException("Email '" + request.getEmail() + "' sudah terdaftar!");
        }
        if (request.getNim() != null && !request.getNim().isEmpty() && userRepository.findByNim(request.getNim()).isPresent()) {
            throw new RuntimeException("NIM '" + request.getNim() + "' sudah terdaftar!");
        }

        User user = new User();
        user.setNim(request.getNim());
        user.setNama(request.getNama());
        user.setAsal(request.getAsal());
        user.setJenisKelamin(request.getJenisKelamin());
        user.setEmail(request.getEmail());
        user.setPassword(passwordEncoder.encode(request.getPassword() != null && !request.getPassword().isEmpty() ? request.getPassword() : "asrama123"));
        user.setRole(request.getRole() != null ? request.getRole() : User.Role.Penghuni);
        user.setIsActive(request.getIsActive() != null ? request.getIsActive() : true);
        user.setDeviceId(request.getDeviceId());
        user.setLorongBinaan(request.getLorongBinaan());

        if (request.getKamarId() != null) {
            kamarRepository.findById(request.getKamarId()).ifPresent(user::setKamar);
        }
        if (request.getFasilId() != null) {
            userRepository.findById(request.getFasilId()).ifPresent(user::setFasil);
        }

        return userRepository.save(user);
    }

    @Transactional
    public User updateUser(Integer id, UserManageRequest request) {
        User user = getUserById(id);

        if (request.getNama() != null) user.setNama(request.getNama());
        if (request.getNim() != null) user.setNim(request.getNim());
        if (request.getAsal() != null) user.setAsal(request.getAsal());
        if (request.getJenisKelamin() != null) user.setJenisKelamin(request.getJenisKelamin());
        if (request.getEmail() != null) user.setEmail(request.getEmail());
        if (request.getRole() != null) user.setRole(request.getRole());
        if (request.getIsActive() != null) user.setIsActive(request.getIsActive());
        if (request.getDeviceId() != null) user.setDeviceId(request.getDeviceId().isEmpty() ? null : request.getDeviceId());
        if (request.getLorongBinaan() != null) user.setLorongBinaan(request.getLorongBinaan());

        if (request.getPassword() != null && !request.getPassword().trim().isEmpty()) {
            user.setPassword(passwordEncoder.encode(request.getPassword().trim()));
        }

        if (request.getKamarId() != null) {
            kamarRepository.findById(request.getKamarId()).ifPresent(user::setKamar);
        }

        if (request.getFasilId() != null) {
            userRepository.findById(request.getFasilId()).ifPresent(user::setFasil);
        }

        return userRepository.save(user);
    }

    @Transactional
    public void resetPassword(Integer id, String newPassword) {
        User user = getUserById(id);
        user.setPassword(passwordEncoder.encode(newPassword != null ? newPassword : "password123"));
        userRepository.save(user);
        if (tokenRevocationService != null) {
            tokenRevocationService.revokeAllUserTokensBefore(id, System.currentTimeMillis());
        }
    }

    @Transactional
    public User toggleActive(Integer id) {
        return toggleActive(id, null);
    }

    @Transactional
    public User toggleActive(Integer id, Integer actorId) {
        User user = getUserById(id);
        boolean currentlyActive = Boolean.TRUE.equals(user.getIsActive());
        if (currentlyActive && actorId != null && actorId.equals(user.getId())) {
            throw new IllegalArgumentException("Administrator tidak diperbolehkan menonaktifkan akunnya sendiri!");
        }
        user.setIsActive(!currentlyActive);
        return userRepository.save(user);
    }

    // --- Master Gedung CRUD ---

    public List<Gedung> getAllGedung() {
        return gedungRepository.findAll();
    }

    @Transactional
    public Gedung createGedung(Gedung request) {
        validateGedungInput(request, null);
        Gedung gedung = new Gedung();
        gedung.setNama(request.getNama().trim());
        gedung.setLatitude(request.getLatitude());
        gedung.setLongitude(request.getLongitude());
        gedung.setRadiusMeter(request.getRadiusMeter() != null ? request.getRadiusMeter() : 50.0);
        gedung.setWifiBssid(request.getWifiBssid() != null && !request.getWifiBssid().trim().isEmpty()
                ? request.getWifiBssid().trim()
                : null);
        return gedungRepository.save(gedung);
    }

    @Transactional
    public Gedung updateGedung(Integer id, Gedung request) {
        Gedung existing = gedungRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Gedung ID " + id + " tidak ditemukan!"));
        validateGedungInput(request, id);

        existing.setNama(request.getNama().trim());
        existing.setLatitude(request.getLatitude());
        existing.setLongitude(request.getLongitude());
        existing.setRadiusMeter(request.getRadiusMeter() != null ? request.getRadiusMeter() : 50.0);
        existing.setWifiBssid(request.getWifiBssid() != null && !request.getWifiBssid().trim().isEmpty()
                ? request.getWifiBssid().trim()
                : null);
        return gedungRepository.save(existing);
    }

    @Transactional
    public void deleteGedung(Integer id) {
        Gedung existing = gedungRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Gedung ID " + id + " tidak ditemukan!"));
        List<Kamar> kamars = kamarRepository.findByGedungId(id);
        if (kamars != null && !kamars.isEmpty()) {
            throw new IllegalStateException(
                    "Gedung '" + existing.getNama() + "' tidak dapat dihapus karena masih memiliki " + kamars.size() + " kamar terdaftar!"
            );
        }
        List<FasilAlokasi> alokasiList = fasilAlokasiRepository.findByGedungId(id);
        if (alokasiList != null && !alokasiList.isEmpty()) {
            throw new IllegalStateException(
                    "Gedung '" + existing.getNama() + "' tidak dapat dihapus karena masih memiliki " + alokasiList.size() + " alokasi Fasilitator aktif!"
            );
        }
        gedungRepository.delete(existing);
    }

    private void validateGedungInput(Gedung request, Integer excludeId) {
        if (request == null || request.getNama() == null || request.getNama().trim().isEmpty()) {
            throw new IllegalArgumentException("Nama gedung wajib diisi!");
        }
        String trimmedNama = request.getNama().trim();
        if (trimmedNama.length() > 100) {
            throw new IllegalArgumentException("Nama gedung maksimal 100 karakter!");
        }
        boolean duplicate = gedungRepository.findAll().stream()
                .anyMatch(g -> g.getNama() != null
                        && g.getNama().trim().equalsIgnoreCase(trimmedNama)
                        && (excludeId == null || !excludeId.equals(g.getId())));
        if (duplicate) {
            throw new IllegalArgumentException("Nama gedung '" + trimmedNama + "' sudah terdaftar!");
        }
        if (request.getLatitude() == null || request.getLongitude() == null) {
            throw new IllegalArgumentException("Koordinat Latitude dan Longitude gedung wajib diisi!");
        }
        BigDecimal lat = request.getLatitude();
        BigDecimal lon = request.getLongitude();
        if (lat.compareTo(BigDecimal.valueOf(-90)) < 0 || lat.compareTo(BigDecimal.valueOf(90)) > 0) {
            throw new IllegalArgumentException("Latitude gedung harus berada di antara -90 dan 90!");
        }
        if (lon.compareTo(BigDecimal.valueOf(-180)) < 0 || lon.compareTo(BigDecimal.valueOf(180)) > 0) {
            throw new IllegalArgumentException("Longitude gedung harus berada di antara -180 dan 180!");
        }
        double radius = request.getRadiusMeter() != null ? request.getRadiusMeter() : 50.0;
        if (radius <= 0 || radius > 5000) {
            throw new IllegalArgumentException("Radius validasi geofence harus lebih dari 0 dan maksimal 5000 meter!");
        }
    }

    // --- Master Kamar CRUD ---

    public List<Kamar> getAllKamar() {
        return kamarRepository.findAll();
    }

    @Transactional
    public Kamar createKamar(String noKamar, Integer lantai, String lorong, Integer gedungId) {
        Gedung gedung = validateKamarInput(noKamar, lantai, lorong, gedungId, null);
        Kamar kamar = new Kamar(noKamar.trim(), lantai, lorong.trim(), gedung);
        return kamarRepository.save(kamar);
    }

    @Transactional
    public Kamar updateKamar(Integer id, String noKamar, Integer lantai, String lorong, Integer gedungId) {
        Kamar existing = kamarRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Kamar ID " + id + " tidak ditemukan!"));
        Gedung targetGedung = validateKamarInput(noKamar, lantai, lorong, gedungId, id);

        String oldLorong = existing.getLorong();
        Integer oldGedungId = existing.getGedung() != null ? existing.getGedung().getId() : null;
        boolean locationChanged = oldGedungId != null
                && (!oldGedungId.equals(targetGedung.getId())
                || (oldLorong != null && !oldLorong.trim().equalsIgnoreCase(lorong.trim())));

        if (locationChanged && oldLorong != null) {
            Optional<FasilAlokasi> oldAlloc = fasilAlokasiRepository.findByGedungIdAndLorongIgnoreCase(oldGedungId, oldLorong.trim());
            if (oldAlloc.isPresent()) {
                long remainingRoomsInOldLorong = kamarRepository.findByGedungId(oldGedungId).stream()
                        .filter(k -> !k.getId().equals(id) && k.getLorong() != null && k.getLorong().trim().equalsIgnoreCase(oldLorong.trim()))
                        .count();
                if (remainingRoomsInOldLorong == 0) {
                    throw new IllegalStateException(
                            "Kamar ini adalah satu-satunya kamar pada " + existing.getGedung().getNama()
                                    + " - " + oldLorong + " yang masih memiliki alokasi Fasilitator aktif. Lepas alokasi tersebut terlebih dahulu!"
                    );
                }
            }
        }

        existing.setNoKamar(noKamar.trim());
        existing.setLantai(lantai);
        existing.setLorong(lorong.trim());
        existing.setGedung(targetGedung);
        return kamarRepository.save(existing);
    }

    @Transactional
    public void deleteKamar(Integer id) {
        Kamar existing = kamarRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Kamar ID " + id + " tidak ditemukan!"));
        List<User> occupants = userRepository.findByKamarId(id);
        if (occupants != null && !occupants.isEmpty()) {
            throw new IllegalStateException(
                    "Kamar '" + existing.getNoKamar() + "' tidak dapat dihapus karena masih digunakan oleh " + occupants.size() + " pengguna!"
            );
        }
        if (existing.getGedung() != null && existing.getLorong() != null) {
            Integer gId = existing.getGedung().getId();
            String lName = existing.getLorong().trim();
            Optional<FasilAlokasi> alloc = fasilAlokasiRepository.findByGedungIdAndLorongIgnoreCase(gId, lName);
            if (alloc.isPresent()) {
                long otherRooms = kamarRepository.findByGedungId(gId).stream()
                        .filter(k -> !k.getId().equals(id) && k.getLorong() != null && k.getLorong().trim().equalsIgnoreCase(lName))
                        .count();
                if (otherRooms == 0) {
                    throw new IllegalStateException(
                            "Kamar '" + existing.getNoKamar() + "' tidak dapat dihapus karena merupakan kamar terakhir pada lorong yang masih dialokasikan ke Fasilitator!"
                    );
                }
            }
        }
        kamarRepository.delete(existing);
    }

    private Gedung validateKamarInput(String noKamar, Integer lantai, String lorong, Integer gedungId, Integer excludeId) {
        if (gedungId == null) {
            throw new IllegalArgumentException("Gedung kamar wajib dipilih!");
        }
        Gedung gedung = gedungRepository.findById(gedungId)
                .orElseThrow(() -> new IllegalArgumentException("Gedung ID " + gedungId + " tidak ditemukan!"));
        if (noKamar == null || noKamar.trim().isEmpty()) {
            throw new IllegalArgumentException("Nomor kamar wajib diisi!");
        }
        if (noKamar.trim().length() > 20) {
            throw new IllegalArgumentException("Nomor kamar maksimal 20 karakter!");
        }
        if (lantai == null || lantai < 1) {
            throw new IllegalArgumentException("Lantai kamar minimal bernilai 1!");
        }
        if (lorong == null || lorong.trim().isEmpty()) {
            throw new IllegalArgumentException("Nama lorong kamar wajib diisi!");
        }
        if (lorong.trim().length() > 50) {
            throw new IllegalArgumentException("Nama lorong maksimal 50 karakter!");
        }
        Optional<Kamar> dup = kamarRepository.findByNoKamarAndGedungId(noKamar.trim(), gedungId);
        if (dup.isPresent() && (excludeId == null || !excludeId.equals(dup.get().getId()))) {
            throw new IllegalArgumentException("Nomor kamar '" + noKamar.trim() + "' sudah terdaftar pada " + gedung.getNama() + "!");
        }
        return gedung;
    }

    // --- Dynamic Multi-Lorong / Multi-Gedung Fasil Allocation (fasil_alokasi) & Reconciliation ---

    public List<FasilAlokasi> getAllFasilAlokasi() {
        return fasilAlokasiRepository.findAllByOrderByGedungIdAscLorongAsc();
    }

    public List<FasilAlokasi> getFasilAlokasiByFasilId(Integer fasilId) {
        return fasilAlokasiRepository.findByFasilIdOrderByGedungIdAscLorongAsc(fasilId);
    }

    public Map<String, Object> getEffectiveWilayahBinaanForFasil(Integer fasilId) {
        Map<String, Object> resp = new LinkedHashMap<>();
        List<FasilAlokasi> formal = fasilAlokasiRepository.findByFasilIdOrderByGedungIdAscLorongAsc(fasilId);
        List<Map<String, Object>> items = new ArrayList<>();

        if (formal != null && !formal.isEmpty()) {
            for (FasilAlokasi fa : formal) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("alokasiId", fa.getId());
                m.put("gedungId", fa.getGedung() != null ? fa.getGedung().getId() : null);
                m.put("gedungNama", fa.getGedung() != null ? fa.getGedung().getNama() : "-");
                m.put("lorong", fa.getLorong());
                items.add(m);
            }
            resp.put("source", "fasil_alokasi");
            resp.put("items", items);
            resp.put("label", items.stream()
                    .map(i -> i.get("gedungNama") + " (" + i.get("lorong") + ")")
                    .collect(Collectors.joining(" • ")));
            return resp;
        }

        // Mode transisi aman: baca dari binaan eksisting tanpa mengubah data lama
        List<User> binaan = userRepository.findByFasilId(fasilId);
        Set<String> seen = new LinkedHashSet<>();
        if (binaan != null) {
            for (User p : binaan) {
                if (p.getKamar() != null && p.getKamar().getGedung() != null && p.getKamar().getLorong() != null) {
                    String gNama = p.getKamar().getGedung().getNama();
                    Integer gId = p.getKamar().getGedung().getId();
                    String lor = p.getKamar().getLorong().trim();
                    String key = gId + "|" + lor.toLowerCase();
                    if (seen.add(key)) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("alokasiId", null);
                        m.put("gedungId", gId);
                        m.put("gedungNama", gNama);
                        m.put("lorong", lor);
                        items.add(m);
                    }
                }
            }
        }

        resp.put("source", "transisi_legacy");
        resp.put("items", items);
        if (!items.isEmpty()) {
            resp.put("label", items.stream()
                    .map(i -> i.get("gedungNama") + " (" + i.get("lorong") + ")")
                    .collect(Collectors.joining(" • ")));
        } else {
            User f = userRepository.findById(fasilId).orElse(null);
            resp.put("label", (f != null && f.getLorongBinaan() != null && !f.getLorongBinaan().isBlank())
                    ? f.getLorongBinaan()
                    : "Belum dialokasikan");
        }
        return resp;
    }

    public List<Map<String, Object>> getFasilAlokasiReconciliation() {
        List<Kamar> allKamar = kamarRepository.findAll();
        List<User> allPenghuni = userRepository.findByRole(User.Role.Penghuni);
        List<FasilAlokasi> allAlokasi = fasilAlokasiRepository.findAllByOrderByGedungIdAscLorongAsc();

        // Kumpulkan semua pasangan (gedung_id, lorong) valid dari master kamar
        Map<String, Map<String, Object>> locationMap = new LinkedHashMap<>();
        for (Kamar k : allKamar) {
            if (k.getGedung() == null || k.getLorong() == null || k.getLorong().trim().isEmpty()) continue;
            String canonicalLorong = k.getLorong().trim();
            String key = k.getGedung().getId() + "|" + canonicalLorong.toLowerCase();
            locationMap.computeIfAbsent(key, kk -> {
                Map<String, Object> info = new LinkedHashMap<>();
                info.put("gedungId", k.getGedung().getId());
                info.put("gedungNama", k.getGedung().getNama());
                info.put("lorong", canonicalLorong);
                return info;
            });
        }

        // Indeks alokasi formal berdasarkan (gedung_id, lorong)
        Map<String, FasilAlokasi> alokasiByKey = new HashMap<>();
        for (FasilAlokasi fa : allAlokasi) {
            if (fa.getGedung() != null && fa.getLorong() != null) {
                String key = fa.getGedung().getId() + "|" + fa.getLorong().trim().toLowerCase();
                alokasiByKey.put(key, fa);
            }
        }

        // Kelompokkan penghuni lama per (gedung_id, lorong)
        Map<String, List<User>> penghuniByKey = new HashMap<>();
        for (User p : allPenghuni) {
            if (p.getKamar() == null || p.getKamar().getGedung() == null || p.getKamar().getLorong() == null) continue;
            String key = p.getKamar().getGedung().getId() + "|" + p.getKamar().getLorong().trim().toLowerCase();
            penghuniByKey.computeIfAbsent(key, kk -> new ArrayList<>()).add(p);
        }

        List<Map<String, Object>> report = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> entry : locationMap.entrySet()) {
            String key = entry.getKey();
            Map<String, Object> loc = entry.getValue();
            FasilAlokasi formal = alokasiByKey.get(key);
            List<User> residents = penghuniByKey.getOrDefault(key, Collections.emptyList());

            Map<Integer, List<User>> byLegacyFasil = new LinkedHashMap<>();
            List<String> unassignedResidents = new ArrayList<>();
            for (User r : residents) {
                if (r.getFasil() != null && r.getFasil().getId() != null) {
                    byLegacyFasil.computeIfAbsent(r.getFasil().getId(), kk -> new ArrayList<>()).add(r);
                } else {
                    unassignedResidents.add(r.getId() + ":" + r.getNama());
                }
            }

            List<Map<String, Object>> legacyGroups = new ArrayList<>();
            for (Map.Entry<Integer, List<User>> fe : byLegacyFasil.entrySet()) {
                User f = fe.getValue().get(0).getFasil();
                Map<String, Object> grp = new LinkedHashMap<>();
                grp.put("fasilId", f.getId());
                grp.put("fasilNim", f.getNim());
                grp.put("fasilNama", f.getNama());
                grp.put("jumlahPenghuni", fe.getValue().size());
                grp.put("penghuniList", fe.getValue().stream()
                        .map(u -> u.getId() + ":" + u.getNama() + (u.getNim() != null ? " (" + u.getNim() + ")" : ""))
                        .collect(Collectors.toList()));
                legacyGroups.add(grp);
            }

            String status;
            String catatan;
            if (byLegacyFasil.size() > 1) {
                status = "KONFLIK";
                catatan = "Ditemukan " + byLegacyFasil.size() + " Fasilitator berbeda pada data lama di "
                        + loc.get("gedungNama") + " - " + loc.get("lorong")
                        + ". Diperlukan konfirmasi eksplisit Admin sebelum menyinkronkan.";
            } else if (formal == null) {
                status = "BELUM_DIKONFIRMASI";
                catatan = legacyGroups.isEmpty()
                        ? "Belum ada alokasi Fasilitator pada tabel fasil_alokasi."
                        : "Penugasan lama terdeteksi pada user.fasil_id tetapi belum dikonfirmasi ke tabel fasil_alokasi.";
            } else {
                Integer formalFasilId = formal.getFasil() != null ? formal.getFasil().getId() : null;
                boolean allMatch = residents.stream().allMatch(r ->
                        r.getFasil() != null && formalFasilId != null && formalFasilId.equals(r.getFasil().getId()));
                if (!allMatch) {
                    status = "TIDAK_SINKRON";
                    catatan = "Alokasi formal ada di fasil_alokasi, namun terdapat penghuni dengan user.fasil_id yang belum selaras.";
                } else {
                    status = "TERKONFIRMASI";
                    catatan = "Alokasi formal dan data penghuni sudah sinkron.";
                }
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("gedungId", loc.get("gedungId"));
            item.put("gedungNama", loc.get("gedungNama"));
            item.put("lorong", loc.get("lorong"));
            item.put("totalPenghuni", residents.size());
            item.put("alokasiId", formal != null ? formal.getId() : null);
            item.put("allocatedFasilId", formal != null && formal.getFasil() != null ? formal.getFasil().getId() : null);
            item.put("allocatedFasilNama", formal != null && formal.getFasil() != null ? formal.getFasil().getNama() : null);
            item.put("status", status);
            item.put("catatan", catatan);
            item.put("legacyAssignments", legacyGroups);
            item.put("unassignedPenghuni", unassignedResidents);
            report.add(item);
        }

        return report;
    }

    @Transactional
    public FasilAlokasi assignFasilToLorong(Integer fasilId, Integer gedungId, String lorong, boolean confirmReconcile) {
        if (fasilId == null) {
            throw new IllegalArgumentException("Fasilitator wajib dipilih!");
        }
        if (gedungId == null) {
            throw new IllegalArgumentException("Gedung wajib dipilih!");
        }
        if (lorong == null || lorong.trim().isEmpty()) {
            throw new IllegalArgumentException("Lorong wajib dipilih!");
        }

        User fasil = getUserById(fasilId);
        if (fasil.getRole() != User.Role.Fasil) {
            throw new IllegalArgumentException("Pengguna '" + fasil.getNama() + "' bukan merupakan akun dengan role Fasil!");
        }
        if (!Boolean.TRUE.equals(fasil.getIsActive())) {
            throw new IllegalArgumentException("Akun Fasilitator '" + fasil.getNama() + "' sedang nonaktif!");
        }

        Gedung gedung = gedungRepository.findById(gedungId)
                .orElseThrow(() -> new IllegalArgumentException("Gedung ID " + gedungId + " tidak ditemukan!"));

        String requestedLorong = lorong.trim();
        String canonicalLorong = kamarRepository.findByGedungId(gedungId).stream()
                .map(Kamar::getLorong)
                .filter(l -> l != null && l.trim().equalsIgnoreCase(requestedLorong))
                .map(String::trim)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Lorong '" + requestedLorong + "' tidak terdaftar pada master kamar " + gedung.getNama() + "!"
                ));

        Optional<FasilAlokasi> existingAlloc = fasilAlokasiRepository.findByGedungIdAndLorongIgnoreCase(gedungId, canonicalLorong);
        if (existingAlloc.isPresent()) {
            throw new IllegalArgumentException(
                    "Lorong '" + canonicalLorong + "' pada " + gedung.getNama()
                            + " sudah dialokasikan ke Fasilitator " + existingAlloc.get().getFasil().getNama()
                            + ". Gunakan fitur Ubah Alokasi untuk mengganti Fasilitator."
            );
        }

        List<User> residentsInLocation = findPenghuniInGedungAndLorong(gedungId, canonicalLorong);
        List<User> conflictingResidents = residentsInLocation.stream()
                .filter(p -> p.getFasil() != null && !fasilId.equals(p.getFasil().getId()))
                .collect(Collectors.toList());

        if (!conflictingResidents.isEmpty() && !confirmReconcile) {
            String detail = conflictingResidents.stream()
                    .map(p -> p.getNama() + " (Fasil lama: " + p.getFasil().getNama() + ")")
                    .collect(Collectors.joining(", "));
            throw new IllegalStateException(
                    "KONFLIK ALOKASI LAMA: Terdapat " + conflictingResidents.size()
                            + " penghuni pada " + gedung.getNama() + " - " + canonicalLorong
                            + " yang masih terdaftar pada Fasilitator lain: " + detail
                            + ". Aktifkan konfirmasi rekonsiliasi untuk menyetujui penyelarasan penugasan."
            );
        }

        FasilAlokasi saved = fasilAlokasiRepository.save(new FasilAlokasi(fasil, gedung, canonicalLorong));

        // Sinkronisasi penghuni HANYA pada pasangan (gedungId, canonicalLorong) yang persis sama
        for (User p : residentsInLocation) {
            p.setFasil(fasil);
            userRepository.save(p);
        }

        syncFasilLorongBinaanSummary(fasil);
        return saved;
    }

    @Transactional
    public FasilAlokasi updateFasilAlokasi(Integer alokasiId, Integer newFasilId, boolean confirmReconcile) {
        if (newFasilId == null) {
            throw new IllegalArgumentException("Fasilitator pengganti wajib dipilih!");
        }
        FasilAlokasi alokasi = fasilAlokasiRepository.findById(alokasiId)
                .orElseThrow(() -> new IllegalArgumentException("Data alokasi ID " + alokasiId + " tidak ditemukan!"));
        User newFasil = getUserById(newFasilId);
        if (newFasil.getRole() != User.Role.Fasil) {
            throw new IllegalArgumentException("Pengguna '" + newFasil.getNama() + "' bukan role Fasil!");
        }
        if (!Boolean.TRUE.equals(newFasil.getIsActive())) {
            throw new IllegalArgumentException("Akun Fasilitator '" + newFasil.getNama() + "' sedang nonaktif!");
        }

        User oldFasil = alokasi.getFasil();
        Integer gedungId = alokasi.getGedung().getId();
        String lorong = alokasi.getLorong();

        List<User> residentsInLocation = findPenghuniInGedungAndLorong(gedungId, lorong);
        List<User> otherFasilResidents = residentsInLocation.stream()
                .filter(p -> p.getFasil() != null
                        && !newFasilId.equals(p.getFasil().getId())
                        && (oldFasil == null || !oldFasil.getId().equals(p.getFasil().getId())))
                .collect(Collectors.toList());

        if (!otherFasilResidents.isEmpty() && !confirmReconcile) {
            throw new IllegalStateException(
                    "KONFLIK ALOKASI LAMA: Terdapat penghuni pada lokasi ini yang terdaftar pada Fasilitator berbeda. "
                            + "Konfirmasi rekonsiliasi diperlukan sebelum mengubah alokasi."
            );
        }

        alokasi.setFasil(newFasil);
        FasilAlokasi saved = fasilAlokasiRepository.save(alokasi);

        for (User p : residentsInLocation) {
            p.setFasil(newFasil);
            userRepository.save(p);
        }

        if (oldFasil != null && !oldFasil.getId().equals(newFasil.getId())) {
            syncFasilLorongBinaanSummary(oldFasil);
        }
        syncFasilLorongBinaanSummary(newFasil);
        return saved;
    }

    @Transactional
    public void deleteFasilAlokasi(Integer alokasiId) {
        FasilAlokasi alokasi = fasilAlokasiRepository.findById(alokasiId)
                .orElseThrow(() -> new IllegalArgumentException("Data alokasi ID " + alokasiId + " tidak ditemukan!"));
        User oldFasil = alokasi.getFasil();
        Integer gedungId = alokasi.getGedung().getId();
        String lorong = alokasi.getLorong();

        fasilAlokasiRepository.delete(alokasi);

        if (oldFasil != null) {
            List<User> residentsInLocation = findPenghuniInGedungAndLorong(gedungId, lorong);
            for (User p : residentsInLocation) {
                if (p.getFasil() != null && oldFasil.getId().equals(p.getFasil().getId())) {
                    p.setFasil(null);
                    userRepository.save(p);
                }
            }
            syncFasilLorongBinaanSummary(oldFasil);
        }
    }

    private List<User> findPenghuniInGedungAndLorong(Integer gedungId, String lorong) {
        List<User> penghuniList = userRepository.findByRole(User.Role.Penghuni);
        List<User> matched = new ArrayList<>();
        for (User p : penghuniList) {
            if (p.getKamar() != null
                    && p.getKamar().getGedung() != null
                    && gedungId.equals(p.getKamar().getGedung().getId())
                    && p.getKamar().getLorong() != null
                    && lorong.trim().equalsIgnoreCase(p.getKamar().getLorong().trim())) {
                matched.add(p);
            }
        }
        return matched;
    }

    private void syncFasilLorongBinaanSummary(User fasil) {
        List<FasilAlokasi> list = fasilAlokasiRepository.findByFasilIdOrderByGedungIdAscLorongAsc(fasil.getId());
        if (list == null || list.isEmpty()) {
            fasil.setLorongBinaan(null);
        } else {
            String summary = list.stream()
                    .map(fa -> (fa.getGedung() != null ? fa.getGedung().getNama() : "") + " - " + fa.getLorong())
                    .collect(Collectors.joining("; "));
            if (summary.length() > 100) {
                summary = summary.substring(0, 97) + "...";
            }
            fasil.setLorongBinaan(summary);
        }
        userRepository.save(fasil);
    }

    // System-Wide Analytics
    public Map<String, Object> getSystemAnalytics() {
        Map<String, Object> stats = new HashMap<>();

        long totalPenghuni = userRepository.findByRole(User.Role.Penghuni).size();
        long totalFasil = userRepository.findByRole(User.Role.Fasil).size();
        long totalGedung = gedungRepository.count();
        long totalKamar = kamarRepository.count();

        LocalDate today = LocalDate.now();
        long hadirToday = presensiRepository.countByTanggalAndStatus(today, Presensi.StatusPresensi.Hadir);
        long terlambatToday = presensiRepository.countByTanggalAndStatus(today, Presensi.StatusPresensi.Terlambat);
        long izinToday = presensiRepository.countByTanggalAndStatus(today, Presensi.StatusPresensi.Izin);
        long alphaToday = presensiRepository.countByTanggalAndStatus(today, Presensi.StatusPresensi.Alpha);

        stats.put("totalPenghuni", totalPenghuni);
        stats.put("totalFasil", totalFasil);
        stats.put("totalGedung", totalGedung);
        stats.put("totalKamar", totalKamar);
        stats.put("hadirToday", hadirToday);
        stats.put("terlambatToday", terlambatToday);
        stats.put("izinToday", izinToday);
        stats.put("alphaToday", alphaToday);

        double rate = totalPenghuni > 0 ? ((double) (hadirToday + terlambatToday) / (totalPenghuni * 2)) * 100 : 0.0;
        stats.put("attendancePercentageToday", Math.round(rate * 10.0) / 10.0);

        // Attendance by Gedung
        List<Gedung> gedungs = gedungRepository.findAll();
        List<Map<String, Object>> gedungStats = new ArrayList<>();
        for (Gedung g : gedungs) {
            Map<String, Object> gMap = new HashMap<>();
            gMap.put("id", g.getId());
            gMap.put("nama", g.getNama());
            long countPenghuniInGedung = userRepository.findByRole(User.Role.Penghuni).stream()
                    .filter(u -> u.getKamar() != null && u.getKamar().getGedung() != null && u.getKamar().getGedung().getId().equals(g.getId()))
                    .count();
            gMap.put("totalPenghuni", countPenghuniInGedung);
            gedungStats.add(gMap);
        }
        stats.put("gedungStats", gedungStats);

        return stats;
    }

    // Export Penghuni to Excel (.xlsx)
    public byte[] exportPenghuniToExcel() {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Data Penghuni Asrama");

            // Header Style
            CellStyle headerStyle = workbook.createCellStyle();
            Font font = workbook.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(font);
            headerStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            headerStyle.setAlignment(HorizontalAlignment.CENTER);

            Row headerRow = sheet.createRow(0);
            String[] headers = {"No", "NIM", "Nama Lengkap", "Asal Daerah", "L/P", "Email", "Gedung", "Lantai", "Lorong", "No. Kamar", "Fasil Pembina", "Device ID", "Status Akun"};
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
            }

            List<User> penghuniList = userRepository.findByRole(User.Role.Penghuni);
            int rowIdx = 1;
            for (User u : penghuniList) {
                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(rowIdx - 1);
                row.createCell(1).setCellValue(u.getNim() != null ? u.getNim() : "-");
                row.createCell(2).setCellValue(u.getNama());
                row.createCell(3).setCellValue(u.getAsal() != null ? u.getAsal() : "-");
                row.createCell(4).setCellValue(u.getJenisKelamin() != null ? u.getJenisKelamin().name() : "-");
                row.createCell(5).setCellValue(u.getEmail());

                if (u.getKamar() != null) {
                    row.createCell(6).setCellValue(u.getKamar().getGedung() != null ? u.getKamar().getGedung().getNama() : "-");
                    row.createCell(7).setCellValue(u.getKamar().getLantai());
                    row.createCell(8).setCellValue(u.getKamar().getLorong() != null ? u.getKamar().getLorong() : "-");
                    row.createCell(9).setCellValue(u.getKamar().getNoKamar());
                } else {
                    row.createCell(6).setCellValue("-");
                    row.createCell(7).setCellValue("-");
                    row.createCell(8).setCellValue("-");
                    row.createCell(9).setCellValue("-");
                }

                row.createCell(10).setCellValue(u.getFasil() != null ? u.getFasil().getNama() : "Belum Dialokasikan");
                row.createCell(11).setCellValue(u.getDeviceId() != null ? u.getDeviceId() : "Belum Terikat");
                row.createCell(12).setCellValue(Boolean.TRUE.equals(u.getIsActive()) ? "AKTIF" : "NONAKTIF");
            }

            for (int i = 0; i < headers.length; i++) {
                sheet.autoSizeColumn(i);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Gagal mengekspor data Excel: " + e.getMessage());
        }
    }

    // Export Presensi Rekapitulasi Global to Excel (.xlsx)
    public byte[] exportPresensiToExcel(LocalDate startDate, LocalDate endDate) {
        LocalDate start = startDate != null ? startDate : LocalDate.now().minusDays(30);
        LocalDate end = endDate != null ? endDate : LocalDate.now();
        List<Presensi> presensiList = presensiRepository.findByTanggalBetweenOrderByWaktuAbsenDesc(start, end);
        return buildPresensiExcelBytes(presensiList);
    }

    // Export Presensi Rekapitulasi khusus Binaan Fasilitator (.xlsx)
    public byte[] exportPresensiToExcelForFasil(Integer fasilId, LocalDate startDate, LocalDate endDate) {
        LocalDate start = startDate != null ? startDate : LocalDate.now().minusDays(30);
        LocalDate end = endDate != null ? endDate : LocalDate.now();
        List<Presensi> presensiList = presensiRepository.findByUserFasilIdAndTanggalBetweenOrderByWaktuAbsenDesc(fasilId, start, end);
        return buildPresensiExcelBytes(presensiList);
    }

    private byte[] buildPresensiExcelBytes(List<Presensi> presensiList) {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Rekapitulasi Presensi");

            CellStyle headerStyle = workbook.createCellStyle();
            Font font = workbook.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(font);
            headerStyle.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            Row headerRow = sheet.createRow(0);
            String[] headers = {"No", "Tanggal", "Waktu Absen", "NIM", "Nama Mahasiswa", "Gedung", "Kamar", "Sesi", "Status", "Jarak (m)", "Mock GPS", "Emulator", "Keterangan"};
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
            }

            int rowIdx = 1;
            DateTimeFormatter dtf = DateTimeFormatter.ofPattern("HH:mm:ss");

            for (Presensi p : presensiList) {
                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(rowIdx - 1);
                row.createCell(1).setCellValue(p.getTanggal().toString());
                row.createCell(2).setCellValue(p.getWaktuAbsen().format(dtf));
                row.createCell(3).setCellValue(p.getUser().getNim() != null ? p.getUser().getNim() : "-");
                row.createCell(4).setCellValue(p.getUser().getNama());

                String gedungName = "-";
                String kamarNo = "-";
                if (p.getUser().getKamar() != null) {
                    kamarNo = p.getUser().getKamar().getNoKamar();
                    if (p.getUser().getKamar().getGedung() != null) {
                        gedungName = p.getUser().getKamar().getGedung().getNama();
                    }
                }
                row.createCell(5).setCellValue(gedungName);
                row.createCell(6).setCellValue(kamarNo);
                row.createCell(7).setCellValue(p.getJenisPresensi() != null ? p.getJenisPresensi().name() : "-");
                row.createCell(8).setCellValue(p.getStatus().name());
                row.createCell(9).setCellValue(p.getDistanceMeters() != null ? Math.round(p.getDistanceMeters()) : 0);
                row.createCell(10).setCellValue(Boolean.TRUE.equals(p.getIsMockLocation()) ? "YA (TERDETEKSI)" : "TIDAK");
                row.createCell(11).setCellValue(Boolean.TRUE.equals(p.getIsEmulator()) ? "YA (EMULATOR)" : "TIDAK");
                row.createCell(12).setCellValue(p.getKeterangan() != null ? p.getKeterangan() : "-");
            }

            for (int i = 0; i < headers.length; i++) {
                sheet.autoSizeColumn(i);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Gagal mengekspor rekapitulasi presensi: " + e.getMessage());
        }
    }

    // Mass Import Penghuni from Excel (.xlsx)
    @Transactional
    public int importPenghuniFromExcel(InputStream inputStream) {
        int importedCount = 0;
        try (Workbook workbook = new XSSFWorkbook(inputStream)) {
            Sheet sheet = workbook.getSheetAt(0);
            Iterator<Row> rows = sheet.iterator();

            if (rows.hasNext()) {
                rows.next(); // Skip header row
            }

            while (rows.hasNext()) {
                Row row = rows.next();
                if (row.getCell(1) == null) continue;

                String nim = getCellValueAsString(row.getCell(1));
                String nama = getCellValueAsString(row.getCell(2));
                String asal = getCellValueAsString(row.getCell(3));
                String jkStr = getCellValueAsString(row.getCell(4));
                String email = getCellValueAsString(row.getCell(5));

                if (nim.isEmpty() || email.isEmpty()) continue;

                Optional<User> existing = userRepository.findByEmailOrNim(email, nim);
                User user = existing.orElse(new User());

                user.setNim(nim);
                user.setNama(nama);
                user.setAsal(asal);
                user.setEmail(email);
                user.setRole(User.Role.Penghuni);
                user.setIsActive(true);

                if (user.getPassword() == null) {
                    user.setPassword(passwordEncoder.encode("penghuni123"));
                }

                if ("L".equalsIgnoreCase(jkStr)) {
                    user.setJenisKelamin(User.JenisKelamin.L);
                } else if ("P".equalsIgnoreCase(jkStr)) {
                    user.setJenisKelamin(User.JenisKelamin.P);
                }

                userRepository.save(user);
                importedCount++;
            }
        } catch (Exception e) {
            throw new RuntimeException("Gagal membaca file Excel: " + e.getMessage());
        }
        return importedCount;
    }

    private String getCellValueAsString(Cell cell) {
        if (cell == null) return "";
        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue().trim();
            case NUMERIC:
                return String.valueOf((long) cell.getNumericCellValue());
            default:
                return "";
        }
    }
}
