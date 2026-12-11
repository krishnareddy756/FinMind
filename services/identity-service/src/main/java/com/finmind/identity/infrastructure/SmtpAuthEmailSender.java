package com.finmind.identity.infrastructure;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
public class SmtpAuthEmailSender implements AuthEmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpAuthEmailSender.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String frontendBaseUrl;

    public SmtpAuthEmailSender(
            JavaMailSender mailSender,
            @Value("${finmind.mail.from:no-reply@finmind.local}") String fromAddress,
            @Value("${finmind.mail.frontend-base-url:http://localhost:5173}") String frontendBaseUrl) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.frontendBaseUrl = frontendBaseUrl;
    }

    @Override
    public void sendVerificationEmail(
            String recipientEmail, String displayName, String rawToken, Instant expiresAt) {
        String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        String verifyLink = frontendBaseUrl + "/verify-email?token=" + encodedToken;
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(recipientEmail);
        message.setSubject("Verify your FinMind email address");
        message.setText(
                "Hello "
                        + displayName
                        + ",\n\nPlease verify your FinMind email address using the single-use link below:\n"
                        + verifyLink
                        + "\n\nThis link expires at "
                        + expiresAt
                        + " UTC.\nIf you did not create a FinMind account, you can safely ignore this email.");
        mailSender.send(message);
        log.info("Dispatched email verification message (expiresAt={})", expiresAt);
    }

    @Override
    public void sendPasswordResetEmail(
            String recipientEmail, String displayName, String rawToken, Instant expiresAt) {
        String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        String resetLink = frontendBaseUrl + "/reset-password?token=" + encodedToken;
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(recipientEmail);
        message.setSubject("Reset your FinMind password");
        message.setText(
                "Hello "
                        + displayName
                        + ",\n\nUse this single-use link to reset your FinMind password:\n"
                        + resetLink
                        + "\n\nThis link expires at "
                        + expiresAt
                        + " UTC.");
        mailSender.send(message);
        log.info("Dispatched password reset message (expiresAt={})", expiresAt);
    }
}
