package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.MediaType;
import java.io.IOException;
import java.lang.reflect.Type;

/** Raw text for any media type; UTF-8 unless Content-Type declares another charset. */
public final class StringHttpMessageConverter implements HttpMessageConverter {
    @Override public boolean canRead(Type type, MediaType mediaType) { return type == String.class; }
    @Override public Object read(Type type, HttpInputMessage input) {
        return new String(input.bytes(), charset(input.headers().first("Content-Type")));
    }
    @Override public boolean canWrite(Type type, MediaType mediaType) { return type == String.class; }
    @Override public void write(Object value, Type type, HttpOutputMessage output) throws IOException {
        output.body().write(((String) value).getBytes(charset(output.headers().first("Content-Type"))));
    }
    @Override public MediaType defaultContentType(Type type) { return MediaType.TEXT_PLAIN; }
    private static java.nio.charset.Charset charset(String contentType) {
        return contentType == null ? java.nio.charset.StandardCharsets.UTF_8 : MediaType.parse(contentType).charset();
    }
}
