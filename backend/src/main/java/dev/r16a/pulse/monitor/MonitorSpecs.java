package dev.r16a.pulse.monitor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * Shapes stored with each monitor. {@link StoredConfig} is saved as plain JSON, so it must hold no
 * secret. {@link Secrets} is sealed as a whole with AAD bound to the monitor row, and it is the only
 * place that headers, request bodies and credentials are kept.
 */
public final class MonitorSpecs {

    private MonitorSpecs() {
    }

    public record StoredConfig(HttpSpec http, TcpSpec tcp, TlsSpec tls) {
    }

    public record HttpSpec(
            String method,
            String url,
            String expectedStatus,
            boolean followRedirects,
            int maxRedirects,
            String bodyContentType,
            String authType,
            String authHeaderName,
            String authUsername,
            Assertions assertions) {
    }

    public record Assertions(
            String bodyContains,
            String bodyNotContains,
            boolean caseSensitive,
            String jsonPath,
            String jsonExpected,
            String headerName,
            String headerExpected,
            String headerMode,
            Integer maxResponseMs) {
    }

    public record TcpSpec(String host, int port) {
    }

    public record TlsSpec(String host, int port, String sni) {
    }

    public record Header(String name, String value) {
        @Override
        public String toString() {
            return "Header[name=" + name + ", value=[redacted]]";
        }
    }

    public record Secrets(String body, List<Header> headers, String authSecret) implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        public String toString() {
            return "Secrets[body=[redacted], headers=" + (headers == null ? 0 : headers.size())
                    + ", authSecret=[redacted]]";
        }
    }
}
