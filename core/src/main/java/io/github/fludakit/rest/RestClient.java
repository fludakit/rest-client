package io.github.fludakit.rest;

import io.github.fludakit.rest.connector.ClientHttpRequest;
import io.github.fludakit.rest.connector.HttpClientConnector;
import io.github.fludakit.rest.converter.HttpMessageConverter;
import java.lang.reflect.Type;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * Fluent synchronous REST client. Built clients are shareable when supplied extensions are
 * thread-safe. Builders and request specifications are not thread-safe. All bodies are buffered.
 * <pre>{@code
 * try (RestClient client = RestClient.create()) {
 *     String text = client.get().uri("https://example.com").retrieve().body(String.class);
 * }
 * }</pre>
 */
public interface RestClient extends AutoCloseable {
    static RestClient create() { return builder().build(); }
    static Builder builder() { return new DefaultRestClient.ClientBuilder(); }
    RequestSpec method(String method);
    default RequestSpec get() { return method("GET"); }
    default RequestSpec head() { return method("HEAD"); }
    default RequestSpec post() { return method("POST"); }
    default RequestSpec put() { return method("PUT"); }
    default RequestSpec patch() { return method("PATCH"); }
    default RequestSpec delete() { return method("DELETE"); }
    default RequestSpec options() { return method("OPTIONS"); }
    /** Closes this client and its owned connector; supplied extensions are never closed. */
    @Override void close();

    interface Builder {
        Builder baseUrl(String baseUrl);
        Builder defaultHeader(String name, String... values);
        Builder requestTimeout(Duration timeout);
        /** Supplies a borrowed connector; its lifecycle remains the application's responsibility. */
        Builder connector(HttpClientConnector connector);
        /** Mutates the ordered converter list, initially bytes then strings. First match wins. */
        Builder messageConverters(Consumer<List<HttpMessageConverter>> configurer);
        Builder defaultStatusHandler(IntPredicate predicate, StatusHandler handler);
        RestClient build();
    }
    interface RequestSpec {
        RequestSpec uri(URI uri);
        RequestSpec uri(String template, Object... variables);
        RequestSpec uri(String template, Map<String, ?> variables);
        RequestSpec header(String name, String... values);
        RequestSpec accept(String... mediaTypes);
        RequestSpec contentType(String mediaType);
        RequestSpec timeout(Duration timeout);
        RequestSpec body(Object body);
        RequestSpec body(Object body, Type declaredType);
        /** Creates a response specification without executing the request. */
        ResponseSpec retrieve();
        /** Executes immediately without applying retrieve's status handlers. */
        <T> T exchange(ExchangeFunction<T> exchange);
    }
    interface ResponseSpec {
        ResponseSpec onStatus(IntPredicate predicate, StatusHandler handler);
        <T> T body(Class<T> type);
        /** The caller must match the assigned result to this declared type. */
        <T> T body(Type type);
        <T> List<T> bodyList(Class<T> elementType);
        <T> ResponseEntity<T> toEntity(Class<T> type);
        <T> ResponseEntity<T> toEntity(Type type);
        ResponseEntity<Void> toBodilessEntity();
    }
    /** Buffered response view for status handlers and exchange callbacks. Reads are repeatable. */
    interface Response {
        int statusCode();
        HttpHeaders headers();
        byte[] bytes();
        <T> T body(Class<T> type);
        <T> T body(Type type);
        <T> List<T> bodyList(Class<T> elementType);
    }
    @FunctionalInterface
    interface StatusHandler {
        /** Returning normally suppresses the default status exception for this response. */
        void handle(ClientHttpRequest request, Response response);
    }
    @FunctionalInterface
    interface ExchangeFunction<T> {
        T exchange(ClientHttpRequest request, Response response);
    }
}
