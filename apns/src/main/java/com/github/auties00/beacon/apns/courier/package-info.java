/**
 * Provides the wire model of the APNs courier protocol, the TLS protocol ({@code apns-security-v3}) on which a
 * device logs in, subscribes to topics and receives notifications.
 *
 * <p>An {@link com.github.auties00.beacon.apns.courier.ApnsBag} names the courier hosts,
 * {@link com.github.auties00.beacon.apns.courier.ApnsPayloadTag} enumerates the packet types and
 * {@link com.github.auties00.beacon.apns.courier.ApnsPacket} is a received packet.
 * {@link com.github.auties00.beacon.apns.courier.ApnsCourierCrypto} computes the login signature and the topic
 * hashes.
 *
 * <p>This package is not exported; it is used by the client implementation of this module.
 */
package com.github.auties00.beacon.apns.courier;
