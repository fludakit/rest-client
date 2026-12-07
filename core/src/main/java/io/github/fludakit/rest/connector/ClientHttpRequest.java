package io.github.fludakit.rest.connector;

import io.github.fludakit.rest.HttpHeaders;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;

/**
 * Fully encoded request. A null timeout means no request timeout.
 *
 * @param method HTTP method token
 * @param uri absolute HTTP(S) URI without a fragment
 * @param headers request headers
 * @param body encoded body; the accessor returns a copy
 * @param timeout positive request timeout, or {@code null}
 */
public record ClientHttpRequest(String method, URI uri, HttpHeaders headers, byte[] body, Duration timeout) {

    /**
     * Validates the method, URI, headers, body, and timeout, and copies the body.
     *
     * @param method HTTP method token
     * @param uri absolute HTTP(S) URI
     * @param headers request headers
     * @param body encoded body
     * @param timeout positive request timeout, or {@code null}
     */
    public ClientHttpRequest {
        if (method == null || !method.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) {
            throw new IllegalArgumentException("Invalid HTTP method: " + method);
        }
        Objects.requireNonNull(uri, "uri");
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getFragment() != null) {
            throw new IllegalArgumentException("An absolute HTTP(S) URI without a fragment is required: " + uri);
        }
        Objects.requireNonNull(headers, "headers");
        body = Objects.requireNonNull(body, "body").clone();
        if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
            throw new IllegalArgumentException("timeout must be positive");
        }
    }

    /**
     * @return a copy of the encoded body
     */
    @Override
    public byte[] body() {
        return body.clone();
    }
}
