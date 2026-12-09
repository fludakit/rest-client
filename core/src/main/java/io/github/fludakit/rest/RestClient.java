package io.github.fludakit.rest;

import io.github.fludakit.rest.connector.ClientHttpRequest;
import io.github.fludakit.rest.connector.HttpClientConnector;
import io.github.fludakit.rest.connector.StreamingClientHttpResponse;
import io.github.fludakit.rest.converter.HttpMessageConverter;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

/**
 * Fluent synchronous REST client. Built clients are shareable when supplied extensions are
 * thread-safe. Builders and request specifications are not thread-safe. Request bodies are
 * buffered by default; {@link RequestSpec#streamBody(Supplier)} supports streamed uploads.
 * Response converters read from the transport stream; requesting
 * {@link java.io.InputStream} transfers ownership of the live response body to the caller.
 *
 * <pre>{@code
 * try (RestClient client = RestClient.create()) {
 *     String text = client.get().uri("https://example.com").retrieve().body(String.class);
 * }
 * }</pre>
 */
public interface RestClient extends AutoCloseable {

    /**
     * Creates a client with the default JDK connector and the built-in byte and string converters.
     *
     * @return a new client
     */
    static RestClient create() {
        return builder().build();
    }

    /**
     * Starts a builder for a client with the default JDK connector.
     *
     * @return a new builder
     */
    static Builder builder() {
        return new DefaultRestClient.ClientBuilder();
    }

    /**
     * Starts a request with the given HTTP method.
     *
     * @param method an HTTP method token
     * @return a request specification
     */
    RequestSpec method(String method);

    /**
     * Starts a {@code GET} request.
     *
     * @return a request specification
     */
    default RequestSpec get() {
        return method("GET");
    }

    /**
     * Starts a {@code HEAD} request.
     *
     * @return a request specification
     */
    default RequestSpec head() {
        return method("HEAD");
    }

    /**
     * Starts a {@code POST} request.
     *
     * @return a request specification
     */
    default RequestSpec post() {
        return method("POST");
    }

    /**
     * Starts a {@code PUT} request.
     *
     * @return a request specification
     */
    default RequestSpec put() {
        return method("PUT");
    }

    /**
     * Starts a {@code PATCH} request.
     *
     * @return a request specification
     */
    default RequestSpec patch() {
        return method("PATCH");
    }

    /**
     * Starts a {@code DELETE} request.
     *
     * @return a request specification
     */
    default RequestSpec delete() {
        return method("DELETE");
    }

    /**
     * Starts an {@code OPTIONS} request.
     *
     * @return a request specification
     */
    default RequestSpec options() {
        return method("OPTIONS");
    }

    /**
     * Closes this client and its owned connector. Supplied connectors and converters stay open.
     */
    @Override
    void close();

    /**
     * Builds a {@link RestClient}. Builders are not thread-safe.
     */
    interface Builder {

        /**
         * Sets the base URL resolved against relative request URIs.
         *
         * @param baseUrl an absolute HTTP(S) URI without a fragment
         * @return this builder
         */
        Builder baseUrl(String baseUrl);

        /**
         * Adds a default header applied to every request.
         *
         * @param name header name
         * @param values header values
         * @return this builder
         */
        Builder defaultHeader(String name, String... values);

        /**
         * Adds an interceptor to the request/response execution chain. Interceptors run in
         * registration order for every request and may modify the request or returned response.
         *
         * @param interceptor interceptor to apply
         * @return this builder
         */
        Builder requestInterceptor(RequestInterceptor interceptor);

        /**
         * Sets the default request timeout.
         *
         * @param timeout a positive duration
         * @return this builder
         */
        Builder requestTimeout(Duration timeout);

        /**
         * Supplies a borrowed connector. Its lifecycle remains the application's responsibility.
         *
         * @param connector the connector to use
         * @return this builder
         */
        Builder connector(HttpClientConnector connector);

        /**
         * Mutates the ordered converter list. It initially contains the byte converter, then the
         * string converter. The first matching converter wins.
         *
         * @param configurer consumer of the live converter list
         * @return this builder
         */
        Builder messageConverters(Consumer<List<HttpMessageConverter>> configurer);

        /**
         * Adds a status handler applied by {@link RequestSpec#retrieve()} after request-level handlers.
         *
         * @param predicate statuses this handler accepts
         * @param handler handler invoked when the predicate matches
         * @return this builder
         */
        Builder defaultStatusHandler(IntPredicate predicate, StatusHandler handler);

        /**
         * Builds the client.
         *
         * @return a new client
         */
        RestClient build();
    }

    /**
     * Header configuration view. Reads return an immutable snapshot; use the mutation methods
     * to change values.
     */
    interface HeadersSpec {

