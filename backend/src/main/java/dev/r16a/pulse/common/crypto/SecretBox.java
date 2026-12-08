package dev.r16a.pulse.common.crypto;

import dev.r16a.pulse.common.config.PulseProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * AES-256-GCM sealing for values stored at rest. A sealed value has the form
 * {@code v1}, then the key id, the nonce and the ciphertext, each separated by a colon. Each seal uses a fresh random 12 byte nonce and an
 * associated data string that binds the ciphertext to one row and field, so a value copied to
 * another row fails to open.
 *
 * The key id is the first four bytes of SHA-256 over the key. It is not a secret and lets the
 * box pick the right key during rotation without trying both.
 */
@Component
public class SecretBox {

    private static final String PREFIX = "v1";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKey current;
    private final String currentId;
    private final SecretKey previous;
    private final String previousId;

    public SecretBox(PulseProperties properties) {
        this.current = keyOf(properties.encryptionKey());
        this.currentId = idOf(current);
        if (properties.encryptionKeyPrevious() != null && !properties.encryptionKeyPrevious().isBlank()) {
            this.previous = keyOf(properties.encryptionKeyPrevious());
            this.previousId = idOf(previous);
        } else {
            this.previous = null;
            this.previousId = null;
        }
    }

    public String seal(String plaintext, String associatedData) {
        return sealWith(current, currentId, plaintext, associatedData);
    }

    /**
     * Opens a sealed value. Failures are reported with a generic message, because the exception
     * text must never carry the plaintext, the key or the ciphertext.
     */
    public String open(String sealed, String associatedData) {
        String[] parts = sealed.split(":", -1);
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            throw new SecretException("sealed value has an unknown format");
        }
        SecretKey key;
        if (currentId.equals(parts[1])) {
            key = current;
        } else if (previousId != null && previousId.equals(parts[1])) {
            key = previous;
        } else {
            throw new SecretException("sealed value was written with an unknown key");
        }
        try {
            byte[] nonce = Base64.getUrlDecoder().decode(parts[2]);
            byte[] ciphertext = Base64.getUrlDecoder().decode(parts[3]);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new SecretException("sealed value could not be opened");
        }
    }

    /** True when the value was sealed with a key other than the current one. */
    public boolean needsRekey(String sealed) {
        String[] parts = sealed.split(":", -1);
        return parts.length == 4 && !currentId.equals(parts[1]);
    }

    private static String sealWith(SecretKey key, String keyId, String plaintext, String associatedData) {
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            RANDOM.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            return PREFIX + ":" + keyId + ":" + encoder.encodeToString(nonce) + ":" + encoder.encodeToString(ciphertext);
        } catch (GeneralSecurityException e) {
            throw new SecretException("sealing failed");
        }
    }

    private static SecretKey keyOf(String base64Key) {
        byte[] raw = Base64.getDecoder().decode(base64Key.trim());
        return new SecretKeySpec(raw, "AES");
    }

    private static String idOf(SecretKey key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getEncoded());
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable on this JVM");
        }
    }

    /** Thrown for any failure to seal or open, carrying no secret material. */
    public static class SecretException extends RuntimeException {
        public SecretException(String message) {
            super(message);
        }
    }
}
