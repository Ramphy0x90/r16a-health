package dev.r16a.pulse.common.crypto;

import dev.r16a.pulse.common.config.PulseProperties;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecretBoxTest {

    private static String newKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    private static PulseProperties props(String current, String previous) {
        return new PulseProperties("https://pulse.example", current, previous, null, null, null, null,
                false, false, false, 30, 200, 30, 400, "", true, "");
    }

    @Test
    void roundTripsOnlyWithTheSameAssociatedData() {
        SecretBox box = new SecretBox(props(newKey(), null));
        String sealed = box.seal("bot-token-value", "monitor:abc:secrets");
        assertEquals("bot-token-value", box.open(sealed, "monitor:abc:secrets"));
        assertThrows(SecretBox.SecretException.class, () -> box.open(sealed, "monitor:other:secrets"));
    }

    @Test
    void aTamperedValueIsRefused() {
        SecretBox box = new SecretBox(props(newKey(), null));
        String sealed = box.seal("value", "aad");
        String[] parts = sealed.split(":");
        parts[3] = parts[3].substring(0, parts[3].length() - 2) + (parts[3].endsWith("A") ? "B" : "A");
        String tampered = String.join(":", parts);
        assertThrows(SecretBox.SecretException.class, () -> box.open(tampered, "aad"));
    }

    @Test
    void valuesSealedUnderThePreviousKeyOpenAndNeedRekey() {
        String oldKey = newKey();
        String sealedWithOld = new SecretBox(props(oldKey, null)).seal("secret", "aad");
        SecretBox rotated = new SecretBox(props(newKey(), oldKey));
        assertEquals("secret", rotated.open(sealedWithOld, "aad"));
        assertTrue(rotated.needsRekey(sealedWithOld));
        assertFalse(rotated.needsRekey(rotated.seal("fresh", "aad")));
    }
}
