package com.unand.asrama.service;

import com.unand.asrama.entity.User;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SmtpPasswordResetDeliveryServiceTest {

    private SmtpPasswordResetDeliveryService smtpService;

    @Mock
    private ObjectProvider<JavaMailSender> mailSenderProvider;

    @Mock
    private JavaMailSender javaMailSender;

    private User activeUser;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        smtpService = new SmtpPasswordResetDeliveryService();
        ReflectionTestUtils.setField(smtpService, "mailSenderProvider", mailSenderProvider);
        ReflectionTestUtils.setField(smtpService, "mailHost", "smtp.gmail.com");
        ReflectionTestUtils.setField(smtpService, "mailUsername", "asrama.sender@unand.ac.id");
        ReflectionTestUtils.setField(smtpService, "mailPassword", "dummy-test-mail-pass");
        ReflectionTestUtils.setField(smtpService, "mailFrom", "asrama.sender@unand.ac.id");
        ReflectionTestUtils.setField(smtpService, "expiryMinutes", 15L);

        activeUser = new User();
        activeUser.setId(501);
        activeUser.setEmail("farhan@unand.ac.id");
        activeUser.setNama("Muhammad Farhan");
        activeUser.setPassword("$2a$10$secretBcryptHashNeverLeaked");
        activeUser.setIsActive(true);
    }

    @Test
    @DisplayName("SMTP Delivery: Menyusun MimeMessage HTML responsif sesuai template & mengirim ke email terdaftar di DB")
    void testSmtpDeliveryBuildsValidHtmlAndPlainTextEmail() throws Exception {
        MimeMessage realMimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);
        when(javaMailSender.createMimeMessage()).thenReturn(realMimeMessage);

        String rawToken = "Tok3nResetAman_32ByteRandomValueXYZ123456";
        LocalDateTime expiresAt = LocalDateTime.of(2026, 12, 7, 18, 15);

        assertDoesNotThrow(() -> smtpService.deliverResetToken(activeUser, rawToken, expiresAt));

        ArgumentCaptor<MimeMessage> msgCaptor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender).send(msgCaptor.capture());

        MimeMessage sent = msgCaptor.getValue();
        assertEquals(SmtpPasswordResetDeliveryService.EMAIL_SUBJECT, sent.getSubject());
        assertEquals("farhan@unand.ac.id", sent.getAllRecipients()[0].toString());
        assertEquals("asrama.sender@unand.ac.id", sent.getFrom()[0].toString());

        String html = smtpService.buildHtmlBody(rawToken, 15L, "07 Desember 2026, 18:15 WIB");
        String plain = smtpService.buildPlainTextBody(rawToken, 15L, "07 Desember 2026, 18:15 WIB");
        assertTrue(html.contains(rawToken));
        assertTrue(html.contains("15 menit"));
        assertTrue(html.contains("jangan berikan token kepada siapa pun"));
        assertFalse(html.contains(activeUser.getPassword()));
        assertTrue(plain.contains(rawToken));
        assertTrue(plain.contains("Sistem Informasi Absensi Asrama Universitas Andalas"));
    }

    @Test
    @DisplayName("SMTP Delivery: Menolak dengan aman bila konfigurasi SMTP kosong (tidak memberi sukses palsu)")
    void testSmtpDeliveryFailsSafelyWhenUnconfigured() {
        ReflectionTestUtils.setField(smtpService, "mailHost", "");
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> smtpService.deliverResetToken(activeUser, "dummyToken", LocalDateTime.now().plusMinutes(15)));
        assertTrue(ex.getMessage().contains("belum dikonfigurasi"));
        verify(javaMailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("SMTP Delivery: Menolak dengan aman bila spring.mail.password kosong atau whitespace")
    void testSmtpDeliveryFailsSafelyWhenPasswordMissing() {
        ReflectionTestUtils.setField(smtpService, "mailPassword", "   ");
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> smtpService.assertDeliveryReady());
        assertTrue(ex.getMessage().contains("belum dikonfigurasi"));
        verify(javaMailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("Profile Guard: Mode local-log TIDAK aktif pada default, staging, prod, production, maupun dev+staging")
    void testLocalLogDisabledOutsideExplicitDevProfile() {
        ApplicationContextRunner baseRunner = new ApplicationContextRunner()
                .withUserConfiguration(SmtpPasswordResetDeliveryService.class, LocalLogPasswordResetDeliveryService.class);

        // default + local-log -> hanya SMTP aktif
        baseRunner.withPropertyValues("app.reset-password.delivery-mode=local-log")
                .run(ctx -> {
                    assertTrue(ctx.getBeansOfType(LocalLogPasswordResetDeliveryService.class).isEmpty());
                    assertEquals(1, ctx.getBeansOfType(SmtpPasswordResetDeliveryService.class).size());
                });

        // staging + local-log -> hanya SMTP aktif
        baseRunner.withPropertyValues("spring.profiles.active=staging", "app.reset-password.delivery-mode=local-log")
                .run(ctx -> {
                    assertTrue(ctx.getBeansOfType(LocalLogPasswordResetDeliveryService.class).isEmpty());
                    assertEquals(1, ctx.getBeansOfType(SmtpPasswordResetDeliveryService.class).size());
                });

        // prod + local-log -> hanya SMTP aktif
        baseRunner.withPropertyValues("spring.profiles.active=prod", "app.reset-password.delivery-mode=local-log")
                .run(ctx -> {
                    assertTrue(ctx.getBeansOfType(LocalLogPasswordResetDeliveryService.class).isEmpty());
                    assertEquals(1, ctx.getBeansOfType(SmtpPasswordResetDeliveryService.class).size());
                });

        // production + local-log -> hanya SMTP aktif
        baseRunner.withPropertyValues("spring.profiles.active=production", "app.reset-password.delivery-mode=local-log")
                .run(ctx -> {
                    assertTrue(ctx.getBeansOfType(LocalLogPasswordResetDeliveryService.class).isEmpty());
                    assertEquals(1, ctx.getBeansOfType(SmtpPasswordResetDeliveryService.class).size());
                });

        // dev,staging + local-log -> hanya SMTP aktif
        baseRunner.withPropertyValues("spring.profiles.active=dev,staging", "app.reset-password.delivery-mode=local-log")
                .run(ctx -> {
                    assertTrue(ctx.getBeansOfType(LocalLogPasswordResetDeliveryService.class).isEmpty());
                    assertEquals(1, ctx.getBeansOfType(SmtpPasswordResetDeliveryService.class).size());
                });

        // dev + smtp (default) -> hanya SMTP aktif
        baseRunner.withPropertyValues("spring.profiles.active=dev", "app.reset-password.delivery-mode=smtp")
                .run(ctx -> {
                    assertTrue(ctx.getBeansOfType(LocalLogPasswordResetDeliveryService.class).isEmpty());
                    assertEquals(1, ctx.getBeansOfType(SmtpPasswordResetDeliveryService.class).size());
                });

        // dev + local-log -> local-log aktif, SMTP tidak aktif (eksplisit dev lokal)
        baseRunner.withPropertyValues("spring.profiles.active=dev", "app.reset-password.delivery-mode=local-log")
                .run(ctx -> {
                    assertEquals(1, ctx.getBeansOfType(LocalLogPasswordResetDeliveryService.class).size());
                    assertTrue(ctx.getBeansOfType(SmtpPasswordResetDeliveryService.class).isEmpty());
                });
    }

    @Test
    @DisplayName("SMTP Delivery: Menangani kegagalan server SMTP (MailSendException) tanpa membocorkan token")
    void testSmtpDeliveryHandlesMailExceptionSafely() {
        MimeMessage realMimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSenderProvider.getIfAvailable()).thenReturn(javaMailSender);
        when(javaMailSender.createMimeMessage()).thenReturn(realMimeMessage);
        doThrow(new MailSendException("SMTP auth failed")).when(javaMailSender).send(any(MimeMessage.class));

        String secretToken = "SUPER_SECRET_RESET_TOKEN_999";
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> smtpService.deliverResetToken(activeUser, secretToken, LocalDateTime.now().plusMinutes(15)));
        assertTrue(ex.getMessage().contains("Gagal mengirim email"));
        assertFalse(ex.getMessage().contains(secretToken));
    }
}
