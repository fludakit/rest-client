package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.HttpHeaders;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.TreeMap;

/** Per-request buffered output; converters may set representation headers before transport execution. */
public final class HttpOutputMessage {
    private final TreeMap<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final ByteArrayOutputStream body = new ByteArrayOutputStream();

    public HttpOutputMessage(HttpHeaders headers) { this.headers.putAll(headers.asMap()); }
    public HttpHeaders headers() { return new HttpHeaders(headers); }
    public void header(String name, String value) {
        var validated = new HttpHeaders(java.util.Map.of(name, List.of(value)));
        headers.putAll(validated.asMap());
    }
    public OutputStream body() { return body; }
    public byte[] bytes() { return body.toByteArray(); }
}
