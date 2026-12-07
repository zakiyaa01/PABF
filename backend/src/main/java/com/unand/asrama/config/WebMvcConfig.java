package com.unand.asrama.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Konfigurasi Web MVC.
 *
 * Catatan Keamanan:
 * Direktori upload TIDAK boleh didaftarkan sebagai static resource handler (/uploads/**)
 * agar seluruh akses berkas bukti presensi dan izin wajib melewati pemeriksaan autentikasi
 * dan otorisasi berbasis role/kepemilikan di FileController.
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {
}
