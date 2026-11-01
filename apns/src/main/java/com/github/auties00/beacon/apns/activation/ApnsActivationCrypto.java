package com.github.auties00.beacon.apns.activation;


import javax.security.auth.x500.X500Principal;
import java.lang.System.Logger.Level;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.RSAPrivateCrtKeySpec;
import java.util.Base64;
import java.util.UUID;

/**
 * The cryptographic operations of a device activation.
 *
 * <p>An activation request to {@code albert.apple.com} carries a PKCS#10 certificate request for a new device RSA key
 * pair, inside an activation property list signed with the FairPlay private key. This class generates the key pair
 * ({@link #newRsaKeyPair()}), the certificate request ({@link #generateCsr(KeyPair)}) and the FairPlay signature
 * ({@link #signActivationInfo(byte[])}). The cryptographic operations of the courier connection are in
 * {@link com.github.auties00.beacon.apns.courier.ApnsCourierCrypto}. All methods are static and thread-safe.
 */
public final class ApnsActivationCrypto {
    /**
     * The logger of this class.
     *
     * <p>It is declared before {@link #FAIRPLAY_PRIVATE_KEY}, whose initializer may log through it.
     */
    private static final System.Logger LOGGER = System.getLogger(ApnsActivationCrypto.class.getName());

    /**
     * The modulus {@code n} of the FairPlay private key, a 1024-bit value.
     */
    private static final BigInteger FAIRPLAY_PRIVATE_KEY_MODULUS = new BigInteger(new byte[]{0, -73, 4, -86, -53, 60, -128, 90, 110, 26, 107, -5, -124, -81, -71, 1, -25, 108, 93, 44, -78, -92, 72, 67, -82, -1, -43, -76, -33, 2, -75, 110, 80, 94, -87, -10, -57, 92, -65, -67, 13, -6, -65, 50, 23, 23, -84, 14, 106, 83, -104, -88, -83, 44, -3, 58, -77, 50, -115, 0, -19, 100, -28, -107, 100, -9, -13, -11, 122, 60, -12, -16, 19, 30, -11, -32, 27, -30, 59, -128, -123, 85, -99, 124, 2, 50, 104, -98, -20, 24, 88, -34, 72, -67, 53, -26, 96, 47, -81, 20, -59, 112, -29, 53, -48, 95, -22, 74, 80, 17, 6, 39, 28, -60, 120, -49, 94, -37, -106, 86, -67, 31, 44, 106, -31, 51, -17, -64, 49});

    /**
     * The public exponent {@code e} of the FairPlay private key, 65537.
     */
    private static final BigInteger FAIRPLAY_PRIVATE_KEY_PUBLIC_EXPONENT = new BigInteger(new byte[]{1, 0, 1});

    /**
     * The private exponent {@code d} of the FairPlay private key.
     */
    private static final BigInteger FAIRPLAY_PRIVATE_KEY_PRIVATE_EXPONENT = new BigInteger(new byte[]{8, 101, -73, 108, 113, -49, 53, -42, -3, 113, 92, -19, -2, -98, 15, 127, 77, -46, -116, -99, 121, -70, 51, 24, -47, 118, 61, -63, 73, -65, -121, 91, 58, -84, -77, -68, -5, -3, 116, 48, 51, 4, 24, -55, 68, 117, -55, -121, -119, 100, 100, -64, -27, 98, -115, 17, -15, -52, -44, 113, 16, 3, 8, -13, -80, 43, -70, -121, -31, -115, -41, 91, 53, 82, -19, -22, -102, 86, -38, 114, -62, 43, -73, 4, 13, 2, 69, 106, 20, -42, -12, 100, 5, -50, -107, 81, 65, 117, -33, -58, -66, 28, -77, 85, -9, -110, -21, 101, 7, -85, -104, -39, 81, -91, -73, 20, 5, 98, -56, -7, 118, 59, -5, 15, -32, 59, -40, 13});

