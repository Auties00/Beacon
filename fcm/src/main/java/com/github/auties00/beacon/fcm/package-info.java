/**
 * Provides a Firebase Cloud Messaging push client that registers as an Android app and receives the data messages
 * sent to that app.
 *
 * <p>An {@link com.github.auties00.beacon.fcm.FcmClient} is built with an
 * {@link com.github.auties00.beacon.fcm.FcmClientBuilder}, either for a new registration described by an
 * {@link com.github.auties00.beacon.fcm.FcmConfig} or to resume a saved
 * {@link com.github.auties00.beacon.fcm.FcmSession}. Each message it receives is delivered as an
 * {@link com.github.auties00.beacon.fcm.FcmNotification}.
 *
 * <p>The client keeps no state outside its {@code FcmSession}. An application that wants to keep its registration
 * token across restarts persists the session, for example as the bytes of the generated {@code FcmSessionSpec}
 * codec, and resumes it on the next run.
 */
package com.github.auties00.beacon.fcm;
