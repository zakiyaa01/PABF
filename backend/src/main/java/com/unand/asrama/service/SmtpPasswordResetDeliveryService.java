package com.unand.asrama.service;

import com.unand.asrama.entity.User;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Implementasi pengiriman token reset password via SMTP (Spring Boot Mail / JavaMailSender).
 * Aktif secara default (app.reset-password.delivery-mode=smtp) serta selalu aktif di luar profil 'dev'
 * (termasuk profil default, 'staging', 'prod', dan 'production').
 * Tidak pernah mencatat token mentah maupun kredensial SMTP ke log aplikasi.
 */
@Service
@Conditional(SmtpPasswordResetDeliveryService.SmtpDeliveryCondition.class)
public class SmtpPasswordResetDeliveryService implements PasswordResetDeliveryService {

    /**
     * Kondisi aktifasi SMTP delivery: selalu aktif kecuali jika aplikasi dijalankan secara eksplisit
     * pada profil 'dev' (bukan staging/prod/production) dengan app.reset-password.delivery-mode=local-log.
     */
    public static class SmtpDeliveryCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            Environment env = context.getEnvironment();
            String mode = env.getProperty("app.reset-password.delivery-mode", "smtp");
            boolean localLogMode = "local-log".equalsIgnoreCase(mode != null ? mode.trim() : "");
            boolean strictDevOnly = env.acceptsProfiles(Profiles.of("dev & !staging & !prod & !production"));
            return !(localLogMode && strictDevOnly);
        }
    }

    private static final Logger log = LoggerFactory.getLogger(SmtpPasswordResetDeliveryService.class);
    public static final String EMAIL_SUBJECT = "Permintaan Reset Kata Sandi — Sistem Absensi Asrama UNAND";

    private static final DateTimeFormatter EXPIRY_FORMATTER =
            DateTimeFormatter.ofPattern("dd MMMM yyyy, HH:mm", Locale.forLanguageTag("id-ID"));

    @Autowired
    private ObjectProvider<JavaMailSender> mailSenderProvider;

    @Value("${spring.mail.host:}")
    private String mailHost;

    @Value("${spring.mail.username:}")
    private String mailUsername;

    @Value("${spring.mail.password:}")
    private String mailPassword;

    @Value("${app.mail.from:}")
    private String mailFrom;

    @Value("${app.reset-password.expiry-minutes:15}")
    private long expiryMinutes;

    @Override
    public void assertDeliveryReady() {
        JavaMailSender mailSender = mailSenderProvider != null ? mailSenderProvider.getIfAvailable() : null;
        if (mailSender == null
                || mailHost == null || mailHost.trim().isEmpty()
                || mailUsername == null || mailUsername.trim().isEmpty()
                || mailPassword == null || mailPassword.trim().isEmpty()) {
            log.error("[SMTP] Layanan email reset password tidak siap: konfigurasi SMTP (MAIL_HOST / MAIL_USERNAME / MAIL_PASSWORD) belum lengkap.");
            throw new IllegalStateException(
                    "Layanan pengiriman email reset kata sandi belum dikonfigurasi dengan benar. Silakan hubungi administrator."
            );
        }
    }

    @Override
    public void deliverResetToken(User user, String rawToken, LocalDateTime expiresAtWib) {
        if (user == null || user.getEmail() == null || user.getEmail().trim().isEmpty()) {
            throw new IllegalStateException("Alamat email akun tujuan tidak tersedia.");
        }

        assertDeliveryReady();
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();

        String recipientEmail = user.getEmail().trim();
        String senderAddress = (mailFrom != null && !mailFrom.trim().isEmpty())
                ? mailFrom.trim()
                : mailUsername.trim();
        long validMinutes = expiryMinutes > 0 ? expiryMinutes : 15L;
        String formattedExpiry = expiresAtWib != null ? expiresAtWib.format(EXPIRY_FORMATTER) + " WIB" : validMinutes + " menit";

        String plainTextBody = buildPlainTextBody(rawToken, validMinutes, formattedExpiry);
        String htmlBody = buildHtmlBody(rawToken, validMinutes, formattedExpiry);

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, StandardCharsets.UTF_8.name());
            helper.setFrom(senderAddress);
            helper.setTo(recipientEmail);
            helper.setSubject(EMAIL_SUBJECT);
            helper.setText(plainTextBody, htmlBody);

            mailSender.send(mimeMessage);
            log.info("[SMTP] Email reset kata sandi berhasil dikirim ke alamat terdaftar (berlaku hingga {}).", formattedExpiry);
        } catch (MailException ex) {
            log.error("[SMTP] Gagal mengirim email reset kata sandi melalui server SMTP: {}", ex.getMessage());
            throw new IllegalStateException(
                    "Gagal mengirim email reset kata sandi. Silakan coba beberapa saat lagi atau hubungi administrator."
            );
        } catch (Exception ex) {
            log.error("[SMTP] Terjadi kesalahan saat menyusun pesan email reset kata sandi: {}", ex.getMessage());
            throw new IllegalStateException(
                    "Terjadi kesalahan pada layanan pengiriman email. Silakan coba beberapa saat lagi."
            );
        }
    }

    public String buildPlainTextBody(String rawToken, long validMinutes, String formattedExpiry) {
        return "Halo,\n\n"
                + "Kami menerima permintaan untuk mengatur ulang kata sandi akun Sistem Informasi Absensi Asrama Universitas Andalas.\n\n"
                + "Berikut token reset kata sandi Anda:\n\n"
                + rawToken + "\n\n"
                + "Token ini hanya berlaku selama " + validMinutes + " menit (hingga " + formattedExpiry + ") dan hanya dapat digunakan satu kali.\n\n"
                + "Jika Anda tidak merasa melakukan permintaan ini, abaikan email ini dan jangan berikan token kepada siapa pun.\n\n"
                + "Salam,\n"
                + "Sistem Informasi Absensi Asrama Universitas Andalas.";
    }

    public String buildHtmlBody(String rawToken, long validMinutes, String formattedExpiry) {
        String safeToken = escapeHtml(rawToken);
        String safeExpiry = escapeHtml(formattedExpiry);
        return "<!DOCTYPE html>"
                + "<html lang=\"id\"><head><meta charset=\"UTF-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">"
                + "<title>" + EMAIL_SUBJECT + "</title></head>"
                + "<body style=\"margin:0;padding:0;background-color:#f1f5f9;font-family:Arial,Helvetica,sans-serif;color:#0f172a;\">"
                + "<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" style=\"padding:24px 12px;\">"
                + "<tr><td align=\"center\">"
                + "<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" style=\"max-width:560px;background-color:#ffffff;border-radius:12px;overflow:hidden;border:1px solid #e2e8f0;\">"
                + "<tr><td style=\"background-color:#1e3a8a;padding:24px 28px;color:#ffffff;\">"
                + "<div style=\"font-size:12px;font-weight:bold;letter-spacing:1px;color:#fbbf24;text-transform:uppercase;\">SIA-ASRAMA UNAND</div>"
                + "<h1 style=\"margin:6px 0 0;font-size:20px;line-height:1.3;\">Permintaan Reset Kata Sandi</h1>"
                + "</td></tr>"
                + "<tr><td style=\"padding:28px;\">"
                + "<p style=\"margin:0 0 14px;font-size:14px;line-height:1.6;\">Halo,</p>"
                + "<p style=\"margin:0 0 18px;font-size:14px;line-height:1.6;\">"
                + "Kami menerima permintaan untuk mengatur ulang kata sandi akun <strong>Sistem Informasi Absensi Asrama Universitas Andalas</strong>."
                + "</p>"
                + "<p style=\"margin:0 0 10px;font-size:14px;font-weight:bold;color:#1e293b;\">Berikut token reset kata sandi Anda:</p>"
                + "<div style=\"background-color:#f8fafc;border:2px dashed #1e3a8a;border-radius:10px;padding:16px 18px;margin:0 0 18px;text-align:center;\">"
                + "<code style=\"font-family:'Courier New',Courier,monospace;font-size:17px;font-weight:bold;letter-spacing:0.8px;color:#0f172a;word-break:break-all;\">"
                + safeToken
                + "</code></div>"
                + "<p style=\"margin:0 0 14px;font-size:13px;line-height:1.6;color:#334155;\">"
                + "Token ini hanya berlaku selama <strong>" + validMinutes + " menit</strong> (hingga <strong>" + safeExpiry + "</strong>) "
                + "dan hanya dapat digunakan <strong>satu kali</strong>."
                + "</p>"
                + "<div style=\"background-color:#fef2f2;border-left:4px solid #dc2626;padding:12px 14px;border-radius:6px;margin:0 0 20px;font-size:13px;line-height:1.5;color:#991b1b;\">"
                + "Jika Anda tidak merasa melakukan permintaan ini, abaikan email ini dan <strong>jangan berikan token kepada siapa pun</strong>."
                + "</div>"
                + "<p style=\"margin:0;font-size:13px;line-height:1.6;color:#475569;\">Salam,<br>"
                + "<strong>Sistem Informasi Absensi Asrama Universitas Andalas</strong></p>"
                + "</td></tr>"
                + "<tr><td style=\"background-color:#f8fafc;padding:14px 28px;border-top:1px solid #e2e8f0;font-size:11px;color:#64748b;text-align:center;\">"
                + "Email ini dikirim secara otomatis oleh SIA-Asrama UNAND. Mohon tidak membalas email ini."
                + "</td></tr>"
                + "</table></td></tr></table></body></html>";
    }

    private String escapeHtml(String input) {
        if (input == null) return "";
        return input.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
