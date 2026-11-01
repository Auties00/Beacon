/**
 * Provides the vendor-neutral push-notification API.
 *
 * <p>The main types defined are:
 * <ul>
 *   <li>{@link com.github.auties00.beacon.PushClient}, a client that registers a device with a push service and
 *       receives the notifications delivered to it</li>
 *   <li>{@link com.github.auties00.beacon.PushNotification}, a received notification</li>
 *   <li>{@link com.github.auties00.beacon.PushListener}, a callback invoked for each received notification</li>
 * </ul>
 *
 * <p>Each push vendor provides its own {@code PushClient} and {@code PushNotification} subtypes in a separate
 * module; code written against the types of this package works with any of them.
 *
 * <p>Unless otherwise stated, passing {@code null} to a method of a type in this package causes a
 * {@link java.lang.NullPointerException} to be thrown.
 */
package com.github.auties00.beacon;
