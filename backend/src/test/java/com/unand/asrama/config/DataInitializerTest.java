package com.unand.asrama.config;

import com.unand.asrama.entity.Gedung;
import com.unand.asrama.entity.Kamar;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.GedungRepository;
import com.unand.asrama.repository.KamarRepository;
import com.unand.asrama.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DataInitializerTest {

    @InjectMocks
    private DataInitializer dataInitializer;

    @Mock
    private GedungRepository gedungRepository;

    @Mock
    private KamarRepository kamarRepository;

    @Mock
    private UserRepository userRepository;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        ReflectionTestUtils.setField(dataInitializer, "passwordEncoder", passwordEncoder);
    }

    @Test
    @DisplayName("Profile Guard: DataInitializer hanya aktif pada profil 'dev' murni dan nonaktif pada default, staging, prod, production")
    void testProfileGuardOnlyLoadsOnStrictDev() {
        ApplicationContextRunner baseRunner = new ApplicationContextRunner()
                .withUserConfiguration(DataInitializer.class)
                .withBean(GedungRepository.class, () -> mock(GedungRepository.class))
                .withBean(KamarRepository.class, () -> mock(KamarRepository.class))
                .withBean(UserRepository.class, () -> mock(UserRepository.class))
                .withBean(PasswordEncoder.class, () -> passwordEncoder);

        // default (tanpa active profile) -> TIDAK dimuat
        baseRunner.run(ctx -> assertTrue(ctx.getBeansOfType(DataInitializer.class).isEmpty()));

        // staging -> TIDAK dimuat
        baseRunner.withPropertyValues("spring.profiles.active=staging")
                .run(ctx -> assertTrue(ctx.getBeansOfType(DataInitializer.class).isEmpty()));

        // prod -> TIDAK dimuat
        baseRunner.withPropertyValues("spring.profiles.active=prod")
                .run(ctx -> assertTrue(ctx.getBeansOfType(DataInitializer.class).isEmpty()));

        // production -> TIDAK dimuat
        baseRunner.withPropertyValues("spring.profiles.active=production")
                .run(ctx -> assertTrue(ctx.getBeansOfType(DataInitializer.class).isEmpty()));

        // dev,staging -> TIDAK dimuat
        baseRunner.withPropertyValues("spring.profiles.active=dev,staging")
                .run(ctx -> assertTrue(ctx.getBeansOfType(DataInitializer.class).isEmpty()));

        // dev,prod -> TIDAK dimuat
        baseRunner.withPropertyValues("spring.profiles.active=dev,prod")
                .run(ctx -> assertTrue(ctx.getBeansOfType(DataInitializer.class).isEmpty()));

        // dev,production -> TIDAK dimuat
        baseRunner.withPropertyValues("spring.profiles.active=dev,production")
                .run(ctx -> assertTrue(ctx.getBeansOfType(DataInitializer.class).isEmpty()));

        // dev dengan app.seed.demo-data=false -> TIDAK dimuat
        baseRunner.withPropertyValues("spring.profiles.active=dev", "app.seed.demo-data=false")
                .run(ctx -> assertTrue(ctx.getBeansOfType(DataInitializer.class).isEmpty()));

        // dev murni -> DIMUAT (1 bean)
        baseRunner.withPropertyValues("spring.profiles.active=dev")
                .run(ctx -> assertEquals(1, ctx.getBeansOfType(DataInitializer.class).size()));
    }

    @Test
    @DisplayName("Idempotensi & Integritas Akun: Tidak pernah menimpa password atau mengaktifkan kembali akun nonaktif")
    void testDoesNotOverwriteExistingPasswordsOrReactivateInactiveUsers() {
        Gedung gedungA = new Gedung("Gedung A", new BigDecimal("-0.914231"), new BigDecimal("100.466012"), 75.0, "aa:bb:cc");
        gedungA.setId(1);
        Gedung gedungB = new Gedung("Gedung B", new BigDecimal("-0.914800"), new BigDecimal("100.466500"), 60.0, "aa:bb:dd");
        gedungB.setId(2);
        Kamar kamarA = new Kamar("A.101", 1, "Lorong 1", gedungA);
        kamarA.setId(10);
        Kamar kamarB = new Kamar("B.201", 2, "Lorong Melati", gedungB);
        kamarB.setId(20);

        String customAdminHash = passwordEncoder.encode("CustomAdminSecret2026!");
        User existingAdmin = new User();
        existingAdmin.setId(1);
        existingAdmin.setNim("ADM001");
        existingAdmin.setEmail("admin@unand.ac.id");
        existingAdmin.setRole(User.Role.Admin);
        existingAdmin.setPassword(customAdminHash);
        existingAdmin.setIsActive(true);

        String customFasilHash = passwordEncoder.encode("CustomFasilSecret2026!");
        User existingFasil = new User();
        existingFasil.setId(2);
        existingFasil.setNim("FAS001");
        existingFasil.setEmail("fasil@unand.ac.id");
        existingFasil.setRole(User.Role.Fasil);
        existingFasil.setPassword(customFasilHash);
        existingFasil.setIsActive(false); // Sengaja dinonaktifkan Admin

        String customFarhanHash = passwordEncoder.encode("CustomFarhanSecret2026!");
        User existingFarhan = new User();
        existingFarhan.setId(3);
        existingFarhan.setNim("2211521001");
        existingFarhan.setEmail("farhan@unand.ac.id");
        existingFarhan.setRole(User.Role.Penghuni);
        existingFarhan.setPassword(customFarhanHash);
        existingFarhan.setIsActive(false); // Sengaja dinonaktifkan Admin

        String customSitiHash = passwordEncoder.encode("CustomSitiSecret2026!");
        User existingSiti = new User();
        existingSiti.setId(4);
        existingSiti.setNim("2211522002");
        existingSiti.setEmail("siti@unand.ac.id");
        existingSiti.setRole(User.Role.Penghuni);
        existingSiti.setPassword(customSitiHash);
        existingSiti.setIsActive(true);

        when(gedungRepository.findAll()).thenReturn(List.of(gedungA, gedungB));
        when(kamarRepository.findByNoKamarAndGedungId("A.101", 1)).thenReturn(Optional.of(kamarA));
        when(kamarRepository.findByNoKamarAndGedungId("B.201", 2)).thenReturn(Optional.of(kamarB));
        when(userRepository.findByEmailOrNim("admin@unand.ac.id", "ADM001")).thenReturn(Optional.of(existingAdmin));
        when(userRepository.findByEmailOrNim("fasil@unand.ac.id", "FAS001")).thenReturn(Optional.of(existingFasil));
        when(userRepository.findByEmailOrNim("farhan@unand.ac.id", "2211521001")).thenReturn(Optional.of(existingFarhan));
        when(userRepository.findByEmailOrNim("siti@unand.ac.id", "2211522002")).thenReturn(Optional.of(existingSiti));

        // Jalankan seeder 2 kali untuk memastikan idempotent
        dataInitializer.run();
        dataInitializer.run();

        // Tidak ada password yang tertimpa
        assertEquals(customAdminHash, existingAdmin.getPassword());
        assertEquals(customFasilHash, existingFasil.getPassword());
        assertEquals(customFarhanHash, existingFarhan.getPassword());
        assertEquals(customSitiHash, existingSiti.getPassword());

        // Akun nonaktif tetap nonaktif (tidak diaktifkan ulang)
        assertFalse(existingFasil.getIsActive());
        assertFalse(existingFarhan.getIsActive());

        // Tidak ada operasi tulis (save) ke DB untuk data yang sudah ada, dan tidak ada scan massal findAll() user
        verify(gedungRepository, never()).save(any(Gedung.class));
        verify(kamarRepository, never()).save(any(Kamar.class));
        verify(userRepository, never()).save(any(User.class));
        verify(userRepository, never()).findAll();
    }

    @Test
    @DisplayName("Seeding Awal (DB Kosong): Membuat 2 gedung, 2 kamar, dan 4 akun demo dengan password BCrypt")
    void testSeedsDemoDataWhenEmpty() {
        when(gedungRepository.findAll()).thenReturn(Collections.emptyList());
        when(gedungRepository.save(any(Gedung.class))).thenAnswer(inv -> {
            Gedung g = inv.getArgument(0);
            g.setId(g.getNama().contains("Putra") ? 1 : 2);
            return g;
        });
        when(kamarRepository.findByNoKamarAndGedungId(anyString(), anyInt())).thenReturn(Optional.empty());
        when(kamarRepository.save(any(Kamar.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findByEmailOrNim(anyString(), anyString())).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        dataInitializer.run();

        verify(gedungRepository, times(2)).save(any(Gedung.class));
        verify(kamarRepository, times(2)).save(any(Kamar.class));

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository, times(4)).save(userCaptor.capture());

        for (User saved : userCaptor.getAllValues()) {
            assertNotNull(saved.getPassword());
            assertTrue(saved.getPassword().startsWith("$2"), "Password akun seed wajib tersimpan dalam format hash BCrypt");
            assertEquals(Boolean.TRUE, saved.getIsActive());
        }
    }
}