        /**
         * @return an immutable snapshot of the current headers
         */
        HttpHeaders headers();

        /**
         * Appends header values.
         *
         * @param name header name
         * @param values values to append
         * @return this specification
         */
        HeadersSpec header(String name, String... values);

        /**
         * Replaces the values for a header. Passing no values removes the header.
         *
         * @param name header name
         * @param values replacement values
         * @return this specification
         */
        HeadersSpec setHeader(String name, String... values);

        /**
         * Removes a header.
         *
         * @param name header name
         * @return this specification
         */
        HeadersSpec removeHeader(String name);
    }

    /**
     * Mutable request metadata exposed to a {@link RequestInterceptor}.
     */
    interface RequestInterceptorSpec extends HeadersSpec {

        /**
         * @return the current HTTP method
         */
        String method();

        /**
         * Replaces the HTTP method.
         *
         * @param method an HTTP method token
         * @return this specification
         */
        RequestInterceptorSpec method(String method);

        /**
         * @return the current absolute request URI
         */
        URI uri();

        /**
         * Replaces the request URI.
         *
         * @param uri an absolute HTTP(S) URI
         * @return this specification
         */
        RequestInterceptorSpec uri(URI uri);

        @Override
        RequestInterceptorSpec header(String name, String... values);

        @Override
        RequestInterceptorSpec setHeader(String name, String... values);

        @Override
        RequestInterceptorSpec removeHeader(String name);
    }

    /**
     * Intercepts a request and its response. An interceptor can modify request metadata, delegate
     * to the next interceptor, and inspect or replace the returned response. Returning without
     * calling {@code execution.execute()} short-circuits the transport. If an interceptor throws
     * after execution, it must close any response it received.
     * Implementations must be thread-safe when their client is shared between threads.
     */
    @FunctionalInterface
    interface RequestInterceptor {

        /**
         * Intercepts the request and downstream response.
         *
         * @param request mutable request metadata
         * @param execution executes the next interceptor or connector
         * @return the response to return to the caller
         * @throws IOException when request or response processing fails
         * @throws InterruptedException when the calling thread is interrupted
         */
        StreamingClientHttpResponse intercept(RequestInterceptorSpec request, RequestExecution execution)
                throws IOException, InterruptedException;
    }

    /**
     * Continues a request through the remaining interceptors and connector.
     */
    @FunctionalInterface
    interface RequestExecution {

        /**
         * Executes the downstream request chain.
         *
         * @return the live response
         * @throws IOException when transport fails
         * @throws InterruptedException when the calling thread is interrupted
         */
        StreamingClientHttpResponse execute() throws IOException, InterruptedException;
    }

    /**
     * A request that has not been executed. Request specifications are not thread-safe.
     */
    interface RequestSpec extends HeadersSpec {

        /**
         * Sets an absolute or base-relative URI.
         *
         * @param uri request URI
         * @return this specification
         */
        RequestSpec uri(URI uri);

        /**
         * Expands {@code {name}} placeholders in order.
         *
         * @param template URI template
         * @param variables values substituted from left to right
         * @return this specification
         */
        RequestSpec uri(String template, Object... variables);

        /**
         * Expands {@code {name}} placeholders from the map.
         *
         * @param template URI template
         * @param variables values keyed by placeholder name
         * @return this specification
         */
        RequestSpec uri(String template, Map<String, ?> variables);

        /**
         * Builds a URI using a fluent builder. The result is resolved against the configured
         * base URL using the same rules as {@link #uri(URI)}.
         *
         * @param builder function that builds the URI
         * @return this specification
         */
        RequestSpec uri(Function<UriBuilder, URI> builder);

        /**
         * Adds a request header.
         *
         * @param name header name
         * @param values header values
         * @return this specification
         */
        @Override
        RequestSpec header(String name, String... values);

        /**
         * Configures request headers through this request's mutable header spec.
         *
         * @param headersConsumer configures request headers
         * @return this specification
         */
        RequestSpec headers(Consumer<HeadersSpec> headersConsumer);

        @Override
        RequestSpec setHeader(String name, String... values);

        @Override
        RequestSpec removeHeader(String name);

        /**
         * Sets the {@code Accept} header.
         *
         * @param mediaTypes accepted media types
         * @return this specification
         */
        RequestSpec accept(String... mediaTypes);

        /**
         * Sets the {@code Content-Type} header.
         *
         * @param mediaType request media type
         * @return this specification
         */
        RequestSpec contentType(String mediaType);

        /**
         * Overrides the request timeout for this call.
         *
         * @param timeout a positive duration
         * @return this specification
         */
        RequestSpec timeout(Duration timeout);

