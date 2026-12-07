package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.HttpHeaders;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Objects;

/**
 * Immutable buffered input with a fresh stream for each read.
 *
 * @param headers response headers
 * @param bytes response bytes; the accessor returns a copy
 */
public record HttpInputMessage(HttpHeaders headers, byte[] bytes) {

    /**
     * Copies the body and requires headers.
     *
     * @param headers response headers
     * @param bytes response bytes
     */
    public HttpInputMessage {
        Objects.requireNonNull(headers, "headers");
        bytes = Objects.requireNonNull(bytes, "bytes").clone();
    }

    /**
     * @return a copy of the buffered bytes
     */
    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    /**
     * @return a fresh stream over the buffered bytes
     */
    public InputStream body() {
        return new ByteArrayInputStream(bytes);
    }
}
