/**
 * Provides the notification dispatch shared by the vendor push clients.
 *
 * <p>This package is internal plumbing for the vendor modules: it is exported only to
 * {@code com.github.auties00.beacon.fcm} and {@code com.github.auties00.beacon.apns}, and is not part of the public
 * API. Its one type, {@link com.github.auties00.beacon.dispatch.PushNotificationHub}, retains the most recent
 * notifications a client received and hands each new one to the client's
 * {@linkplain com.github.auties00.beacon.PushListener listeners} and waiters, implementing the delivery contract
 * of {@link com.github.auties00.beacon.PushClient}.
 */
package com.github.auties00.beacon.dispatch;
