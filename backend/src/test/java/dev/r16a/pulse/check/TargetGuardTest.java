package dev.r16a.pulse.check;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TargetGuardTest {

    private static boolean priv(String literal) throws Exception {
        return TargetGuard.isPrivate(InetAddress.getByName(literal));
    }

    @Test
    void refusesEveryNonPublicRange() throws Exception {
        assertTrue(priv("127.0.0.1"));
        assertTrue(priv("10.1.2.3"));
        assertTrue(priv("172.16.0.5"));
        assertTrue(priv("192.168.1.1"));
        assertTrue(priv("100.64.0.1"));
        assertTrue(priv("169.254.169.254"));
        assertTrue(priv("0.0.0.0"));
        assertTrue(priv("224.0.0.1"));
        assertTrue(priv("::1"));
        assertTrue(priv("fd00::1"));
        assertTrue(priv("fe80::1"));
    }

    @Test
    void allowsPublicAddresses() throws Exception {
        assertFalse(priv("8.8.8.8"));
        assertFalse(priv("1.1.1.1"));
    }
}
