package io.github.fludakit.rest.converter;

import io.github.fludakit.rest.MediaType;
import io.github.fludakit.rest.RestClientException;
import io.github.fludakit.rest.TypeReference;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.reflect.Type;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.concurrent.atomic.AtomicBoolean;
import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbBuilder;

/**
 * Optional JSON-B converter. Register it after the raw text and byte converters to preserve their
 * semantics.
 */
public final class JsonbHttpMessageConverter implements GenericHttpMessageConverter, AutoCloseable {

    private final Jsonb jsonb;
    private final boolean owned;
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Creates a converter that owns a {@link Jsonb} discovered through the JSON-B provider.
     */
    public JsonbHttpMessageConverter() {
        this(createJsonb(), true);
    }

    /**
     * Borrows an application-owned {@link Jsonb}. Closing this converter does not close it.
     *
     * @param jsonb JSON-B instance to borrow
     */
    public JsonbHttpMessageConverter(Jsonb jsonb) {
        this(jsonb, false);
    }

    private JsonbHttpMessageConverter(Jsonb jsonb, boolean owned) {
        this.jsonb = Objects.requireNonNull(jsonb, "jsonb");
        this.owned = owned;
    }

    private static Jsonb createJsonb() {
        try {
            return JsonbBuilder.create();
        } catch (RuntimeException | LinkageError | ServiceConfigurationError exception) {
            throw new RestClientException(RestClientException.Code.CONVERSION,
                    "No JSON-B provider available; add a provider such as org.eclipse:yasson or supply a Jsonb instance",
                    exception);
        }
    }

    @Override
    public boolean canRead(TypeReference<?> type, MediaType mediaType) {
        return supports(mediaType);
    }

    @Override
    public boolean canWrite(TypeReference<?> type, MediaType mediaType) {
        return supports(mediaType);
    }

    private static boolean supports(MediaType mediaType) {
        return mediaType == null || (mediaType.type().equals("application")
                && (mediaType.subtype().equals("json") || mediaType.subtype().endsWith("+json")));
    }

    @Override
    public Object read(TypeReference<?> type, HttpInputMessage input) throws IOException {
        checkOpen();
        try (var reader = new InputStreamReader(input.body(), contentType(input.headers().first("Content-Type")).charset())) {
            return jsonb.fromJson(reader, type.getType());
        }
    }

    @Override
    public void write(Object value, TypeReference<?> type, HttpOutputMessage output) throws IOException {
        checkOpen();
        var writer = new OutputStreamWriter(output.body(), contentType(output.headers().first("Content-Type")).charset());
        jsonb.toJson(value, type.getType(), writer);
        writer.flush();
    }

    @Override
    public MediaType defaultContentType(TypeReference<?> type) {
        return MediaType.APPLICATION_JSON;
    }

    private static MediaType contentType(String value) {
        return value == null ? MediaType.APPLICATION_JSON : MediaType.parse(value);
    }

    private void checkOpen() {
        if (closed.get()) {
            throw new IllegalStateException("JSON-B converter is closed");
        }
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true) && owned) {
            try {
                jsonb.close();
            } catch (Exception exception) {
                throw new RestClientException(RestClientException.Code.CONVERSION, "Could not close JSON-B", exception);
            }
        }
    }
}
