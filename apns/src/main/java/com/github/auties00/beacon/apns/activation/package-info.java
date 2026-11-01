/**
 * Provides the device activation, by which Apple issues a device certificate to a new device.
 *
 * <p>An activation request to {@code albert.apple.com} carries a certificate request for a new device RSA key pair
 * inside a property list signed with the FairPlay key; the answer carries the device certificate the courier later
 * accepts as the device's login credential.
 * {@link com.github.auties00.beacon.apns.activation.ApnsActivationCrypto} generates the key pair, the certificate
 * request and the signature, and {@link com.github.auties00.beacon.apns.activation.ApnsActivationInfo} is the parsed
 * answer.
 *
 * <p>This package is not exported; it is used by the client implementation of this module.
 */
package com.github.auties00.beacon.apns.activation;
