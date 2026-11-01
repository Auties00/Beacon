/**
 * Provides the wire models of the Android check-in protocol, the first step of an FCM registration.
 *
 * <p>A device sends an {@link com.github.auties00.beacon.fcm.checkin.FcmCheckinRequest} describing itself to
 * {@code android.clients.google.com/checkin}, and the server answers with an
 * {@link com.github.auties00.beacon.fcm.checkin.FcmCheckinResponse} holding the Android id and security token it
 * assigned to the device.
 *
 * <p>The models are protobuf messages whose field numbers follow Android's {@code checkin.proto}; each models only
 * the fields this module sends or reads. This package is not exported.
 */
package com.github.auties00.beacon.fcm.checkin;
