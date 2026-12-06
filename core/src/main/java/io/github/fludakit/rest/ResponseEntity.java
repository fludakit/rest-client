package io.github.fludakit.rest;

import java.util.Objects;

/** A buffered HTTP response with immutable metadata and a converted body. */
public record ResponseEntity<T>(int statusCode, HttpHeaders headers, T body) {
    public ResponseEntity {
        if (statusCode < 100 || statusCode > 599) throw new IllegalArgumentException("Invalid HTTP status: " + statusCode);
        Objects.requireNonNull(headers, "headers");
    }
}
