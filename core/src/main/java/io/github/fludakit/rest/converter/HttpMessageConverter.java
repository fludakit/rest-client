package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.MediaType;
import java.io.IOException;
import java.lang.reflect.Type;

/** Converts HTTP representations independently of the transport. Shared implementations must be thread-safe. */
public interface HttpMessageConverter {
    boolean canRead(Type type, MediaType mediaType);
    Object read(Type type, HttpInputMessage input) throws IOException;
    boolean canWrite(Type type, MediaType mediaType);
    void write(Object value, Type type, HttpOutputMessage output) throws IOException;
    default MediaType defaultContentType(Type type) { return MediaType.APPLICATION_OCTET_STREAM; }
}
