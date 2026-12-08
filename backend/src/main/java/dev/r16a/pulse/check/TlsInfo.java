package dev.r16a.pulse.check;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.HexFormat;

/** Expiry and SHA-256 fingerprint of a leaf certificate. The fingerprint identifies a certificate across renewals. */
public record TlsInfo(Instant expiresAt, String fingerprint) {

    public static TlsInfo of(X509Certificate certificate) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
            return new TlsInfo(certificate.getNotAfter().toInstant(), HexFormat.of().formatHex(digest));
        } catch (NoSuchAlgorithmException | CertificateEncodingException e) {
            throw new IllegalStateException("The certificate could not be fingerprinted");
        }
    }
}
