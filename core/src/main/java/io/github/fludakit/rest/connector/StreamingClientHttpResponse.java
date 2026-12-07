package io.github.fludakit.rest.connector;

import io.github.fludakit.rest.HttpHeaders;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * HTTP response whose body is a live stream owned by this response.
 */
public final class StreamingClientHttpResponse implements AutoCloseable {

    private final int statusCode;
    private final HttpHeaders headers;
    private final InputStream body;
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Creates a response and transfers ownership of the body stream to it.
     *
     * @param statusCode HTTP status code
     * @param headers response headers
     * @param body response stream
     */
    public StreamingClientHttpResponse(int statusCode, HttpHeaders headers, InputStream body) {
        if (statusCode < 100 || statusCode > 599) {
            throw new IllegalArgumentException("Invalid HTTP status: " + statusCode);
        }
        this.statusCode = statusCode;
        this.headers = Objects.requireNonNull(headers, "headers");
        this.body = Objects.requireNonNull(body, "body");
    }

    public int statusCode() {
        return statusCode;
    }

    public HttpHeaders headers() {
        return headers;
    }

    /**
     * @return the live response stream; the caller must close this response or the stream
     */
    public InputStream body() {
        return body;
    }

    @Override
    public void close() throws IOException {
        if (closed.compareAndSet(false, true)) {
            body.close();
        }
    }
}
