package com.fileserver.encryption;

import com.fileserver.config.AppProperties;
import com.fileserver.error.AppException;
import com.fileserver.error.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.CipherOutputStream;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM helpers. This is standard authenticated encryption, not a custom
 * algorithm.
 *
 * <p>On-disk layout (same as the Python reference server):
 * <pre>
 *   nonce (12 bytes) || ciphertext || tag (16 bytes)
 * </pre>
 *
 * <p>Encryption/decryption stream through a {@link Cipher} so the JVM does not
 * need the entire file in a single byte[]. Authentication still applies to the
 * whole message: decryption is written to a temp file and only considered
 * successful after {@code doFinal} verifies the GCM tag. Plaintext is never
 * streamed to the client before that check.
 *
 * <p>The 32-byte key is loaded from configuration / {@code ENCRYPTION_KEY}.
 * It is never logged or returned by the API.
 */
@Component
public class EncryptionService {

    private static final Logger log = LoggerFactory.getLogger(EncryptionService.class);

    public static final int NONCE_SIZE = 12;
    public static final int TAG_SIZE = 16;
    private static final int GCM_TAG_BITS = 128;
    private static final int BUFFER = 64 * 1024;

    private final boolean enabled;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public EncryptionService(AppProperties properties) {
        this.enabled = properties.isEncryptionEnabled();
        byte[] raw = properties.encryptionKeyBytes();
        this.key = raw == null ? null : new SecretKeySpec(raw, "AES");
        if (enabled && this.key == null) {
            throw new IllegalStateException("AES-256-GCM requires a 32-byte encryption key");
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean canDecrypt() {
        return key != null;
    }

    /**
     * Encrypt {@code plaintext} into {@code destination} as nonce||ciphertext||tag.
     */
    public void encrypt(InputStream plaintext, OutputStream destination) {
        requireEnabled();
        byte[] nonce = new byte[NONCE_SIZE];
        random.nextBytes(nonce);
        try {
            destination.write(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, nonce));
            // CipherOutputStream writes ciphertext incrementally and appends the GCM tag on close.
            try (CipherOutputStream cos = new CipherOutputStream(new NonClosingOutputStream(destination), cipher)) {
                plaintext.transferTo(cos);
            }
        } catch (AppException ex) {
            throw ex;
        } catch (GeneralSecurityException | IOException ex) {
            log.error("Encryption failed: {}", ex.getClass().getSimpleName());
            throw new AppException(
                    ErrorCode.INTERNAL_ERROR,
                    "An unexpected error occurred while processing the request.",
                    500,
                    "encryption failure",
                    ex);
        }
    }

    /**
     * Decrypt a payload produced by {@link #encrypt} into {@code destination}.
     *
     * <p>Decryption is allowed whenever a key is configured, even if new
     * encrypted uploads are disabled via {@code ENCRYPTION_ENABLED=false}.
     */
    public void decrypt(InputStream encrypted, OutputStream destination) {
        if (key == null) {
            throw new AppException(
                    ErrorCode.INTERNAL_ERROR,
                    "An unexpected error occurred while processing the request.",
                    500,
                    "decrypt called without encryption key");
        }
        try {
            byte[] nonce = encrypted.readNBytes(NONCE_SIZE);
            if (nonce.length != NONCE_SIZE) {
                throw decryptionFailed(null);
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, nonce));
            byte[] buf = new byte[BUFFER];
            int n;
            while ((n = encrypted.read(buf)) != -1) {
                byte[] out = cipher.update(buf, 0, n);
                if (out != null && out.length > 0) {
                    destination.write(out);
                }
            }
            byte[] last = cipher.doFinal();
            if (last != null && last.length > 0) {
                destination.write(last);
            }
            destination.flush();
        } catch (AppException ex) {
            throw ex;
        } catch (AEADBadTagException ex) {
            throw decryptionFailed(ex);
        } catch (GeneralSecurityException | IOException ex) {
            log.warn("Decryption failed: {}", ex.getClass().getSimpleName());
            throw decryptionFailed(ex);
        }
    }

    private void requireEnabled() {
        if (!enabled || key == null) {
            throw new AppException(
                    ErrorCode.BAD_REQUEST, "Encryption is disabled on this server.", 400);
        }
    }

    private static AppException decryptionFailed(Throwable cause) {
        return new AppException(
                ErrorCode.DECRYPTION_FAILED,
                "Unable to decrypt the requested file.",
                500,
                "decryption failure",
                cause);
    }

    /**
     * CipherOutputStream closes the wrapped stream; we still need to keep the
     * caller's stream open when it is a buffered file channel used later.
     */
    private static final class NonClosingOutputStream extends OutputStream {
        private final OutputStream delegate;

        private NonClosingOutputStream(OutputStream delegate) {
            this.delegate = delegate;
        }

        @Override
        public void write(int b) throws IOException {
            delegate.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            delegate.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            delegate.flush();
        }

        @Override
        public void close() {
            // Intentionally do not close the delegate.
        }
    }
}
