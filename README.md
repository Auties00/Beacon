<!-- Link + badge definitions (maintained in one place) -->
[javadoc]: https://javadoc.io/doc/com.github.auties00/beacon-core
[central]: https://central.sonatype.com/artifact/com.github.auties00/beacon-core
[license]: LICENSE
[issues]: https://github.com/Auties00/Beacon/issues
[java26]: https://openjdk.org/projects/jdk/26/
[fastjson2]: https://github.com/alibaba/fastjson2
[protobuf]: https://github.com/Auties00/Protobuf
[dd-plist]: https://github.com/3breadt/dd-plist

[badge-central]: https://img.shields.io/maven-central/v/com.github.auties00/beacon-core?style=for-the-badge&label=MAVEN%20CENTRAL&labelColor=0b0e14&color=2f81f7
[badge-javadoc]: https://img.shields.io/badge/JAVADOC-read-2f81f7?style=for-the-badge&logo=readthedocs&logoColor=white&labelColor=0b0e14
[badge-license]: https://img.shields.io/badge/LICENSE-MIT-2f81f7?style=for-the-badge&labelColor=0b0e14
[badge-java]: https://img.shields.io/badge/JAVA-26-f89820?style=for-the-badge&logo=openjdk&logoColor=white&labelColor=0b0e14

<div align="center">

<br/>

# B E A C O N

### Receive Firebase Cloud Messaging and Apple Push Notification service pushes from plain Java

<br/>

[![Maven Central][badge-central]][central]
[![Java][badge-java]][java26]
[![License][badge-license]][license]
[![Javadoc][badge-javadoc]][javadoc]

</div>

## Disclaimer

Beacon is an independent, unofficial project. It is not affiliated with, authorized, maintained, sponsored, or endorsed by Google LLC or Apple Inc. All product and company names are trademarks of their respective holders.

Beacon speaks the device side of two private protocols: Google's Android check-in and MCS, and Apple's device activation and courier. Neither vendor documents or supports them for third-party clients, so they may change or stop working at any time. Use Beacon to receive pushes for apps you own or are authorised to test, and at your own risk.

---

## What is Beacon

Push notifications are built for phones: an app server sends a notification to a **device token**, and the vendor's gateway delivers it to the device holding that token.

**Beacon lets a Java process be that device.** It:

1. registers with Google or Apple the way a real device does,
2. gives you the token to hand to the app server,
3. keeps the gateway connection open, so every push sent to that token arrives in your process.

| Artifact | What it does |
|---|---|
| `beacon-fcm` | Registers as an **Android app** with Firebase Cloud Messaging and holds the connection to Google's gateway. |
| `beacon-apns` | Activates as an **Apple device** with the Apple Push Notification service and holds the connection to Apple's gateway. |
| `beacon-core` | The API both share (`PushClient`, `PushNotification`, `PushListener`) and the HTTP and socket interfaces you can replace. Comes with either vendor. |
| `beacon-bom` | Keeps the three artifacts above on the same version. Optional. |

<details>
<summary><b>What each vendor does under the hood</b></summary>

<br/>

**FCM**
1. Check-in at `android.clients.google.com`.
2. A Firebase Installations call.
3. `register3`, which returns the token.
4. Holds an MCS connection to `mtalk.google.com:5228`, with heartbeats, message acknowledgements and reconnection.

**APNs**
1. Gets a device certificate from Apple's activation server.
2. Holds the courier connection, subscribed to the bundle identifiers you list.

</details>

Beacon never writes to disk. The registration is a session object you save wherever you like; passing it back on the next run skips the registration and keeps the same token.

## Install

Requires **Java 26**. Add the vendor you need; `beacon-core` comes with it.

**Maven**

```xml
<dependency>
    <groupId>com.github.auties00</groupId>
    <artifactId>beacon-fcm</artifactId>
    <version>1.0.0</version>
</dependency>
<dependency>
    <groupId>com.github.auties00</groupId>
    <artifactId>beacon-apns</artifactId>
    <version>1.0.0</version>
</dependency>
```

**Gradle (Kotlin DSL)**

```kotlin
implementation("com.github.auties00:beacon-fcm:1.0.0")
implementation("com.github.auties00:beacon-apns:1.0.0")
```

**Module path**

```java
requires com.github.auties00.beacon.fcm;   // or com.github.auties00.beacon.apns; both read beacon-core
```

<details>
<summary><b>Using several Beacon artifacts? Import the BOM</b></summary>

<br/>

`beacon-bom` keeps every Beacon artifact on the same version, including one that arrives through another dependency. Import it once and drop the versions:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.github.auties00</groupId>
            <artifactId>beacon-bom</artifactId>
            <version>1.0.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>com.github.auties00</groupId>
        <artifactId>beacon-fcm</artifactId>
    </dependency>
    <dependency>
        <groupId>com.github.auties00</groupId>
        <artifactId>beacon-apns</artifactId>
    </dependency>
