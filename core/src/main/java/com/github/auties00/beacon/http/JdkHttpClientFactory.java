package com.github.auties00.beacon.http;

import java.net.ProxySelector;

/**
 * The {@link HttpClientFactory} returned by {@link HttpClientFactory#jdk()} and
 * {@link HttpClientFactory#jdk(ProxySelector)}.
 *
 * <p>Every call to {@link #newClient()} builds a new {@link java.net.http.HttpClient} that follows redirects as
 * {@link java.net.http.HttpClient.Redirect#NORMAL} does, and wraps it in a {@link JdkHttpClient}.
 *
 * @param proxySelector the proxy selector of the clients, or {@code null} for clients that connect directly
 */
record JdkHttpClientFactory(ProxySelector proxySelector) implements HttpClientFactory {
    @Override
    public HttpClient newClient() {
        var builder = java.net.http.HttpClient.newBuilder()
                .followRedirects(java.net.http.HttpClient.Redirect.NORMAL);
        if (proxySelector != null) {
            builder.proxy(proxySelector);
        }
        return new JdkHttpClient(builder.build());
    }
}
