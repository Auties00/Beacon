package com.github.auties00.beacon.apns.client;

import com.dd.plist.NSDictionary;
import com.github.auties00.beacon.apns.ApnsSession;
import com.github.auties00.beacon.apns.ApnsSessionBuilder;
import com.github.auties00.beacon.apns.activation.ApnsActivationCrypto;
import com.github.auties00.beacon.apns.activation.ApnsActivationInfo;
import com.github.auties00.beacon.http.HttpClient;
import com.github.auties00.beacon.http.HttpRequest;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The device activation request, which obtains an Apple-signed device certificate for an {@link ApnsSession}.
 *
 * <p>Activating a device generates a fresh RSA key pair, wraps a certificate signing request for it in an
 * activation-info property list, signs that list with the FairPlay key of {@link ApnsActivationCrypto}, and posts it
 * to Apple's activation service at {@code albert.apple.com} together with the matching FairPlay certificate chain.
 * Apple answers with the device certificate the courier connection later presents in its {@code CONNECT} packet. A
 * session that already holds a certificate needs no request, so a session resumed through
 * {@link com.github.auties00.beacon.apns.ApnsClientBuilder#loadSession(ApnsSession)} is used as is.
 *
 * <p>Instances hold no state besides the HTTP client they send through.
 */
final class ApnsActivation {
    /**
     * The logger of this class.
     */
    private static final System.Logger LOGGER = System.getLogger(ApnsActivation.class.getName());

    /**
     * The endpoint of Apple's device activation service, which signs the device certificate request.
     */
    private static final URI ACTIVATION_URI = URI.create("https://albert.apple.com/WebObjects/ALUnbrick.woa/wa/deviceActivation");

    /**
     * The pattern that extracts the property list carrying the device certificate from the activation response.
     *
     * <p>The response body embeds that property list between literal {@code <Protocol>} tags; group 1 captures it.
     */
    private static final Pattern PROTOCOL_PATTERN = Pattern.compile(
            "<Protocol>([^*]+)</Protocol>", Pattern.MULTILINE);

    /**
     * The timeout of the activation request.
     */
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(30);

    /**
     * How long before its expiry a device certificate is replaced by a new activation.
     *
     * @implNote A day leaves a margin for a connection opened just before the certificate expires.
     */
    private static final Duration RENEWAL_MARGIN = Duration.ofDays(1);

    /**
     * The FairPlay certificate chain sent as {@code FairPlayCertChain} in every activation request, as concatenated
     * DER certificates, leaf first.
     *
     * <p>The leaf certificate belongs to the FairPlay private key embedded in {@link ApnsActivationCrypto}; Apple
     * verifies the request's {@code FairPlaySignature}, produced by
     * {@link ApnsActivationCrypto#signActivationInfo(byte[])}, against it.
     */
    private static final byte[] FAIRPLAY_CERT_CHAIN = Base64.getDecoder().decode(
            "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");

    /**
     * The HTTP client the activation request is sent through; owned by the caller, which closes it.
     */
    private final HttpClient http;

    /**
     * Creates an activation helper that sends through the given HTTP client.
     *
     * @param http the HTTP client to send through; not closed by this object
     * @throws NullPointerException if {@code http} is {@code null}
     */
    ApnsActivation(HttpClient http) {
        this.http = Objects.requireNonNull(http, "http");
    }

    /**
     * Returns an activated form of {@code session}, activating a new device with Apple if needed.
     *
     * <p>If {@code session} already holds both halves of its key pair and a device certificate that is valid for more
     * than {@link #RENEWAL_MARGIN}, it is returned as is and no request is made. Otherwise the result is a new session with the same
     * {@link ApnsSession#config() configuration}, a fresh RSA key pair and the device certificate Apple issued for it;
     * {@code session} itself is never modified. The call blocks for the duration of the HTTP request.
     *
     * @param session the session to activate
     * @return {@code session} if it is already activated, otherwise a new activated session
     * @throws IOException if the request fails, Apple answers with a status other than 2xx, or the response carries no
     *                     device certificate
     */
    ApnsSession activate(ApnsSession session) throws IOException {
        if (session.privateKeyDer().length > 0
                && session.publicKeyDer().length > 0
                && isCurrent(session.deviceCertificate())) {
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "apns activation skipped, session already populated");
            return session;
        }
        if (LOGGER.isLoggable(Level.INFO)) LOGGER.log(Level.INFO, "apns activation starting");
        var keyPair = ApnsActivationCrypto.newRsaKeyPair();
        var csr = ApnsActivationCrypto.generateCsr(keyPair);
        var activationXml = buildActivationInfoXml(csr);
        var signature = ApnsActivationCrypto.signActivationInfo(activationXml);
        var body = buildOuterActivationBody(activationXml, signature);

        var request = HttpRequest.newBuilder(ACTIVATION_URI)
                .timeout(HTTP_TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST("device=Windows&activation-info="
                        + URLEncoder.encode(body, StandardCharsets.UTF_8))
                .build();
        String responseBody;
        int status;
        try (var response = http.send(request)) {
            status = response.statusCode();
            responseBody = response.bodyAsString();
        }
        if (status / 100 != 2) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns activation http failed, status={0}", status);
            throw new IOException("APNS activation HTTP " + status + ": " + responseBody);
        }
        var matcher = PROTOCOL_PATTERN.matcher(responseBody);
        if (!matcher.find()) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns activation response missing protocol block");
            throw new IOException("activation response missing <Protocol> block: " + responseBody);
        }
        var protocol = matcher.group(1).getBytes(StandardCharsets.UTF_8);
        var info = ApnsActivationInfo.ofPlist(protocol);
        var activated = new ApnsSessionBuilder()
                .config(session.config())
                .privateKeyDer(keyPair.getPrivate().getEncoded())
                .publicKeyDer(keyPair.getPublic().getEncoded())
                .deviceCertificate(info.deviceCertificate())
                .build();
        if (LOGGER.isLoggable(Level.INFO)) LOGGER.log(Level.INFO, "apns activation complete");
        return activated;
    }

    /**
     * Returns whether a device certificate is present and stays valid for more than {@link #RENEWAL_MARGIN}.
     *
     * @param certificate the device certificate, PEM or DER, or an empty array if the session holds none
     * @return {@code true} if the certificate can still be used, {@code false} if it is missing, unparseable, expired
     *         or about to expire
     */
    private static boolean isCurrent(byte[] certificate) {
        if (certificate.length == 0) {
            return false;
        }
        try {
            var parsed = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(certificate));
            return parsed.getNotAfter().toInstant().isAfter(Instant.now().plus(RENEWAL_MARGIN));
        } catch (CertificateException | ClassCastException exception) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "apns device certificate is unreadable, activating again", exception);
            return false;
        }
    }

    /**
     * Encodes the activation-info property list that carries a certificate signing request.
     *
     * <p>The list describes an unactivated device of class {@code Windows}; its {@code ActivationRandomness} and
     * {@code UniqueDeviceID} are fresh random UUIDs on every call. The result is returned as bytes because the FairPlay
     * signature covers exactly these bytes, which are then embedded unchanged in the outer property list.
     *
     * @param csr the PEM-encoded certificate signing request, as returned by
     *            {@link ApnsActivationCrypto#generateCsr(java.security.KeyPair)}
     * @return the property list in XML form, encoded as UTF-8
     */
    private static byte[] buildActivationInfoXml(byte[] csr) {
        var dict = new NSDictionary();
        dict.put("ActivationRandomness", UUID.randomUUID().toString());
        dict.put("ActivationState", "Unactivated");
        dict.put("BuildVersion", "10.6.4");
        dict.put("DeviceCertRequest", csr);
        dict.put("DeviceClass", "Windows");
        dict.put("ProductType", "windows1,1");
        dict.put("ProductVersion", "10.6.4");
        dict.put("SerialNumber", "WindowSerial");
        dict.put("UniqueDeviceID", UUID.randomUUID().toString());
        return dict.toXMLPropertyList().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Encodes the outer activation property list, which carries the activation info, its FairPlay signature and the
     * FairPlay certificate chain.
     *
     * <p>The result is the value of the {@code activation-info} form parameter of the activation request.
     *
     * @param activationXml the activation-info property list, as returned by {@link #buildActivationInfoXml(byte[])}
     * @param signature     the FairPlay signature of {@code activationXml}
     * @return the property list in XML form
     */
    private static String buildOuterActivationBody(byte[] activationXml, byte[] signature) {
        var dict = new NSDictionary();
        dict.put("ActivationInfoComplete", true);
        dict.put("ActivationInfoXML", activationXml);
        dict.put("FairPlayCertChain", FAIRPLAY_CERT_CHAIN);
        dict.put("FairPlaySignature", signature);
        return dict.toXMLPropertyList();
    }
}
