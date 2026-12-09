package io.github.fludakit.rest.connector;

import io.github.fludakit.rest.HttpHeaders;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * HTTP request metadata and either a buffered body or a repeatable streaming body.
 */
public final class ClientHttpRequest {

    private final String method;
    private final URI uri;
    private final HttpHeaders headers;
    private final byte[] body;
    private final Duration timeout;
    private final Supplier<? extends InputStream> bodySupplier;
    private final long contentLength;

    /**
     * Creates a request with a buffered body.
     *
     * @param method HTTP method token
     * @param uri absolute HTTP(S) URI
     * @param headers request headers
     * @param body encoded body
     * @param timeout positive request timeout, or {@code null}
     */
    public ClientHttpRequest(String method, URI uri, HttpHeaders headers, byte[] body, Duration timeout) {
        this(method, uri, headers, body, timeout, null, body == null ? 0 : body.length);
    }

    private ClientHttpRequest(String method, URI uri, HttpHeaders headers, byte[] body, Duration timeout,
            Supplier<? extends InputStream> bodySupplier, long contentLength) {
        if (method == null || !method.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) {
            throw new IllegalArgumentException("Invalid HTTP method: " + method);
        }
        this.uri = Objects.requireNonNull(uri, "uri");
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getFragment() != null) {
            throw new IllegalArgumentException("An absolute HTTP(S) URI without a fragment is required: " + uri);
        }
        this.headers = Objects.requireNonNull(headers, "headers");
        if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        if (contentLength < -1) {
            throw new IllegalArgumentException("contentLength must be -1 (unknown) or non-negative");
        }
        this.method = method;
        this.timeout = timeout;
        this.bodySupplier = bodySupplier;
        this.contentLength = contentLength;
        this.body = bodySupplier == null ? Objects.requireNonNull(body, "body").clone() : new byte[0];
    }

    /**
     * Creates a request whose body is opened on demand.
     *
     * @param method HTTP method token
     * @param uri absolute HTTP(S) URI
     * @param headers request headers
     * @param bodySupplier supplier of a fresh open stream for each send attempt
     * @param contentLength exact body length, or {@code -1} if unknown
     * @param timeout positive request timeout, or {@code null}
     * @return a streaming request
     */
    public static ClientHttpRequest streaming(String method, URI uri, HttpHeaders headers,
            Supplier<? extends InputStream> bodySupplier, long contentLength, Duration timeout) {
        return new ClientHttpRequest(method, uri, headers, null, timeout,
                Objects.requireNonNull(bodySupplier, "bodySupplier"), contentLength);
    }

    public String method() {
        return method;
    }

    public URI uri() {
        return uri;
    }

    public HttpHeaders headers() {
        return headers;
    }

    /**
     * @return a copy of the encoded body, materializing a streaming body if necessary
     */
    public byte[] body() {
        if (bodySupplier == null) {
            return body.clone();
        }
        try (InputStream input = bodyStream()) {
            return input.readAllBytes();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * @return a fresh stream over the buffered body or a newly supplied streaming body
     */
    public InputStream bodyStream() {
        if (bodySupplier == null) {
            return new ByteArrayInputStream(body);
        }
        return Objects.requireNonNull(bodySupplier.get(), "bodySupplier returned null");
    }

    /**
     * @return whether the request body is supplied as a stream
     */
    public boolean hasStreamingBody() {
        return bodySupplier != null;
    }

    /**
     * @return exact request body length, or {@code -1} if a streaming body has unknown length
     */
    public long contentLength() {
        return contentLength;
    }

    public Duration timeout() {
        return timeout;
    }

    /**
     * Creates a copy with changed request metadata while preserving the encoded body.
     *
     * @param method HTTP method token
     * @param uri absolute HTTP(S) URI
     * @param headers request headers
     * @return a request copy with the supplied metadata
     */
    public ClientHttpRequest withMetadata(String method, URI uri, HttpHeaders headers) {
        return bodySupplier == null
                ? new ClientHttpRequest(method, uri, headers, body, timeout)
                : streaming(method, uri, headers, bodySupplier, contentLength, timeout);
    }
}
