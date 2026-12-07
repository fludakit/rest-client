package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.MediaType;

import java.io.IOException;

/**
 * Raw bytes for any media type.
 */
public final class ByteArrayHttpMessageConverter implements HttpMessageConverter {

    @Override
    public boolean canRead(Class<?> type, MediaType mediaType) {
        return type == byte[].class;
    }

    @Override
    public Object read(Class<?> type, HttpInputMessage input) {
        return input.bytes();
    }

    @Override
    public boolean canWrite(Class<?> type, MediaType mediaType) {
        return type == byte[].class;
    }

    @Override
    public void write(Object value, Class<?> type, HttpOutputMessage output) throws IOException {
        output.body().write((byte[]) value);
    }
}
