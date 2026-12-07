package io.github.fludakit.rest;

import java.util.Objects;

/**
 * A buffered HTTP response with immutable metadata and a converted body.
 *
 * @param statusCode HTTP status code
 * @param headers response headers
 * @param body converted body, or {@code null} for an empty or bodiless response
 * @param <T> body type
 */
public record ResponseEntity<T>(int statusCode, HttpHeaders headers, T body) {

    /**
     * Validates the status and headers.
     *
     * @param statusCode HTTP status code
     * @param headers response headers
     * @param body converted body
     */
    public ResponseEntity {
        if (statusCode < 100 || statusCode > 599) {
            throw new IllegalArgumentException("Invalid HTTP status: " + statusCode);
        }
        Objects.requireNonNull(headers, "headers");
    }
}
