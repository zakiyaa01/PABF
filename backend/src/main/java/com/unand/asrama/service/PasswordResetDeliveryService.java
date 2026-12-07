package com.unand.asrama.service;

import com.unand.asrama.entity.User;
import java.time.LocalDateTime;

/**
 * Kontrak pengiriman token reset password.
 * Lingkungan pengembangan lokal menggunakan LocalLogPasswordResetDeliveryService,
 * sedangkan lingkungan produksi menggunakan SmtpPasswordResetDeliveryService (email).
 */
public interface PasswordResetDeliveryService {
    default void assertDeliveryReady() {
        // Implementasi SMTP memverifikasi konfigurasi sebelum pencarian akun agar anti-enumeration tetap terjaga
    }
    void deliverResetToken(User user, String rawToken, LocalDateTime expiresAtWib);
}