    /**
     * The prime factor {@code p} of the modulus of the FairPlay private key.
     */
    private static final BigInteger FAIRPLAY_PRIVATE_KEY_PRIME_P = new BigInteger(new byte[]{0, -39, -113, 84, 70, 119, 22, -34, 58, -114, 23, -49, 23, -64, -22, 126, 54, 26, -106, 90, -67, 57, 76, -35, 12, -58, 22, -128, 73, -128, 42, -86, 86, -19, 73, 64, -20, -24, -96, 3, 17, 79, -29, 79, 126, 10, 4, -13, -21, -84, 33, 85, 65, -32, -118, 52, 108, 37, 19, 88, -70, 100, 19, 43, 83});

    /**
     * The prime factor {@code q} of the modulus of the FairPlay private key.
     */
    private static final BigInteger FAIRPLAY_PRIVATE_KEY_PRIME_Q = new BigInteger(new byte[]{0, -41, 90, -13, 34, -111, -120, -124, 89, 15, -76, -41, 63, -33, 119, -17, 4, 88, 48, 81, -69, 35, 78, -51, 85, -28, 110, -77, -26, 92, -65, 94, 113, -67, 16, -41, -53, 110, 88, 4, -95, -78, -26, 74, 108, -9, -118, -69, -63, 69, 96, 3, -117, 5, 49, -25, 54, 58, 20, -33, -61, -102, -40, -71, -21});

    /**
     * The CRT exponent {@code d mod (p - 1)} of the FairPlay private key.
     */
    private static final BigInteger FAIRPLAY_PRIVATE_KEY_PRIME_EXPONENT_P = new BigInteger(new byte[]{118, 36, -100, 106, 75, -97, 114, 124, -81, -49, 4, 25, -19, 28, 41, -1, -83, 126, 122, -74, 9, 24, -47, 109, 111, 96, -90, -73, -61, 78, -24, 3, -98, -123, -54, 41, 28, -58, 80, 4, 37, -78, -43, -25, 38, -1, -69, -119, -2, -122, 119, 106, -9, -55, 117, 96, 72, -35, -15, -81, -2, 74, 94, -101});

    /**
     * The CRT exponent {@code d mod (q - 1)} of the FairPlay private key.
     */
    private static final BigInteger FAIRPLAY_PRIVATE_KEY_PRIME_EXPONENT_Q = new BigInteger(new byte[]{24, -59, -14, -96, 48, 99, -90, -19, -29, -37, -90, -61, 71, 62, -79, -75, 43, 59, -21, -70, -2, 85, -53, 83, 45, 34, -6, -8, -18, 4, 105, -91, -27, -36, -15, 38, 10, -68, 127, 83, -26, -109, -115, 78, 57, -81, -80, -25, -117, -58, 126, -63, -40, 72, 36, 83, -35, -100, -105, 29, 22, 76, 6, 31});

    /**
     * The CRT coefficient {@code q^-1 mod p} of the FairPlay private key.
     */
    private static final BigInteger FAIRPLAY_PRIVATE_KEY_CRT_EXPONENT = new BigInteger(new byte[]{61, 15, -80, 86, -92, 99, 115, -120, 119, 31, 11, -68, 35, -87, 101, -109, -36, 33, -92, -81, 78, -17, 65, 75, -93, 81, 76, 85, -42, -78, -76, 73, 76, -54, -84, -48, -37, -3, 57, 124, -58, -5, 23, -84, -102, 90, 27, -66, 67, 97, -122, 94, -9, 101, 81, 24, -128, -34, -42, 52, 10, -57, -52, -45});

    /**
     * The object identifier of {@code sha256WithRSAEncryption} (RFC 8017 appendix C), the signature algorithm of
     * the certificate request.
     */
    private static final String SHA256_WITH_RSA_OID = "1.2.840.113549.1.1.11";

    /**
     * The line separator of the PEM encoding of the certificate request.
     */
    private static final byte[] PEM_LINE_SEPARATOR = {'\n'};

    /**
     * The PEM header line of a PKCS#10 certificate request (RFC 7468 section 7), with its line separator.
     */
    private static final byte[] CSR_PEM_HEADER = "-----BEGIN CERTIFICATE REQUEST-----\n".getBytes(StandardCharsets.US_ASCII);

