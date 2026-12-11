package com.finmind.consent.crypto;

/**
 * Explicit non-secret exception raised when envelope encryption or authenticated decryption fails.
 * Messages must never contain plaintext tokens, DEKs, KEKs, or raw ciphertext.
 */
public class EnvelopeCryptoException extends RuntimeException {

    public EnvelopeCryptoException(String message) {
        super(message);
    }

    public EnvelopeCryptoException(String message, Throwable cause) {
        super(message, cause);
    }
}
