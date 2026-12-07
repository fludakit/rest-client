package io.github.fludakit.rest.connector;

import io.github.fludakit.rest.HttpHeaders;

import java.util.Objects;

/**
 * Fully buffered transport response. No connection resources escape the connector.
 *
 * @param statusCode HTTP status code
 * @param headers response headers
 * @param body response bytes; the accessor returns a copy
 */
public record ClientHttpResponse(int statusCode, HttpHeaders headers, byte[] body) {

    /**
     * Validates the status and headers and copies the body.
     *
     * @param statusCode HTTP status code
     * @param headers response headers
     * @param body response bytes
     */
    public ClientHttpResponse {
        if (statusCode < 100 || statusCode > 599) {
            throw new IllegalArgumentException("Invalid HTTP status: " + statusCode);
        }
        Objects.requireNonNull(headers, "headers");
        body = Objects.requireNonNull(body, "body").clone();
    }

    /**
     * @return a copy of the response body
     */
    @Override
    public byte[] body() {
        return body.clone();
    }
}
