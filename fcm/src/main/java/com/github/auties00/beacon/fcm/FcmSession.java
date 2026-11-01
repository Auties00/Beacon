package com.github.auties00.beacon.fcm;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The persistent state of an {@link FcmClient}: the {@link FcmConfig} of the app it registers as, the credentials
 * the registration acquired, and the ids of the messages it received.
 *
 * <p>A session is obtained from {@link #newSession(FcmConfig)} or from {@link FcmClient#getSession()}, and is
 * resumed with {@link FcmClientBuilder#loadSession(FcmSession)}, which keeps the same registration token across
 * process restarts. The generated {@code FcmSessionSpec} codec encodes a whole session, its config included.
 *
 * <p>A session is mutable. The client that owns it fills in the credentials during {@link FcmClient#authenticate()}
 * and, while connected, updates {@link #persistentIds()} from its reader thread; that list is thread-safe, so the
 * session can be encoded at any time.
 *
 * <p>{@code authenticate()} runs a registration step only when the session lacks its result: the check-in when
 * {@link #androidId()} or {@link #securityToken()} is {@code 0}, Firebase Installations (if
 * {@link FcmConfig#useFis()}) and register3 when {@link #fcmToken()} is empty, the former only if
 * {@link #fisAuthToken()} is also empty or about to expire.
 */
@ProtobufMessage(name = "FcmSession")
public final class FcmSession {
    /**
     * The configuration of the app this session registers as.
     */
    @ProtobufProperty(index = 1, type = ProtobufType.MESSAGE)
    FcmConfig config;

    /**
     * The Android device id the check-in server assigned, used as the MCS login username, or {@code 0} before the
     * check-in.
     */
    @ProtobufProperty(index = 2, type = ProtobufType.UINT64)
    long androidId;

    /**
     * The security token the check-in server paired with {@link #androidId}, used as the MCS login password, or
     * {@code 0} before the check-in.
     */
    @ProtobufProperty(index = 3, type = ProtobufType.UINT64)
    long securityToken;

    /**
     * The Firebase Installation id, or the empty string before the Firebase Installations step and for a legacy GCM
     * project.
     */
    @ProtobufProperty(index = 4, type = ProtobufType.STRING)
    String fid;

    /**
     * The Firebase Installations auth token that authorizes register3, or the empty string before the Firebase
     * Installations step.
     *
     * <p>The client runs the Firebase Installations step again when less than 60 seconds remain before
     * {@link #fisExpiresAt}.
     */
    @ProtobufProperty(index = 5, type = ProtobufType.STRING)
    String fisAuthToken;

    /**
     * The Firebase Installations refresh token, or the empty string before the Firebase Installations step.
     *
     * <p>The client stores the token but does not use it: an expired auth token is replaced by running the Firebase
     * Installations step again.
     */
    @ProtobufProperty(index = 6, type = ProtobufType.STRING)
    String fisRefreshToken;

    /**
     * The time {@link #fisAuthToken} expires, in seconds since the epoch, or {@code 0} before the Firebase
     * Installations step.
     */
    @ProtobufProperty(index = 7, type = ProtobufType.UINT64)
    long fisExpiresAt;

    /**
     * The FCM registration token an application server addresses messages to, or the empty string before register3.
     */
    @ProtobufProperty(index = 8, type = ProtobufType.STRING)
    String fcmToken;

    /**
     * The persistent ids of the most recent messages received, oldest first.
     *
     * <p>The client sends them on each MCS login so the server does not deliver those messages again, and keeps only
     * the 50 most recent.
     */
    @ProtobufProperty(index = 9, type = ProtobufType.STRING)
    List<String> persistentIds;

    /**
     * Creates a session with the given values.
     *
     * <p>This constructor is used by the protobuf codec and by {@link #newSession(FcmConfig)}. A {@code null}
     * {@code persistentIds} is replaced by an empty list; any other is copied into a thread-safe list.
     *
     * @param config          the configuration of the app
     * @param androidId       the Android device id, or {@code 0}
     * @param securityToken   the security token, or {@code 0}
     * @param fid             the Firebase Installation id
     * @param fisAuthToken    the Firebase Installations auth token
     * @param fisRefreshToken the Firebase Installations refresh token
     * @param fisExpiresAt    the expiry of the auth token, in seconds since the epoch
     * @param fcmToken        the FCM registration token
     * @param persistentIds   the persistent ids of the most recent messages, or {@code null}
     */
    FcmSession(FcmConfig config, long androidId, long securityToken, String fid,
               String fisAuthToken, String fisRefreshToken, long fisExpiresAt,
               String fcmToken, List<String> persistentIds) {
        this.config = config;
        this.androidId = androidId;
        this.securityToken = securityToken;
        this.fid = fid;
        this.fisAuthToken = fisAuthToken;
        this.fisRefreshToken = fisRefreshToken;
        this.fisExpiresAt = fisExpiresAt;
        this.fcmToken = fcmToken;
        this.persistentIds = persistentIds == null ? new CopyOnWriteArrayList<>() : new CopyOnWriteArrayList<>(persistentIds);
    }

    /**
     * Returns a new session for the app described by {@code config}, before any registration step.
     *
     * <p>The ids and the expiry of the returned session are {@code 0}, its tokens the empty string, and its
     * persistent-id list empty and mutable.
     *
     * @param config the configuration of the app
     * @return a new session
     */
    public static FcmSession newSession(FcmConfig config) {
        return new FcmSession(config, 0L, 0L, "", "", "", 0L, "", null);
    }

    /**
     * {@return the configuration of the app this session registers as}
     */
    public FcmConfig config() {
        return config;
    }

    /**
     * {@return the Android device id the check-in server assigned, or {@code 0} before the check-in}
     */
    public long androidId() {
        return androidId;
    }

    /**
     * {@return the security token the check-in server paired with the Android id, or {@code 0} before the check-in}
     */
    public long securityToken() {
        return securityToken;
    }

    /**
     * {@return the Firebase Installation id, or the empty string before the Firebase Installations step}
     */
    public String fid() {
        return fid;
    }

    /**
     * {@return the Firebase Installations auth token, or the empty string before the Firebase Installations step}
     */
    public String fisAuthToken() {
        return fisAuthToken;
    }

    /**
     * {@return the Firebase Installations refresh token, or the empty string before the Firebase Installations step}
     */
    public String fisRefreshToken() {
        return fisRefreshToken;
    }

    /**
     * {@return the time the Firebase Installations auth token expires, in seconds since the epoch, or {@code 0}
     * before the Firebase Installations step}
     */
    public long fisExpiresAt() {
        return fisExpiresAt;
    }

    /**
     * {@return the FCM registration token, or the empty string before register3}
     */
    public String fcmToken() {
        return fcmToken;
    }

    /**
     * Returns the persistent ids of the most recent messages received, oldest first.
     *
     * <p>The returned list is the session's own thread-safe list, not a copy. While the owning client is connected,
     * its reader thread adds the ids of received messages and removes those a login acknowledged; iterating the list
     * sees a consistent snapshot.
     *
     * @return the persistent ids
     */
    public List<String> persistentIds() {
        return persistentIds;
    }

    /**
     * Sets the Android device id the check-in server assigned.
     *
     * @param androidId the Android device id
     */
    public void setAndroidId(long androidId) {
        this.androidId = androidId;
    }

    /**
     * Sets the security token the check-in server paired with the Android id.
     *
     * @param securityToken the security token
     */
    public void setSecurityToken(long securityToken) {
        this.securityToken = securityToken;
    }

    /**
     * Sets the Firebase Installation id.
     *
     * @param fid the Firebase Installation id
     */
    public void setFid(String fid) {
        this.fid = fid;
    }

    /**
     * Sets the Firebase Installations auth token.
     *
     * @param fisAuthToken the Firebase Installations auth token
     */
    public void setFisAuthToken(String fisAuthToken) {
        this.fisAuthToken = fisAuthToken;
    }

    /**
     * Sets the Firebase Installations refresh token.
     *
     * @param fisRefreshToken the Firebase Installations refresh token
     */
    public void setFisRefreshToken(String fisRefreshToken) {
        this.fisRefreshToken = fisRefreshToken;
    }

    /**
     * Sets the time the Firebase Installations auth token expires.
     *
     * @param fisExpiresAt the expiry, in seconds since the epoch
     */
    public void setFisExpiresAt(long fisExpiresAt) {
        this.fisExpiresAt = fisExpiresAt;
    }

    /**
     * Sets the FCM registration token.
     *
     * @param fcmToken the FCM registration token
     */
    public void setFcmToken(String fcmToken) {
        this.fcmToken = fcmToken;
    }
}