    /**
     * The PEM footer line of a PKCS#10 certificate request (RFC 7468 section 7), with a line separator before and
     * after it.
     */
    private static final byte[] CSR_PEM_FOOTER = "\n-----END CERTIFICATE REQUEST-----\n".getBytes(StandardCharsets.US_ASCII);

    /**
     * The number of base64 characters per line of the PEM encoding of the certificate request, the 64 that
     * RFC 7468 section 2 requires of generators.
     */
    private static final int CSR_LINE_BLOCK = 64;

    /**
     * The size in bits of the modulus of the device RSA key.
     */
    private static final int RSA_KEY_SIZE = 2048;

    /**
     * The FairPlay private key.
     *
     * @implNote This is a fixed, publicly known RSA key extracted from Apple software. {@code albert.apple.com}
     * verifies the signature of an activation property list with the corresponding public key, so only a signature by
     * this key is accepted.
     */
    private static final PrivateKey FAIRPLAY_PRIVATE_KEY = loadFairplayPrivateKey();


    /**
     * Returns the FairPlay private key built from its CRT components.
     *
     * @return the FairPlay private key
     * @throws IllegalStateException if the platform provides no RSA key factory
     */
    private static PrivateKey loadFairplayPrivateKey() {
        try {
            var spec = new RSAPrivateCrtKeySpec(
                    FAIRPLAY_PRIVATE_KEY_MODULUS,
                    FAIRPLAY_PRIVATE_KEY_PUBLIC_EXPONENT,
                    FAIRPLAY_PRIVATE_KEY_PRIVATE_EXPONENT,
                    FAIRPLAY_PRIVATE_KEY_PRIME_P,
                    FAIRPLAY_PRIVATE_KEY_PRIME_Q,
                    FAIRPLAY_PRIVATE_KEY_PRIME_EXPONENT_P,
                    FAIRPLAY_PRIVATE_KEY_PRIME_EXPONENT_Q,
                    FAIRPLAY_PRIVATE_KEY_CRT_EXPONENT);
            return KeyFactory.getInstance("RSA")
                    .generatePrivate(spec);
        } catch (GeneralSecurityException e) {
            if (LOGGER.isLoggable(Level.ERROR)) LOGGER.log(Level.ERROR, "fairplay private key load failed", e);
            throw new IllegalStateException("FairPlay private key load failed", e);
        }
    }

    /**
     * Prevents instantiation.
     *
     * @throws AssertionError always
     */
    private ApnsActivationCrypto() {
        throw new AssertionError();
    }

