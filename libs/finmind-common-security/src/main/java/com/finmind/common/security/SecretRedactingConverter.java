package com.finmind.common.security;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * Logback message converter automatically scrubbing secrets, JWTs, and API keys before stdout/CloudWatch (AC-15).
 */
public class SecretRedactingConverter extends MessageConverter {

    @Override
    public String convert(ILoggingEvent event) {
        return SecretRedactor.redact(super.convert(event));
    }
}
