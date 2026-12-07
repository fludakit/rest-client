package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.HttpHeaders;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Per-request buffered output. Converters may set representation headers before transport execution.
 */
public final class HttpOutputMessage {

    private final TreeMap<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final ByteArrayOutputStream body = new ByteArrayOutputStream();

    /**
     * Copies the supplied headers into this message.
     *
     * @param headers initial headers
     */
    public HttpOutputMessage(HttpHeaders headers) {
        this.headers.putAll(headers.asMap());
    }

    /**
     * @return a snapshot of the headers
     */
    public HttpHeaders headers() {
        return new HttpHeaders(headers);
    }

    /**
     * Replaces the named header after validating it.
     *
     * @param name header name
     * @param value header value
     */
    public void header(String name, String value) {
        var validated = new HttpHeaders(Map.of(name, List.of(value)));
        headers.putAll(validated.asMap());
    }

    /**
     * @return the stream converters write into
     */
    public OutputStream body() {
        return body;
    }

    /**
     * @return the bytes written so far
     */
    public byte[] bytes() {
        return body.toByteArray();
    }
}
