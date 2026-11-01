package com.github.auties00.beacon.apns.courier;


import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.System.Logger.Level;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * The cryptographic operations of the courier login and subscription.
 *
 * <p>A courier login ({@link ApnsPayloadTag#CONNECT}) carries the device certificate, a fresh nonce and the
 * signature of that nonce by the device private key; topics are addressed on the wire by the SHA-1 hash of their
 * bundle identifier ({@link ApnsPayloadTag#FILTER}, {@link ApnsPayloadTag#GET_TOKEN}). This class provides those
 * values from the credentials of a session. All methods are static and thread-safe.
 */
public final class ApnsCourierCrypto {
    /**
     * The logger of this class.
     */
    private static final System.Logger LOGGER = System.getLogger(ApnsCourierCrypto.class.getName());

    /**
     * The length in bytes of a login nonce: a version byte, an 8-byte timestamp and 8 random bytes.
     */
    private static final int NONCE_LENGTH = 17;

    /**
     * The prefix of a nonce signature on the wire, which identifies the signature as {@code SHA1withRSA}.
     */
    private static final byte[] NONCE_SIGNATURE_TAG = {0x01, 0x01};

    /**
     * Prevents instantiation.
     */
    private ApnsCourierCrypto() {
    }

    /**
     * Restores the device RSA key pair from its encoded form.
     *
     * @param publicKeyDer  the public key, as a DER-encoded X.509 {@code SubjectPublicKeyInfo}
     * @param privateKeyDer the private key, as a DER-encoded PKCS#8 {@code PrivateKeyInfo}
     * @return the key pair
     * @throws IOException if either encoding is not a valid RSA key
     */
    public static KeyPair restoreKeyPair(byte[] publicKeyDer, byte[] privateKeyDer) throws IOException {
        try {
            var keyFactory = KeyFactory.getInstance("RSA");
            var pub = keyFactory.generatePublic(new X509EncodedKeySpec(publicKeyDer));
            var priv = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privateKeyDer));
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "restored apns keypair");
            return new KeyPair(pub, priv);
        } catch (GeneralSecurityException e) {
            if (LOGGER.isLoggable(Level.ERROR)) LOGGER.log(Level.ERROR, "apns keypair restore failed", e);
            throw new IOException("APNS keypair restore failed", e);
        }
    }

    /**
     * Returns a new login nonce.
     *
     * <p>The nonce is {@value #NONCE_LENGTH} bytes long: a version byte {@code 0x00}, the current time in
     * milliseconds since the epoch as a big-endian {@code long}, and 8 random bytes.
     *
     * @param random the source of the random bytes
     * @return the nonce
     */
    public static byte[] createNonce(SecureRandom random) {
        var nonce = ByteBuffer.allocate(NONCE_LENGTH)
                .putLong(1, System.currentTimeMillis())
                .putLong(9, random.nextLong())
                .array();
        if (LOGGER.isLoggable(Level.TRACE)) LOGGER.log(Level.TRACE, "created connect nonce, bytes={0}", nonce);
        return nonce;
    }

    /**
     * Signs a login nonce with the device private key.
     *
     * <p>The result is the signature field of a {@link ApnsPayloadTag#CONNECT} packet: the bytes {@code 0x01 0x01},
     * which identify the algorithm, followed by the {@code SHA1withRSA} signature of {@code nonce}, which is as long
     * as the RSA modulus. The courier verifies it against the public key of the device certificate.
     *
     * @param keyPair the device key pair; its private key must be an RSA key
     * @param nonce   a nonce returned by {@link #createNonce(SecureRandom)}
     * @return the signature field
     * @throws IllegalStateException if the platform provides no {@code SHA1withRSA} signature or the private key
     *                               cannot sign with it
     */
    public static byte[] signNonce(KeyPair keyPair, byte[] nonce) {
        try {
            var sig = Signature.getInstance("SHA1withRSA");
            sig.initSign(keyPair.getPrivate());
            sig.update(nonce);
            var signatureLength = (((RSAKey) keyPair.getPrivate()).getModulus().bitLength() + 7) / 8;
            var out = new byte[NONCE_SIGNATURE_TAG.length + signatureLength];
            System.arraycopy(NONCE_SIGNATURE_TAG, 0, out, 0, NONCE_SIGNATURE_TAG.length);
            sig.sign(out, NONCE_SIGNATURE_TAG.length, signatureLength);
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "signed connect nonce, bytes={0}", out.length);
            return out;
        } catch (GeneralSecurityException e) {
            if (LOGGER.isLoggable(Level.ERROR)) LOGGER.log(Level.ERROR, "nonce signature failed", e);
            throw new IllegalStateException("nonce signature failed", e);
        }
    }

    /**
     * Returns the DER encoding of a device certificate.
     *
     * <p>The result is the certificate field of a {@link ApnsPayloadTag#CONNECT} packet, which the courier requires in
     * DER form. The input may be the certificate in DER or PEM form, as Apple returns it from activation.
     *
     * @param certificateBytes the certificate, in DER or PEM form
     * @return the DER encoding of the certificate
     * @throws CertificateException if {@code certificateBytes} is not an X.509 certificate
     */
    public static byte[] reencodeDeviceCertificate(byte[] certificateBytes) throws CertificateException {
        try (var in = new ByteArrayInputStream(certificateBytes)) {
            var factory = CertificateFactory.getInstance("X.509");
            var cert = (X509Certificate) factory.generateCertificate(in);
            var encoded = cert.getEncoded();
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "reencoded device certificate, bytes={0}", encoded.length);
            return encoded;
        } catch (IOException e) {
            if (LOGGER.isLoggable(Level.ERROR)) LOGGER.log(Level.ERROR, "device certificate reencode failed", e);
            throw new CertificateException(e);
        }
    }

    /**
     * Returns the SHA-1 digest of the UTF-8 encoding of a string.
     *
     * <p>Applied to a bundle identifier, the result is the topic hash by which the courier addresses that topic.
     *
     * @param value the string
     * @return the 20-byte digest
     * @throws IllegalStateException if the platform provides no SHA-1 digest
     */
    public static byte[] sha1(String value) {
        try {
            var md = MessageDigest.getInstance("SHA-1");
            return md.digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            if (LOGGER.isLoggable(Level.ERROR)) LOGGER.log(Level.ERROR, "sha-1 unavailable", e);
            throw new IllegalStateException("SHA-1 unavailable", e);
        }
    }
}
