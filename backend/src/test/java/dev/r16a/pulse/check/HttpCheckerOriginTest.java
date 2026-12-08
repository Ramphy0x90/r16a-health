package dev.r16a.pulse.check;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class HttpCheckerOriginTest {

    @Test
    void aRedirectOnTheSameOriginKeepsItsCredentials() {
        assertThat(HttpChecker.sameOrigin(URI.create("https://api.example.com/v1"),
                URI.create("https://api.example.com/v2/next"))).isTrue();
    }

    @Test
    void aRedirectToAnotherHostDropsCredentials() {
        assertThat(HttpChecker.sameOrigin(URI.create("https://api.example.com/"),
                URI.create("https://attacker.example.net/"))).isFalse();
    }

    @Test
    void aDifferentSchemeOrPortIsAnotherOrigin() {
        assertThat(HttpChecker.sameOrigin(URI.create("https://api.example.com/"),
                URI.create("http://api.example.com/"))).isFalse();
        assertThat(HttpChecker.sameOrigin(URI.create("https://api.example.com/"),
                URI.create("https://api.example.com:8443/"))).isFalse();
    }

    @Test
    void defaultPortsMatchTheExplicitOnes() {
        assertThat(HttpChecker.sameOrigin(URI.create("https://api.example.com/"),
                URI.create("https://api.example.com:443/"))).isTrue();
    }
}
