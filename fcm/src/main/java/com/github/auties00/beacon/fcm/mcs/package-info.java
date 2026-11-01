/**
 * Provides the wire models of MCS (Mobile Connection Server), the protocol of the long-lived connection to
 * {@code mtalk.google.com} on which an Android device receives its FCM messages.
 *
 * <p>The device opens the connection with an {@link com.github.auties00.beacon.fcm.mcs.FcmMcsLoginRequest}, which
 * the server answers with an {@link com.github.auties00.beacon.fcm.mcs.FcmMcsLoginResponse}. The server then
 * delivers each message as an {@link com.github.auties00.beacon.fcm.mcs.FcmMcsDataMessageStanza}. Either side keeps
 * the connection alive with an {@link com.github.auties00.beacon.fcm.mcs.FcmMcsHeartbeatPing}, answered by an
 * {@link com.github.auties00.beacon.fcm.mcs.FcmMcsHeartbeatAck}, and the device acknowledges the frames it read with
 * an {@link com.github.auties00.beacon.fcm.mcs.FcmMcsIqStanza}.
 *
 * <p>Each message travels in a frame made of a one-byte tag naming its type, a varint length and the encoded
 * message; the tag is not part of the models. The models are protobuf messages whose field numbers follow
 * Chromium's {@code mcs.proto}; each models only the fields this module sends or reads. This package is not
 * exported.
 */
package com.github.auties00.beacon.fcm.mcs;
