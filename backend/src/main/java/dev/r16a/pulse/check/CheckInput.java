package dev.r16a.pulse.check;

import dev.r16a.pulse.monitor.Monitor;
import dev.r16a.pulse.monitor.MonitorSpecs.HttpSpec;
import dev.r16a.pulse.monitor.MonitorSpecs.Secrets;
import dev.r16a.pulse.monitor.MonitorSpecs.TcpSpec;
import dev.r16a.pulse.monitor.MonitorSpecs.TlsSpec;

/**
 * Everything one check needs, with secrets already opened. It exists only in memory for the length
 * of a check, and Secrets prints itself redacted.
 */
public record CheckInput(
        Monitor.Type type,
        int timeoutMs,
        HttpSpec http,
        TcpSpec tcp,
        TlsSpec tls,
        Secrets secrets) {
}
