/**
 * Provides a client of the Apple Push Notification service (APNs) that receives notifications as an Apple device.
 *
 * <p>An {@link com.github.auties00.beacon.apns.ApnsClient} is created by the
 * {@link com.github.auties00.beacon.apns.ApnsClientBuilder} returned by
 * {@link com.github.auties00.beacon.apns.ApnsClient#builder()}, either for a new device subscribed to the topics of
 * an {@link com.github.auties00.beacon.apns.ApnsConfig} or for a device saved as an
 * {@link com.github.auties00.beacon.apns.ApnsSession}. Once authenticated, it delivers each notification addressed
 * to one of its topics as an {@link com.github.auties00.beacon.apns.ApnsNotification}.
 *
 * <p>Unless otherwise noted, passing a {@code null} argument to a constructor or method of a class or interface in
 * this package causes a {@link java.lang.NullPointerException} to be thrown.
 */
package com.github.auties00.beacon.apns;