    /**
     * Returns a new device RSA key pair.
     *
     * <p>The modulus is {@value #RSA_KEY_SIZE} bits long. The public key is the subject of the certificate request
     * of an activation, and the private key later signs the courier login nonce.
     *
     * @return a new {@value #RSA_KEY_SIZE}-bit RSA key pair
     * @throws IllegalStateException if the platform provides no RSA key pair generator
     */
    public static KeyPair newRsaKeyPair() {
        try {
            var gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(RSA_KEY_SIZE);
            var pair = gen.generateKeyPair();
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "generated device rsa keypair, bits={0}", RSA_KEY_SIZE);
            return pair;
        } catch (GeneralSecurityException e) {
            if (LOGGER.isLoggable(Level.ERROR)) LOGGER.log(Level.ERROR, "rsa generator unavailable", e);
            throw new IllegalStateException("RSA generator unavailable", e);
        }
    }

    /**
     * Returns a PKCS#10 certificate request for a device key pair, in PEM form.
     *
     * <p>The request (RFC 2986 section 4) has version {@code 0}, the subject
     * {@code C=US, ST=CA, L=Cupertino, O=Apple Inc., OU=iPhone, CN=<uuid>} with a random {@link UUID} as common name,
     * the public key of {@code keyPair}, no attributes, and a {@code sha256WithRSAEncryption} signature by the private
     * key of {@code keyPair}. The PEM form (RFC 7468 section 7) has the {@code CERTIFICATE REQUEST} label, lines of
     * {@value #CSR_LINE_BLOCK} base64 characters and {@code LF} line separators.
     *
     * @param keyPair the device key pair
     * @return the ASCII bytes of the PEM-encoded certificate request
     * @throws IllegalStateException if the platform provides no {@code SHA256withRSA} signature or the private key
     *                              cannot sign with it
     */
    public static byte[] generateCsr(KeyPair keyPair) {
        try {
            var subject = new X500Principal(
                    "C=US,ST=CA,L=Cupertino,O=Apple Inc.,OU=iPhone,CN=" + UUID.randomUUID());
            var requestInfo = Der.sequence()
                    .add(Der.integer(BigInteger.ZERO))
                    .add(Der.raw(subject.getEncoded()))
                    .add(Der.raw(keyPair.getPublic().getEncoded()))
                    .add(Der.contextSpecific(0))
                    .encode();
            var signature = signSha256(keyPair.getPrivate(), requestInfo);
            var certificationRequest = Der.sequence()
                    .add(Der.raw(requestInfo))
                    .add(Der.sequence()
                            .add(Der.oid(SHA256_WITH_RSA_OID))
                            .add(Der.nullValue())
                            .build())
                    .add(Der.bitString(signature))
                    .encode();
            var pem = wrapAsPem(certificationRequest);
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "generated activation csr, bytes={0}", pem.length);
            return pem;
        } catch (GeneralSecurityException e) {
            if (LOGGER.isLoggable(Level.ERROR)) LOGGER.log(Level.ERROR, "csr generation failed", e);
            throw new IllegalStateException("CSR generation failed", e);
        }
    }

    /**
     * Signs an activation property list with the FairPlay private key.
     *
     * <p>The result is the {@code SHA1withRSA} signature of {@code activationInfoXml}, the {@code FairPlaySignature}
     * of an activation request.
     *
     * @param activationInfoXml the encoded activation property list
     * @return the signature, 128 bytes long
     * @throws IllegalStateException if the platform provides no {@code SHA1withRSA} signature
     */
    public static byte[] signActivationInfo(byte[] activationInfoXml) {
        try {
            var sig = Signature.getInstance("SHA1withRSA");
            sig.initSign(FAIRPLAY_PRIVATE_KEY);
            sig.update(activationInfoXml);
            var signature = sig.sign();
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "signed activation info, bytes={0}", signature.length);
            return signature;
        } catch (GeneralSecurityException e) {
            if (LOGGER.isLoggable(Level.ERROR)) LOGGER.log(Level.ERROR, "fairplay signature failed", e);
            throw new IllegalStateException("FairPlay signature failed", e);
        }
    }

    /**
     * Returns the {@code SHA256withRSA} signature of some bytes.
     *
     * @param key  the RSA private key
     * @param data the signed bytes
     * @return the signature
     * @throws GeneralSecurityException if the platform provides no {@code SHA256withRSA} signature or {@code key}
     *                                  cannot sign with it
     */
    private static byte[] signSha256(PrivateKey key, byte[] data) throws GeneralSecurityException {
        var sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(key);
        sig.update(data);
        return sig.sign();
    }

    /**
     * Returns the PEM encoding of a DER-encoded PKCS#10 certificate request.
     *
     * @param der the DER encoding of the certificate request
     * @return the ASCII bytes of the PEM encoding
     */
    private static byte[] wrapAsPem(byte[] der) {
        var body = Base64.getMimeEncoder(CSR_LINE_BLOCK, PEM_LINE_SEPARATOR).encode(der);
        var pem = new byte[CSR_PEM_HEADER.length + body.length + CSR_PEM_FOOTER.length];
        System.arraycopy(CSR_PEM_HEADER, 0, pem, 0, CSR_PEM_HEADER.length);
        System.arraycopy(body, 0, pem, CSR_PEM_HEADER.length, body.length);
        System.arraycopy(CSR_PEM_FOOTER, 0, pem, CSR_PEM_HEADER.length + body.length, CSR_PEM_FOOTER.length);
        return pem;
    }
}
