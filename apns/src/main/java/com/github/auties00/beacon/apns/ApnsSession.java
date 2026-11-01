package com.github.auties00.beacon.apns;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

/**
 * The persistable state of an {@link ApnsClient}: its {@link ApnsConfig} and the credentials of the device it
 * activated with Apple.
 *
 * <p>The credentials are the device RSA key pair and the device certificate Apple issued for its public key. A
 * session obtained from {@link ApnsClient#getSession()} and passed to {@link ApnsClientBuilder#loadSession(ApnsSession)}
 * on a later run resumes the same device without activating it again. A session whose credentials are empty has not
 * been activated yet. The authentication token the courier issues on each connection is not part of a session.
 *
 * <p>The generated {@link ApnsSessionSpec} encodes a session to its protobuf bytes and decodes it back. Sessions are
 * not modified once created: activation produces a new session.
 *
 * @apiNote A session contains the device private key and should be stored as a secret.
 */
@ProtobufMessage(name = "ApnsSession")
public final class ApnsSession {
    /**
     * The topics the device subscribes to.
     */
    @ProtobufProperty(index = 1, type = ProtobufType.MESSAGE)
    ApnsConfig config;

    /**
     * The device RSA private key, as a DER-encoded PKCS#8 {@code PrivateKeyInfo}, or an empty array before
     * activation.
     */
    @ProtobufProperty(index = 2, type = ProtobufType.BYTES)
    byte[] privateKeyDer;

    /**
     * The device RSA public key, as a DER-encoded X.509 {@code SubjectPublicKeyInfo}, or an empty array before
     * activation.
     */
    @ProtobufProperty(index = 3, type = ProtobufType.BYTES)
    byte[] publicKeyDer;

    /**
     * The device certificate Apple issued for {@link #publicKeyDer}, in the PEM or DER form Apple returned it in,
     * or an empty array before activation.
     */
    @ProtobufProperty(index = 4, type = ProtobufType.BYTES)
    byte[] deviceCertificate;

    /**
     * Creates a session from a config and the device credentials.
     *
     * <p>This constructor is the one the generated {@link ApnsSessionBuilder} and the protobuf decoder use. A
     * {@code null} credential is stored as an empty array. The arrays are not copied.
     *
     * @param config            the topics the device subscribes to
     * @param privateKeyDer     the DER-encoded PKCS#8 private key, or {@code null}
     * @param publicKeyDer      the DER-encoded X.509 public key, or {@code null}
     * @param deviceCertificate the PEM or DER device certificate, or {@code null}
     */
    ApnsSession(ApnsConfig config, byte[] privateKeyDer, byte[] publicKeyDer, byte[] deviceCertificate) {
        this.config = config;
        this.privateKeyDer = privateKeyDer == null ? new byte[0] : privateKeyDer;
        this.publicKeyDer = publicKeyDer == null ? new byte[0] : publicKeyDer;
        this.deviceCertificate = deviceCertificate == null ? new byte[0] : deviceCertificate;
    }

    /**
     * {@return the topics the device subscribes to}
     */
    public ApnsConfig config() {
        return config;
    }

    /**
     * Returns the device RSA private key, as a DER-encoded PKCS#8 {@code PrivateKeyInfo}.
     *
     * <p>The returned array is not a copy and must not be modified.
     *
     * @return the private key, or an empty array if the device has not been activated
     */
    public byte[] privateKeyDer() {
        return privateKeyDer;
    }

    /**
     * Returns the device RSA public key, as a DER-encoded X.509 {@code SubjectPublicKeyInfo}.
     *
     * <p>The returned array is not a copy and must not be modified.
     *
     * @return the public key, or an empty array if the device has not been activated
     */
    public byte[] publicKeyDer() {
        return publicKeyDer;
    }

    /**
     * Returns the device certificate Apple issued for the device public key, in the PEM or DER form Apple returned it
     * in.
     *
     * <p>The returned array is not a copy and must not be modified.
     *
     * @return the device certificate, or an empty array if the device has not been activated
     */
    public byte[] deviceCertificate() {
        return deviceCertificate;
    }
}
