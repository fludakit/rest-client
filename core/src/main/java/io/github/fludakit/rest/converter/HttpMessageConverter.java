package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.MediaType;

import java.io.IOException;

/**
 * Converts HTTP representations independently of the transport. Shared implementations must be
 * thread-safe.
 */
public interface HttpMessageConverter {

    /**
     * @param type declared body class
     * @param mediaType response media type, or {@code null} when the response omits one
     * @return {@code true} when this converter can read that pair
     */
    boolean canRead(Class<?> type, MediaType mediaType);

    /**
     * Reads a value from a buffered message.
     *
     * @param type declared body class
     * @param input buffered response
     * @return the converted value
     * @throws IOException when reading fails
     */
    Object read(Class<?> type, HttpInputMessage input) throws IOException;

    /**
     * @param type declared body class
     * @param mediaType request media type, or {@code null} when the request omits one
     * @return {@code true} when this converter can write that pair
     */
    boolean canWrite(Class<?> type, MediaType mediaType);

    /**
     * Writes a value to a buffered message.
     *
     * @param value value to write
     * @param type declared body class
     * @param output buffered request
     * @throws IOException when writing fails
     */
    void write(Object value, Class<?> type, HttpOutputMessage output) throws IOException;

    /**
     * @param type declared body class
     * @return the content type used when the request does not set one
     */
    default MediaType defaultContentType(Class<?> type) {
        return MediaType.APPLICATION_OCTET_STREAM;
    }
}
