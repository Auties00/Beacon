/**
 * Provides the implementation of the {@link com.github.auties00.beacon.fcm.FcmClient} interface.
 *
 * <p>{@link com.github.auties00.beacon.fcm.client.McsFcmClient} is the client the public builder creates. It
 * registers its session through {@link com.github.auties00.beacon.fcm.client.FcmRegistration}, which runs the
 * Android registration handshake (check-in, Firebase Installations and register3) over HTTPS, and then receives data
 * messages through {@link com.github.auties00.beacon.fcm.client.FcmMcsConnection}, which keeps a TLS connection to
 * the MCS gateway {@code mtalk.google.com:5228} open, logging in, sending heartbeats and stream acks, and
 * reconnecting after every failure.
 *
 * <p>The registration handshake runs on the thread that calls {@code authenticate()}. Each started client has one
 * reader thread, which reads the MCS stream and on which every listener is invoked, and one heartbeat thread per
 * connection; both are created by the {@link java.util.concurrent.ThreadFactory} passed to the builder, which by
 * default creates virtual threads. Every HTTP request goes through the client created by the builder's
 * {@link com.github.auties00.beacon.http.HttpClientFactory}, and every MCS socket is opened through its
 * {@link com.github.auties00.beacon.socket.SocketClientFactory}.
 *
 * <p>This package is not exported by its module; applications use the client only through {@code FcmClient}.
 */
package com.github.auties00.beacon.fcm.client;
