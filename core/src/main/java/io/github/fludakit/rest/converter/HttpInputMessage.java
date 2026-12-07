package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.HttpHeaders;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * HTTP input with either repeatable buffered bytes or a one-shot live body stream.
 */
public final class HttpInputMessage {

    private final HttpHeaders headers;
    private byte[] bytes;
    private final InputStream source;
    private boolean streamClaimed;

    /**
     * Copies a buffered body and requires headers.
     *
     * @param headers response headers
     * @param bytes response bytes
     */
    public HttpInputMessage(HttpHeaders headers, byte[] bytes) {
        this.headers = Objects.requireNonNull(headers, "headers");
        this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
        this.source = null;
    }

    /**
     * Wraps a live body stream. The stream can be consumed only once.
     *
     * @param headers response headers
     * @param body response stream
     */
    public HttpInputMessage(HttpHeaders headers, InputStream body) {
        this.headers = Objects.requireNonNull(headers, "headers");
        this.source = Objects.requireNonNull(body, "body");
    }

    public HttpHeaders headers() {
        return headers;
    }

    /**
     * @return a copy of the buffered bytes, or all remaining live bytes
     */
    public synchronized byte[] bytes() {
        if (bytes == null) {
            if (streamClaimed) {
                throw new IllegalStateException("Response body stream has already been consumed");
            }
            streamClaimed = true;
            try {
                bytes = source.readAllBytes();
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }
        return bytes.clone();
    }

    /**
     * @return a fresh stream over buffered bytes, or the live stream exactly once
     */
    public synchronized InputStream body() {
        if (bytes != null) {
            return new ByteArrayInputStream(bytes);
        }
        if (streamClaimed) {
            throw new IllegalStateException("Response body stream has already been consumed");
        }
        streamClaimed = true;
        return source;
    }
}
