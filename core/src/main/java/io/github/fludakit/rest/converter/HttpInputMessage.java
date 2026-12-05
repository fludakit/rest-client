package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.HttpHeaders;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Objects;

/** Immutable buffered input with a fresh stream for each read. */
public record HttpInputMessage(HttpHeaders headers, byte[] bytes) {
    public HttpInputMessage {
        Objects.requireNonNull(headers, "headers");
        bytes = Objects.requireNonNull(bytes, "bytes").clone();
    }
    @Override public byte[] bytes() { return bytes.clone(); }
    public InputStream body() { return new ByteArrayInputStream(bytes); }
}