</dependencies>
```

```kotlin
implementation(platform("com.github.auties00:beacon-bom:1.0.0"))
implementation("com.github.auties00:beacon-fcm")
implementation("com.github.auties00:beacon-apns")
```

The BOM pins only Beacon's own artifacts. It never changes the versions of fastjson2, dd-plist or the protobuf runtime your build uses.

</details>

**Dependencies:** [fastjson2][fastjson2] (JSON) and Auties00's [protobuf][protobuf] runtime (sessions and wire messages); `beacon-apns` also uses [dd-plist][dd-plist] (Apple property lists).

## Quickstart

### Firebase Cloud Messaging

An `FcmConfig` names the Android app to register as. Every value comes from the app's `google-services.json`, except the package name and the signing certificate's SHA-1.

```java
var config = FcmConfig.of(
        "my-project",                                   // project_info.project_id
        "1:123456789012:android:0123456789abcdef",      // client.client_info.mobilesdk_app_id
        "AIzaSy...",                                    // client.api_key.current_key
        "123456789012",                                 // project_info.project_number
        "com.example.app",                              // the package name
        "0123456789abcdef0123456789abcdef01234567");    // SHA-1 of the signing certificate

try (var fcm = FcmClient.builder().newSession(config).build()) {
    fcm.authenticate();
    System.out.println("Token: " + fcm.getPushToken());
    Files.write(Path.of("fcm.session"), FcmSessionSpec.encode(fcm.getSession()));

    fcm.addListener(message -> System.out.println("Received " + message.values()));
    var code = fcm.awaitNotification(message -> message.firstValue("code").isPresent());
    System.out.println("Code: " + code.firstValue("code").orElseThrow());
}
```

On the next run, resume the saved session instead of registering again:

```java
var session = FcmSessionSpec.decode(Files.readAllBytes(Path.of("fcm.session")));
try (var fcm = FcmClient.builder().loadSession(session).build()) {
    fcm.authenticate();    // skips the registration and reconnects with the same token
}
```

### Apple Push Notification service

An `ApnsConfig` lists the bundle identifiers to subscribe to.

```java
try (var apns = ApnsClient.builder().newSession(ApnsConfig.of("com.example.app", "com.example.app.voip")).build()) {
    apns.authenticate();
    System.out.println("Token: " + apns.getPushToken());              // 64 hex characters
    System.out.println("VoIP token: " + apns.getPushToken("com.example.app.voip"));
    Files.write(Path.of("apns.session"), ApnsSessionSpec.encode(apns.getSession()));

    var notification = apns.awaitNotification(n -> n.resolvedTopic().isPresent(), Duration.ofMinutes(5));
    notification.ifPresent(n -> System.out.println(n.values()));
}
```

Resume with `ApnsClient.builder().loadSession(ApnsSessionSpec.decode(...))`.

> [!NOTE]
> - An app's VoIP pushes use the `.voip` version of its bundle identifier, so list it as well if you want them.
> - Apple issues a **new token on every connection**. After resuming a session, ask for the token again.

## How it works

### Lifecycle

| Step | Call | What happens |
|---|---|---|
| 1. Build | `builder().newSession(config)` or `builder().loadSession(session)`, then `build()` | Creates the client. You can't build one without a config or a saved session. Between the two, you can set the transport and thread options. |
| 2. Connect | `authenticate()` | Registers the device (or resumes the session) and opens the gateway connection. |
| 3. Receive | `addListener(...)` / `awaitNotification(...)` | Notifications arrive until you close the client. |
| 4. Stop | `close()` | Ends the connection and wakes every waiting thread. |

`authenticate()` is safe to call again: it returns at once on a connected client. If it fails (an `UncheckedIOException`), the client goes back to unauthenticated and you can retry.

If the gateway connection drops, the FCM client reconnects by itself. The APNs client does not, because Apple issues a new token on every connection: it becomes unauthenticated (`isAuthenticated()` returns `false`), and calling `authenticate()` again reconnects with the same device. Check the token again after that.

### Receiving notifications

| | Listeners | Waiting |
|---|---|---|
| Call | `addListener(PushListener)` | `awaitNotification(filter)` or `awaitNotification(filter, timeout)` |
| Gets | Every notification, in arrival order | The first notification matching the filter |
| Runs on | The client's connection thread | Your thread, which blocks |
| Good for | Reacting to every push | Waiting for one specific push, like a verification code |

- **Keep listeners short.** A slow listener delays the notifications after it; hand long work to an executor. If a listener throws, it only misses that one notification.
- **Waiting never misses a recent push.** The client remembers the last 64 notifications, so a wait that starts after its notification arrived still returns it.

### What a notification holds

| Method | Returns |
|---|---|
| `values()` | The fields as strings: an FCM message's `data` map, or the top-level fields of an APNs JSON payload. |
| `firstValue(key)` | One of those fields, as an `Optional`. |
| `payload()` | The raw bytes, as a read-only `ByteBuffer` over what was received. Nothing is copied, and each call returns a fresh view. |
| `receivedAt()` | When the notification arrived. |

`FcmNotification` adds the sender, category and persistent id; `ApnsNotification` adds the topic.

### Sessions

`getSession()` returns an `FcmSession` or `ApnsSession` with everything the registration produced. Both are protobuf messages:

```java
byte[] saved = FcmSessionSpec.encode(fcm.getSession());
FcmSession restored = FcmSessionSpec.decode(saved);
```

> [!TIP]
> An FCM session also records which messages were received, so the next connection can tell Google to stop resending them. Save it again just before closing to keep that list.

### Threads

Each connection runs two virtual threads: one reads from the gateway, the other sends heartbeats (FCM) or keep-alives (APNs). They're named `beacon-fcm-N` or `beacon-apns-N`. To name, count or instrument them yourself, pass `threadFactory(...)` to the builder.

### Randomness

Every random value Beacon sends comes from `SecureRandom.getInstanceStrong()`: the check-in logging id, the Firebase Installation id, the courier nonce and the courier TLS seed.

> [!WARNING]
> - **Linux.** The default strong source reads `/dev/random`. On kernels older than 5.6, or a freshly booted VM or container with little entropy, the first random value can pause until entropy is available.
> - **No strong algorithm.** If the `securerandom.strongAlgorithms` security property names no available algorithm, you get an `IllegalStateException`. An FCM client throws it from `build()`; an APNs client throws it from `authenticate()` and stays unauthenticated.

## Bring your own transport

Every HTTP request and every gateway connection goes through two interfaces you can replace on the builder. This is how you add your own proxy, connection pool, DNS resolver or HTTP library.

```java
var fcm = FcmClient.builder()
        .newSession(config)
        .httpClientFactory(myHttpClientFactory)       // check-in, Firebase Installations, register3, activation, bag
        .socketClientFactory(mySocketClientFactory)   // the MCS or courier connection
        .build();
