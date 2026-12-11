package com.finmind.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.finmind.identity.infrastructure.OpaqueTokenCodec;
import com.finmind.identity.infrastructure.SmtpAuthEmailSender;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class OpaqueTokenAndEmailFoundationTest {

    private final OpaqueTokenCodec codec = new OpaqueTokenCodec();

    @Test
    void generatesUnpredictableOpaqueTokensAndDeterministicSha256Hex() {
        String tokenA = codec.generateOpaqueToken();
        String tokenB = codec.generateOpaqueToken();

        assertThat(tokenA).hasSizeGreaterThanOrEqualTo(43);
        assertThat(tokenA).isNotEqualTo(tokenB);

        String hash1 = codec.sha256Hex(tokenA);
        String hash2 = codec.sha256Hex(tokenA);
        assertThat(hash1).hasSize(64).matches("^[0-9a-f]{64}$");
        assertThat(hash1).isEqualTo(hash2);
        assertThat(hash1).isNotEqualTo(codec.sha256Hex(tokenB));
    }

    @Test
    void smtpEmailSenderDispatchesVerificationLinkThroughMailSender() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        SmtpAuthEmailSender sender =
                new SmtpAuthEmailSender(mailSender, "no-reply@finmind.local", "http://localhost:5173");

        Instant expiresAt = Instant.parse("2026-12-11T10:00:00Z");
        sender.sendVerificationEmail("user@finmind.test", "Priya", "raw-test-token-123", expiresAt);

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());

        SimpleMailMessage msg = captor.getValue();
        assertThat(msg.getTo()).containsExactly("user@finmind.test");
        assertThat(msg.getFrom()).isEqualTo("no-reply@finmind.local");
        assertThat(msg.getText()).contains("http://localhost:5173/verify-email?token=raw-test-token-123");
    }
}
