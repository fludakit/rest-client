package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.MediaType;

import java.io.IOException;
import java.lang.reflect.Type;

/**
 * Raw bytes for any media type.
 */
public final class ByteArrayHttpMessageConverter implements HttpMessageConverter {

    @Override
    public boolean canRead(Type type, MediaType mediaType) {
        return type == byte[].class;
    }

    @Override
    public Object read(Type type, HttpInputMessage input) {
        return input.bytes();
    }

    @Override
    public boolean canWrite(Type type, MediaType mediaType) {
        return type == byte[].class;
    }

    @Override
    public void write(Object value, Type type, HttpOutputMessage output) throws IOException {
        output.body().write((byte[]) value);
    }
}
