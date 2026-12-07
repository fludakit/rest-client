package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.MediaType;

import java.io.IOException;
import java.lang.reflect.Type;

/**
 * Converts HTTP representations independently of the transport. Shared implementations must be
 * thread-safe.
 */
public interface HttpMessageConverter {

    /**
     * @param type declared Java type
     * @param mediaType response media type, or {@code null} when the response omits one
     * @return {@code true} when this converter can read that pair
     */
    boolean canRead(Type type, MediaType mediaType);

    /**
     * Reads a value from a buffered message.
     *
     * @param type declared Java type
     * @param input buffered response
     * @return the converted value
     * @throws IOException when reading fails
     */
    Object read(Type type, HttpInputMessage input) throws IOException;

    /**
     * @param type declared Java type
     * @param mediaType request media type, or {@code null} when the request omits one
     * @return {@code true} when this converter can write that pair
     */
    boolean canWrite(Type type, MediaType mediaType);

    /**
     * Writes a value to a buffered message.
     *
     * @param value value to write
     * @param type declared Java type
     * @param output buffered request
     * @throws IOException when writing fails
     */
    void write(Object value, Type type, HttpOutputMessage output) throws IOException;

    /**
     * @param type declared Java type
     * @return the content type used when the request does not set one
     */
    default MediaType defaultContentType(Type type) {
        return MediaType.APPLICATION_OCTET_STREAM;
    }
}
