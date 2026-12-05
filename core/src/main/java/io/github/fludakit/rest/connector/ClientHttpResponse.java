package io.github.fludakit.rest.connector;

import io.github.fludakit.rest.HttpHeaders;
import java.util.Objects;

/** Fully buffered transport response. No connection resources escape the connector. */
public record ClientHttpResponse(int statusCode, HttpHeaders headers, byte[] body) {
    public ClientHttpResponse {
        if (statusCode < 100 || statusCode > 599) throw new IllegalArgumentException("Invalid HTTP status: " + statusCode);
        Objects.requireNonNull(headers, "headers");
        body = Objects.requireNonNull(body, "body").clone();
    }
    @Override public byte[] body() { return body.clone(); }
}