```

### The defaults

| Factory | Direct | Through a proxy |
|---|---|---|
| `HttpClientFactory` | `HttpClientFactory.jdk()`, a `java.net.http.HttpClient` | `HttpClientFactory.jdk(ProxySelector)` for an HTTP proxy |
| `SocketClientFactory` | `SocketClientFactory.jdk()`, a plain `java.net.Socket` | `SocketClientFactory.jdk(Proxy)` for SOCKS or HTTP `CONNECT` |

The JDK defaults authenticate to a proxy only through `java.net.Authenticator.setDefault`. For per-client credentials, TLS to the proxy, or anything else the JDK can't do, write your own factories.

### Writing an `HttpClientFactory`

The factory creates one `HttpClient` per push client; the push client closes it when it closes. `HttpClient.send(HttpRequest)` returns an `HttpResponse`.

**The request** carries a method, URI, headers, timeout and body.

- Headers are an `HttpHeaders`: case-insensitive, and a name can repeat. Send them unchanged.
- `body()` opens a new `HttpRequestBody` on each call, so the same request can be sent again.
- An `HttpRequestBody` is an `InputStream` that yields exactly `contentLength()` bytes. A negative length means unknown, so send it chunked.
- A body built from an array (`POST(byte[])` or `POST(byte[], offset, length)`) is never copied, and `transferTo(OutputStream)` writes it in one call.

**The response** carries the status, the headers and the body as an `InputStream`.

- Read it with `body()`, `bodyAsBytes()` or `bodyAsString()`, or close the response, so the connection can be reused.

**Your client must** follow redirects like a browser does.

### Writing a `SocketClientFactory`

The push protocols set their own TLS (Apple's gateway requires TLS 1.3 with the `apns-security-v3` ALPN protocol), so the push client tells your factory what it needs:

1. **The push client asks for a socket.** `newSocket()` is for plaintext. `newSocket(SocketTlsConfig)` is for TLS, with the `SSLContext` and `SSLParameters` to use; `SocketTlsConfig.defaults()` is the JDK's own.
2. **You return it unconnected.**
3. **The push client calls `connect(SocketEndpoint, Duration)`** with the gateway's host and port. Reach it however you like. For TLS, wrap your socket with `SSLSocketFactory.createSocket(socket, host, port, true)` and finish the handshake before `connect` returns.
4. **The push client uses `inputStream()` and `outputStream()`.**

`close()` must also stop a `connect` or read that is still in progress.

## Build

| Command | What it does |
|---|---|
| `./mvnw install` | Builds and tests everything (needs JDK 26). |
| `./mvnw install -Dtest.excludedGroups= -Dgroups=live` | Runs the live tests, which connect to Google and Apple. They're skipped by default. |
| `./mvnw -Prelease -Dgpg.skip -DskipTests verify` | Dry run of a release: builds the sources and javadoc jars without signing or uploading. |

The FCM live tests also need a Firebase app, set through `BEACON_FCM_PROJECT_ID`, `BEACON_FCM_APP_ID`, `BEACON_FCM_API_KEY`, `BEACON_FCM_SENDER_ID`, `BEACON_FCM_PACKAGE_NAME` and `BEACON_FCM_CERT_SHA1`. Without them, those tests are skipped.

## Documentation

This README covers the essentials. Every class and method has Javadoc; see the [Javadoc][javadoc] for the rest, and open an [issue][issues] if something is missing.
