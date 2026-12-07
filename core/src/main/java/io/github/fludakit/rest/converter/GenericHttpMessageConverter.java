package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.MediaType;
import io.github.fludakit.rest.TypeReference;

import java.io.IOException;

/**
 * Specializes {@link HttpMessageConverter} for parameterized body types.
 */
public interface GenericHttpMessageConverter extends HttpMessageConverter {

    /**
     * @param type declared parameterized body type
     * @param mediaType response media type, or {@code null} when the response omits one
     * @return {@code true} when this converter can read that pair
     */
    boolean canRead(TypeReference<?> type, MediaType mediaType);

    /**
     * Reads a value from a buffered message.
     *
     * @param type declared parameterized body type
     * @param input buffered response
     * @return the converted value
     * @throws IOException when reading fails
     */
    Object read(TypeReference<?> type, HttpInputMessage input) throws IOException;

    /**
     * @param type declared parameterized body type
     * @param mediaType request media type, or {@code null} when the request omits one
     * @return {@code true} when this converter can write that pair
     */
    boolean canWrite(TypeReference<?> type, MediaType mediaType);

    /**
     * Writes a value to a buffered message.
     *
     * @param value value to write
     * @param type declared parameterized body type
     * @param output buffered request
     * @throws IOException when writing fails
     */
    void write(Object value, TypeReference<?> type, HttpOutputMessage output) throws IOException;

    /**
     * @param type declared parameterized body type
     * @return the content type used when the request does not set one
     */
    default MediaType defaultContentType(TypeReference<?> type) {
        return MediaType.APPLICATION_OCTET_STREAM;
    }

    @Override
    default boolean canRead(Class<?> type, MediaType mediaType) {
        return canRead(TypeReference.of(type), mediaType);
    }

    @Override
    default Object read(Class<?> type, HttpInputMessage input) throws IOException {
        return read(TypeReference.of(type), input);
    }

    @Override
    default boolean canWrite(Class<?> type, MediaType mediaType) {
        return canWrite(TypeReference.of(type), mediaType);
    }

    @Override
    default void write(Object value, Class<?> type, HttpOutputMessage output) throws IOException {
        write(value, TypeReference.of(type), output);
    }

    @Override
    default MediaType defaultContentType(Class<?> type) {
        return defaultContentType(TypeReference.of(type));
    }
}
