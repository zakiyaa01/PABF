package com.unand.asrama.service;

import com.unand.asrama.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * Fallback khusus pengembangan lokal (localhost) jika SMTP belum dikonfigurasi.
 * WAJIB diaktifkan secara eksplisit melalui profil Spring 'dev' DAN
 * APP_RESET_PASSWORD_DELIVERY_MODE=local-log.
 * Tidak pernah aktif pada profil default, 'staging', 'prod', maupun 'production'.
 */
@Service
@Profile("dev & !staging & !prod & !production")
@ConditionalOnProperty(name = "app.reset-password.delivery-mode", havingValue = "local-log", matchIfMissing = false)
public class LocalLogPasswordResetDeliveryService implements PasswordResetDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(LocalLogPasswordResetDeliveryService.class);

    @Override
    public void deliverResetToken(User user, String rawToken, LocalDateTime expiresAtWib) {
        log.warn("[PERINGATAN LOCAL-DEV ONLY — TOKEN TIDAK DIKIRIM VIA EMAIL] "
                        + "Mode fallback local-log aktif! Password Reset Token untuk {} : {} | Berlaku hingga {} WIB. "
                        + "Aktifkan konfigurasi SMTP (MAIL_HOST, MAIL_USERNAME, MAIL_PASSWORD) untuk pengiriman email nyata.",
                user.getEmail(),
                rawToken,
                expiresAtWib);
    }
}
