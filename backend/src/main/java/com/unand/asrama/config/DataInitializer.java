package com.unand.asrama.config;

import com.unand.asrama.entity.Gedung;
import com.unand.asrama.entity.Kamar;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.GedungRepository;
import com.unand.asrama.repository.KamarRepository;
import com.unand.asrama.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Seeder data awal khusus lingkungan pengembangan lokal (profil Spring 'dev').
 *
 * Ketentuan keamanan:
 * - Hanya aktif pada profil 'dev' murni (tidak aktif pada default, 'staging', 'prod', maupun 'production').
 * - Dapat dinonaktifkan eksplisit melalui properti app.seed.demo-data=false.
 * - Bersifat create-only & idempotent: tidak pernah menimpa password, mengubah status aktif/nonaktif,
 *   atau memodifikasi akun/data eksisting.
 * - Tidak pernah mencetak kredensial (username/email/password/token) ke log aplikasi.
 */
@Component
@Profile("dev & !staging & !prod & !production")
@ConditionalOnProperty(name = "app.seed.demo-data", havingValue = "true", matchIfMissing = true)
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    @Autowired
    private GedungRepository gedungRepository;

    @Autowired
    private KamarRepository kamarRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) {
        log.info("[DEV-SEED] Memeriksa kelengkapan data awal pengembangan (mode create-only & idempotent)...");

        // 1. Seed Gedung (hanya buat jika belum ada; jangan menimpa data gedung eksisting)
        List<Gedung> existingGedungs = gedungRepository.findAll();
        Gedung gedungA = existingGedungs.stream().findFirst().orElseGet(() -> gedungRepository.save(
                new Gedung(
                        "Gedung Asrama Putra A",
                        new BigDecimal("-0.914231"),
                        new BigDecimal("100.466012"),
                        50.0,
                        "70:3a:0e:aa:bb:cc"
                )
        ));

        Gedung gedungB = existingGedungs.stream().skip(1).findFirst().orElseGet(() -> gedungRepository.save(
                new Gedung(
                        "Gedung Asrama Putri B",
                        new BigDecimal("-0.914800"),
                        new BigDecimal("100.466500"),
                        50.0,
                        "70:3a:0e:aa:bb:dd"
                )
        ));

        // 2. Seed Kamar (hanya buat jika belum ada; jangan menimpa data kamar eksisting)
        Kamar kamarA101 = findOrCreateKamar("A.101", 1, "Lorong 1", gedungA);
        Kamar kamarB201 = findOrCreateKamar("B.201", 2, "Lorong Melati", gedungB);

        int createdAccounts = 0;

        // 3. Seed Admin demo (hanya jika belum ada — tidak pernah menimpa password/status eksisting)
        if (userRepository.findByEmailOrNim("admin@unand.ac.id", "ADM001").isEmpty()) {
            User admin = new User();
            admin.setNim("ADM001");
            admin.setEmail("admin@unand.ac.id");
            admin.setNama("Administrator Asrama UNAND");
            admin.setRole(User.Role.Admin);
            admin.setPassword(passwordEncoder.encode("admin123"));
            admin.setIsActive(true);
            userRepository.save(admin);
            createdAccounts++;
        }

        // 4. Seed Fasil demo (hanya jika belum ada — tidak pernah menimpa password/status eksisting)
        Optional<User> existingFasil = userRepository.findByEmailOrNim("fasil@unand.ac.id", "FAS001");
        User fasil;
        if (existingFasil.isPresent()) {
            fasil = existingFasil.get();
        } else {
            User newFasil = new User();
            newFasil.setNim("FAS001");
            newFasil.setEmail("fasil@unand.ac.id");
            newFasil.setNama("Fasilitator Utama");
            newFasil.setRole(User.Role.Fasil);
            newFasil.setLorongBinaan("Lorong 1");
            newFasil.setPassword(passwordEncoder.encode("fasil123"));
            newFasil.setIsActive(true);
            fasil = userRepository.save(newFasil);
            createdAccounts++;
        }

        // 5. Seed Penghuni demo 1 (hanya jika belum ada)
        if (userRepository.findByEmailOrNim("farhan@unand.ac.id", "2211521001").isEmpty()) {
            User farhan = new User();
            farhan.setNim("2211521001");
            farhan.setEmail("farhan@unand.ac.id");
            farhan.setNama("Muhammad Farhan");
            farhan.setRole(User.Role.Penghuni);
            farhan.setKamar(kamarA101);
            farhan.setFasil(fasil);
            farhan.setDeviceId("ANDROID_ID_A1B2C3D4");
            farhan.setBiometricEnabled(true);
            farhan.setPassword(passwordEncoder.encode("penghuni123"));
            farhan.setIsActive(true);
            userRepository.save(farhan);
            createdAccounts++;
        }

        // 6. Seed Penghuni demo 2 (hanya jika belum ada)
        if (userRepository.findByEmailOrNim("siti@unand.ac.id", "2211522002").isEmpty()) {
            User siti = new User();
            siti.setNim("2211522002");
            siti.setEmail("siti@unand.ac.id");
            siti.setNama("Siti Aminah");
            siti.setRole(User.Role.Penghuni);
            siti.setKamar(kamarB201);
            siti.setFasil(fasil);
            siti.setDeviceId("ANDROID_ID_E5F6G7H8");
            siti.setBiometricEnabled(true);
            siti.setPassword(passwordEncoder.encode("penghuni123"));
            siti.setIsActive(true);
            userRepository.save(siti);
            createdAccounts++;
        }

        log.info("[DEV-SEED] Pemeriksaan data awal selesai (akun demo baru dibuat: {}).", createdAccounts);
    }

    private Kamar findOrCreateKamar(String noKamar, int lantai, String lorong, Gedung gedung) {
        if (gedung != null && gedung.getId() != null) {
            Optional<Kamar> existing = kamarRepository.findByNoKamarAndGedungId(noKamar, gedung.getId());
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        return kamarRepository.save(new Kamar(noKamar, lantai, lorong, gedung));
    }
}