        /**
         * Sets the request body. The declared type is {@code body.getClass()}.
         *
         * @param body request body, never {@code null}
         * @return this specification
         */
        RequestSpec body(Object body);

        /**
         * Sets the request body and the class presented to message converters.
         *
         * @param body request body, never {@code null}
         * @param declaredType type used for converter selection
         * @return this specification
         */
        RequestSpec body(Object body, Class<?> declaredType);

        /**
         * Sets a request body supplied as a stream. The supplier must return a fresh stream for
         * each send attempt; the connector closes each stream after sending.
         *
         * @param bodySupplier opens the request body stream
         * @return this specification
         */
        RequestSpec streamBody(Supplier<? extends InputStream> bodySupplier);

        /**
         * Sets a request body supplied as a stream with a known exact length.
         *
         * @param bodySupplier opens the request body stream
         * @param contentLength exact number of bytes produced by each stream, including zero
         * @return this specification
         */
        RequestSpec streamBody(Supplier<? extends InputStream> bodySupplier, long contentLength);

        /**
         * Sets the request body and its parameterized type for message converters.
         *
         * @param body request body, never {@code null}
         * @param declaredType type used for converter selection
         * @param <T> body type
         * @return this specification
         */
        <T> RequestSpec body(T body, TypeReference<T> declaredType);

        /**
         * Creates a response specification without executing the request.
         *
         * @return a response specification
         */
        ResponseSpec retrieve();

        /**
         * Executes immediately without applying retrieve's status handlers.
         *
         * @param exchange function that reads the buffered response
         * @param <T> result type
         * @return the exchange result
         */
        <T> T exchange(ExchangeFunction<T> exchange);
    }

    /**
     * A response specification. Terminal methods execute the request.
     */
    interface ResponseSpec {

        /**
         * Handles a matching status before the builder's default handlers. A handler that returns
         * normally suppresses the default status exception.
         *
         * @param predicate statuses this handler accepts
         * @param handler handler invoked when the predicate matches
         * @return this specification
         */
        ResponseSpec onStatus(IntPredicate predicate, StatusHandler handler);

        /**
         * Executes the request and converts the body.
         *
         * @param type expected body type
         * @param <T> body type
         * @return the converted body, or {@code null} when the body is empty; for
         * {@code InputStream.class}, the live response stream, which the caller must close
         */
        <T> T body(Class<T> type);

        /**
         * Executes the request and converts the body to the parameterized type.
         *
         * @param type expected body type
         * @param <T> body type
         * @return the converted body, or {@code null} when the body is empty; if the captured
         * type is {@code InputStream}, the caller must close the returned stream
         */
        <T> T body(TypeReference<T> type);

        /**
         * Executes the request and returns status, headers, and the converted body.
         *
         * @param type expected body type
         * @param <T> body type
         * @return the response entity; close its body when the requested type is
         * {@code InputStream.class}
         */
        <T> ResponseEntity<T> toEntity(Class<T> type);

        /**
         * Executes the request and returns status, headers, and the parameterized body.
         *
         * @param type expected body type
         * @param <T> body type
         * @return the response entity; close its body if it is an {@code InputStream}
         */
        <T> ResponseEntity<T> toEntity(TypeReference<T> type);

        /**
         * Executes the request and returns status and headers without converting a body.
         *
         * @return a bodiless response entity
         */
        ResponseEntity<Void> toBodilessEntity();
    }

    /**
     * Buffered response view for status handlers and exchange callbacks. Reads are repeatable.
     */
    interface Response {

        /**
         * @return the HTTP status code
         */
        int statusCode();

        /**
         * @return response headers
         */
        HttpHeaders headers();

        /**
         * @return a copy of the buffered body
         */
        byte[] bytes();

        /**
         * Converts the buffered body.
         *
         * @param type expected body type
         * @param <T> body type
         * @return the converted body
         */
        <T> T body(Class<T> type);

        /**
         * Converts the buffered body to the parameterized type.
         *
         * @param type expected body type
         * @param <T> body type
         * @return the converted body
         */
        <T> T body(TypeReference<T> type);
    }

    /**
     * Handles one response status. Returning normally suppresses the default status exception.
     */
    @FunctionalInterface
    interface StatusHandler {

        /**
         * Handles the buffered response.
         *
         * @param request the encoded request
         * @param response the buffered response
         */
        void handle(ClientHttpRequest request, Response response);
    }

    /**
     * Reads a buffered response from {@link RequestSpec#exchange(ExchangeFunction)}.
     *
     * @param <T> result type
     */
    @FunctionalInterface
    interface ExchangeFunction<T> {

        /**
         * Reads the buffered response.
         *
         * @param request the encoded request
         * @param response the buffered response
         * @return the exchange result
         */
        T exchange(ClientHttpRequest request, Response response);
    }
}
