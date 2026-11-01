package com.github.auties00.beacon.fcm;

import it.auties.protobuf.annotation.ProtobufMessage;
import it.auties.protobuf.annotation.ProtobufProperty;
import it.auties.protobuf.model.ProtobufType;

import java.util.Objects;

/**
 * The Firebase configuration of the Android app an {@link FcmClient} registers as.
 *
 * <p>A config holds the values an app's {@code google-services.json} carries (project id, app id, API key and sender
 * id) together with the app's package name and the SHA-1 fingerprint of its signing certificate. Firebase delivers to
 * the resulting registration token only the messages addressed to that app. A config is created with
 * {@link #of(String, String, String, String, String, String)}:
 *
 * {@snippet :
 *   var config = FcmConfig.of(
 *           "my-project",                                   // project_info.project_id
 *           "1:123456789012:android:0123456789abcdef",      // client_info.mobilesdk_app_id
 *           "AIzaSy...",                                    // api_key.current_key
 *           "123456789012",                                 // project_info.project_number
 *           "com.example.app",                              // the package name
 *           "0123456789abcdef0123456789abcdef01234567");    // SHA-1 of the signing certificate
 * }
 *
 * <p>An {@link FcmSession} contains the config it was created with, so a saved session carries its configuration and
 * a client resumed through {@link FcmClientBuilder#loadSession(FcmSession)} needs no separate config.
 *
 * <p>Instances are immutable.
 */
@ProtobufMessage(name = "FcmConfig")
public final class FcmConfig {
    /**
     * The Firebase project id, which names the project in the Firebase Installations endpoint URL.
     */
    @ProtobufProperty(index = 1, type = ProtobufType.STRING)
    String projectId;

    /**
     * The Firebase app id of the Android app, sent to Firebase Installations and as the {@code X-gmp_app_id} field
     * of register3.
     */
    @ProtobufProperty(index = 2, type = ProtobufType.STRING)
    String appId;

    /**
     * The Firebase API key, which authorizes the Firebase Installations request.
     */
    @ProtobufProperty(index = 3, type = ProtobufType.STRING)
    String apiKey;

    /**
     * The GCM sender id, also called the Firebase project number, which register3 registers the token for.
     */
    @ProtobufProperty(index = 4, type = ProtobufType.STRING)
    String senderId;

    /**
     * The package name of the Android app.
     */
    @ProtobufProperty(index = 5, type = ProtobufType.STRING)
    String packageName;

    /**
     * The hex-encoded SHA-1 fingerprint of the app's signing certificate, with or without colons and in either case.
     */
    @ProtobufProperty(index = 6, type = ProtobufType.STRING)
    String certSha1;

    /**
     * Whether registration runs the Firebase Installations step before register3.
     *
     * <p>Projects created on Firebase require the step; only a legacy GCM project, registered against the bare GCM
     * endpoint, does without it.
     */
    @ProtobufProperty(index = 7, type = ProtobufType.BOOL)
    boolean useFis;

    /**
     * Creates a config with the given values, without validating them.
     *
     * <p>This constructor is used by the protobuf codec; callers use the {@code of} factories, which validate.
     *
     * @param projectId   the Firebase project id
     * @param appId       the Firebase app id
     * @param apiKey      the Firebase API key
     * @param senderId    the GCM sender id
     * @param packageName the Android package name
     * @param certSha1    the hex-encoded SHA-1 fingerprint of the signing certificate
     * @param useFis      whether registration runs the Firebase Installations step
     */
    FcmConfig(String projectId, String appId, String apiKey, String senderId,
              String packageName, String certSha1, boolean useFis) {
        this.projectId = projectId;
        this.appId = appId;
        this.apiKey = apiKey;
        this.senderId = senderId;
        this.packageName = packageName;
        this.certSha1 = certSha1;
        this.useFis = useFis;
    }

    /**
     * Returns the config of a Firebase project whose registration runs the Firebase Installations step.
     *
     * <p>This method is equivalent to {@link #of(String, String, String, String, String, String, boolean)} with
     * {@code useFis} set to {@code true}.
     *
     * @param projectId   the Firebase project id
     * @param appId       the Firebase app id of the Android app
     * @param apiKey      the Firebase API key
     * @param senderId    the GCM sender id, also called the project number
     * @param packageName the Android package name
     * @param certSha1    the hex-encoded SHA-1 fingerprint of the app's signing certificate, with or without colons
     * @return a new config
     * @throws NullPointerException     if any argument is {@code null}
     * @throws IllegalArgumentException if any argument is blank
     */
    public static FcmConfig of(String projectId, String appId, String apiKey, String senderId,
                               String packageName, String certSha1) {
        return of(projectId, appId, apiKey, senderId, packageName, certSha1, true);
    }

    /**
     * Returns the config of a Firebase project, choosing whether its registration runs the Firebase Installations
     * step.
     *
     * @param projectId   the Firebase project id
     * @param appId       the Firebase app id of the Android app
     * @param apiKey      the Firebase API key
     * @param senderId    the GCM sender id, also called the project number
     * @param packageName the Android package name
     * @param certSha1    the hex-encoded SHA-1 fingerprint of the app's signing certificate, with or without colons
     * @param useFis      {@code true} to run the Firebase Installations step, {@code false} only for a legacy GCM
     *                    project
     * @return a new config
     * @throws NullPointerException     if any argument is {@code null}
     * @throws IllegalArgumentException if any argument is blank
     */
    public static FcmConfig of(String projectId, String appId, String apiKey, String senderId,
                               String packageName, String certSha1, boolean useFis) {
        return new FcmConfig(requireText(projectId, "projectId"), requireText(appId, "appId"),
                requireText(apiKey, "apiKey"), requireText(senderId, "senderId"),
                requireText(packageName, "packageName"), requireText(certSha1, "certSha1"), useFis);
    }

    /**
     * Checks that {@code value} is neither {@code null} nor blank.
     *
     * @param value the argument to check
     * @param name  the name of the argument, used in the exception message
     * @return {@code value}
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is blank
     */
    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " cannot be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " cannot be blank");
        }
        return value;
    }

    /**
     * {@return the Firebase project id}
     */
    public String projectId() {
        return projectId;
    }

    /**
     * {@return the Firebase app id of the Android app}
     */
    public String appId() {
        return appId;
    }

    /**
     * {@return the Firebase API key}
     */
    public String apiKey() {
        return apiKey;
    }

    /**
     * {@return the GCM sender id, also called the Firebase project number}
     */
    public String senderId() {
        return senderId;
    }

    /**
     * {@return the package name of the Android app}
     */
    public String packageName() {
        return packageName;
    }

    /**
     * {@return the hex-encoded SHA-1 fingerprint of the app's signing certificate, as given}
     */
    public String certSha1() {
        return certSha1;
    }

    /**
     * {@return {@code true} if registration runs the Firebase Installations step before register3}
     */
    public boolean useFis() {
        return useFis;
    }
}
