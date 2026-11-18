package com.unand.asrama.service;

import com.unand.asrama.dto.IzinRequest;
import com.unand.asrama.entity.Izin;
import com.unand.asrama.entity.User;
import com.unand.asrama.repository.IzinRepository;
import com.unand.asrama.repository.PresensiRepository;
import com.unand.asrama.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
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
    private NotificationService notificationService;

    private User penghuni;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        penghuni = new User();
        penghuni.setId(101);
        penghuni.setEmail("farhan@unand.ac.id");
        penghuni.setNim("2211521001");
        penghuni.setNama("Muhammad Farhan");
        penghuni.setRole(User.Role.Penghuni);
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
        req.setTglSelesai(today); // Selesai lebih awal dari mulai
        req.setAlasan("Pulang kampung");

        RuntimeException ex = assertThrows(RuntimeException.class, () -> izinService.submitIzin(req, null));
        assertTrue(ex.getMessage().contains("tidak boleh sebelum tanggal mulai"));
    }

    @Test
    @DisplayName("Tanggal mulai hari ini atau masa depan: Diterima")
    void testTglMulaiHariIni_Accepted() {
        when(userRepository.findById(101)).thenReturn(Optional.of(penghuni));
        when(izinRepository.save(any(Izin.class))).thenAnswer(invocation -> invocation.getArgument(0));

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jakarta"));
        LocalDate nextWeek = today.plusDays(7);

        IzinRequest req = new IzinRequest();
        req.setUserId(101);
        req.setTglMulai(today);
        req.setTglSelesai(nextWeek);
        req.setAlasan("Dispensasi lomba");

        assertDoesNotThrow(() -> {
            Izin saved = izinService.submitIzin(req, null);
            assertNotNull(saved);
            assertEquals(today, saved.getTglMulai());
            assertEquals(nextWeek, saved.getTglSelesai());
        });
    }
}
