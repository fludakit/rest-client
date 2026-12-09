package io.github.fludakit.rest;

import io.github.fludakit.rest.connector.ClientHttpRequest;
import io.github.fludakit.rest.connector.ClientHttpResponse;
import io.github.fludakit.rest.connector.HttpClientConnector;
import io.github.fludakit.rest.connector.JdkHttpClientConnector;
import io.github.fludakit.rest.connector.StreamingClientHttpResponse;
import io.github.fludakit.rest.converter.ByteArrayHttpMessageConverter;
import io.github.fludakit.rest.converter.HttpInputMessage;
import io.github.fludakit.rest.converter.HttpMessageConverter;
import io.github.fludakit.rest.converter.HttpOutputMessage;
import io.github.fludakit.rest.converter.GenericHttpMessageConverter;
import io.github.fludakit.rest.converter.StringHttpMessageConverter;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Package-private {@link RestClient}. Owns a JDK connector only when the builder did not supply one.
 */
final class DefaultRestClient implements RestClient {

    private static final Pattern HTTP_METHOD = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");

    private final URI baseUrl;
    private final HttpHeaders defaults;
    private final Duration timeout;
    private final HttpClientConnector connector;
    private final boolean owned;
    private final List<HttpMessageConverter> converters;
    private final List<RequestInterceptor> requestInterceptors;
    private final List<StatusRule> statusRules;
    private final AtomicBoolean closed = new AtomicBoolean();

    private DefaultRestClient(ClientBuilder builder) {
        baseUrl = builder.baseUrl;
        defaults = new HttpHeaders(builder.headers);
        timeout = builder.timeout;
        converters = List.copyOf(builder.converters);
        requestInterceptors = List.copyOf(builder.requestInterceptors);
        statusRules = List.copyOf(builder.statusRules);
        owned = builder.connector == null;
        connector = owned ? new JdkHttpClientConnector() : builder.connector;
    }

    @Override
    public RequestSpec method(String method) {
        checkOpen();
        if (method == null || !HTTP_METHOD.matcher(method).matches()) {
            throw new IllegalArgumentException("Invalid HTTP method: " + method);
        }
        return new Request(method);
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true) && owned) {
            connector.close();
        }
    }

    private void checkOpen() {
        if (closed.get()) {
            throw new RestClientException(RestClientException.Code.CLOSED, "REST client is closed", null);
        }
    }

    static final class ClientBuilder implements Builder {

        private URI baseUrl;
        private final Map<String, List<String>> headers = headerMap();
        private Duration timeout;
        private HttpClientConnector connector;
        private final List<HttpMessageConverter> converters = new ArrayList<>(List.of(
                new ByteArrayHttpMessageConverter(), new StringHttpMessageConverter()));
        private final List<RequestInterceptor> requestInterceptors = new ArrayList<>();
        private final List<StatusRule> statusRules = new ArrayList<>();

        @Override
        public Builder baseUrl(String baseUrl) {
            URI uri = URI.create(Objects.requireNonNull(baseUrl, "baseUrl"));
            new ClientHttpRequest("GET", uri, HttpHeaders.empty(), new byte[0], null);
            this.baseUrl = uri;
            return this;
        }

        @Override
        public Builder defaultHeader(String name, String... values) {
            append(headers, name, values);
            return this;
        }

        @Override
        public Builder requestInterceptor(RequestInterceptor interceptor) {
            requestInterceptors.add(Objects.requireNonNull(interceptor, "interceptor"));
            return this;
        }

        @Override
        public Builder requestTimeout(Duration timeout) {
            this.timeout = positive(timeout);
            return this;
        }

        @Override
        public Builder connector(HttpClientConnector connector) {
            this.connector = Objects.requireNonNull(connector, "connector");
            return this;
        }

        @Override
        public Builder messageConverters(Consumer<List<HttpMessageConverter>> configurer) {
            Objects.requireNonNull(configurer, "configurer").accept(converters);
            return this;
        }

        @Override
        public Builder defaultStatusHandler(IntPredicate predicate, StatusHandler handler) {
            statusRules.add(new StatusRule(predicate, handler));
            return this;
        }

        @Override
        public RestClient build() {
            return new DefaultRestClient(this);
        }
    }

    private final class Request implements RequestSpec {

        private final String method;
        private URI uri;
        private final Map<String, List<String>> headers = headerMap();
        private Duration requestTimeout = timeout;
        private Object body;
        private Class<?> bodyClass;
        private TypeReference<?> bodyType;
        private Supplier<? extends InputStream> streamingBody;
        private long streamingContentLength = -1;

        Request(String method) {
            this.method = method;
        }

        @Override
        public RequestSpec uri(URI uri) {
            this.uri = Objects.requireNonNull(uri, "uri");
            return this;
        }

        @Override
        public RequestSpec uri(Function<UriBuilder, URI> builder) {
            Objects.requireNonNull(builder, "builder");
            UriBuilder uri = UriBuilder.create();
            return uri(builder.apply(uri));
        }

        @Override
        public RequestSpec uri(String template, Object... variables) {
            Objects.requireNonNull(variables, "variables");
            int[] index = {0};
            URI expanded = RequestTypes.expand(template, name -> {
                if (index[0] >= variables.length) {
                    throw new IllegalArgumentException("Missing URI variable: " + name);
                }
                return variables[index[0]++];
            });
            if (index[0] != variables.length) {
                throw new IllegalArgumentException("Too many URI variables");
            }
            return uri(expanded);
        }

        @Override
        public RequestSpec uri(String template, Map<String, ?> variables) {
            Objects.requireNonNull(variables, "variables");
            return uri(RequestTypes.expand(template, name -> {
                if (!variables.containsKey(name)) {
                    throw new IllegalArgumentException("Missing URI variable: " + name);
                }
                return variables.get(name);
            }));
        }

        @Override
        public RequestSpec header(String name, String... values) {
            append(headers, name, values);
            return this;
        }

        @Override
        public HttpHeaders headers() {
            return new HttpHeaders(headers);
        }

        @Override
        public RequestSpec headers(Consumer<HeadersSpec> headersConsumer) {
            Objects.requireNonNull(headersConsumer, "headersConsumer").accept(this);
            return this;
        }

        @Override
        public RequestSpec setHeader(String name, String... values) {
            replace(headers, name, values);
            return this;
        }

        @Override
        public RequestSpec removeHeader(String name) {
            remove(headers, name);
            return this;
        }

        @Override
        public RequestSpec accept(String... mediaTypes) {
            Arrays.stream(mediaTypes).forEach(MediaType::parse);
            headers.put("Accept", List.of(String.join(", ", mediaTypes)));
            return this;
        }

        @Override
        public RequestSpec contentType(String mediaType) {
            headers.put("Content-Type", List.of(MediaType.parse(mediaType).toString()));
            return this;
        }

        @Override
        public RequestSpec timeout(Duration timeout) {
            requestTimeout = positive(timeout);
            return this;
        }

        @Override
        public RequestSpec body(Object body) {
            Objects.requireNonNull(body, "body");
            return setBody(body, body.getClass(), null);
        }

        @Override
        public RequestSpec body(Object body, Class<?> declaredType) {
            return setBody(body, Objects.requireNonNull(declaredType, "declaredType"), null);
        }

        @Override
        public <T> RequestSpec body(T body, TypeReference<T> declaredType) {
            TypeReference<T> type = Objects.requireNonNull(declaredType, "declaredType");
            return setBody(body, type.getRawType(), type);
        }

        @Override
        public RequestSpec streamBody(Supplier<? extends InputStream> bodySupplier) {
            return setStreamingBody(bodySupplier, -1);
        }

        @Override
        public RequestSpec streamBody(Supplier<? extends InputStream> bodySupplier, long contentLength) {
            if (contentLength < 0) {
                throw new IllegalArgumentException("contentLength must be non-negative");
            }
            return setStreamingBody(bodySupplier, contentLength);
        }

        private RequestSpec setStreamingBody(Supplier<? extends InputStream> bodySupplier, long contentLength) {
            streamingBody = Objects.requireNonNull(bodySupplier, "bodySupplier");
            streamingContentLength = contentLength;
            body = null;
            bodyClass = null;
            bodyType = null;
            return this;
        }

        private RequestSpec setBody(Object body, Class<?> declaredClass, TypeReference<?> declaredType) {
            Objects.requireNonNull(body, "body");
            if (!RequestTypes.boxed(declaredClass).isInstance(body)) {
                throw new IllegalArgumentException("Body does not match declared type "
                        + (declaredType == null ? declaredClass.getTypeName() : declaredType.getType().getTypeName()));
            }
            this.body = body instanceof byte[] bytes ? bytes.clone() : body;
            bodyClass = declaredClass;
            bodyType = declaredType;
            streamingBody = null;
            streamingContentLength = -1;
            return this;
        }

        @Override
        public ResponseSpec retrieve() {
            return new Retrieval(this);
        }

        @Override
        public <T> T exchange(ExchangeFunction<T> exchange) {
            Objects.requireNonNull(exchange, "exchange");
            ClientHttpRequest request = prepare();
            ExecutedResponse response = execute(request);
            return exchange.exchange(response.request(), response.response());
        }

        private ClientHttpRequest prepare() {
            checkOpen();
            if (uri == null) {
                throw new IllegalStateException("Request URI is required");
            }
            URI target = baseUrl == null ? uri : baseUrl.resolve(uri);
            var combined = headerMap();
            combined.putAll(defaults.asMap());
            combined.putAll(headers);
            if (streamingBody != null) {
                if (!combined.containsKey("Content-Type")) {
                    combined.put("Content-Type", List.of(MediaType.APPLICATION_OCTET_STREAM.toString()));
                }
                return ClientHttpRequest.streaming(method, target, new HttpHeaders(combined), streamingBody,
                        streamingContentLength, requestTimeout);
            }
            var output = new HttpOutputMessage(new HttpHeaders(combined));
            if (body != null) {
                try {
                    String contentType = output.headers().first("Content-Type");
                    MediaType mediaType = contentType == null ? null : MediaType.parse(contentType);
                    HttpMessageConverter selected = null;
                    for (var converter : converters) {
                        boolean canWrite = bodyType != null && converter instanceof GenericHttpMessageConverter generic
                                ? generic.canWrite(bodyType, mediaType)
                                : converter.canWrite(bodyClass, mediaType);
                        if (canWrite) {
                            selected = converter;
                            break;
                        }
                    }
                    if (selected == null) {
                        throw new IllegalArgumentException(
                                "No writer for " + bodyTypeName() + " and " + mediaType);
                    }
                    if (mediaType == null) {
                        MediaType defaultType = bodyType != null && selected instanceof GenericHttpMessageConverter generic
                                ? generic.defaultContentType(bodyType)
                                : selected.defaultContentType(bodyClass);
                        output.header("Content-Type", defaultType.toString());
                    }
                    if (bodyType != null && selected instanceof GenericHttpMessageConverter generic) {
                        generic.write(body, bodyType, output);
                    } else {
                        selected.write(body, bodyClass, output);
                    }
                } catch (IOException | RuntimeException exception) {
                    throw conversion("Could not encode request body", exception);
                }
            }
            return new ClientHttpRequest(method, target, output.headers(), output.bytes(), requestTimeout);
        }

        private String bodyTypeName() {
            return bodyType == null ? bodyClass.getTypeName() : bodyType.getType().getTypeName();
        }
    }

    private ExecutedResponse execute(ClientHttpRequest request) {
        ExecutedStreamingResponse response = executeStreaming(request);
        return new ExecutedResponse(response.request(), buffer(response.response()));
    }

    private ExecutedStreamingResponse executeStreaming(ClientHttpRequest request) {
        checkOpen();
        try {
            MutableRequest mutable = new MutableRequest(request);
            StreamingClientHttpResponse response = invokeInterceptors(0, mutable);
            ClientHttpRequest executedRequest = mutable.executedRequest == null
                    ? mutable.toRequest()
                    : mutable.executedRequest;
            String method = mutable.executedRequest == null ? mutable.method : mutable.executedRequest.method();
            return new ExecutedStreamingResponse(executedRequest,
                    new StreamingResponse(Objects.requireNonNull(response, "interceptor response"), method));
        } catch (HttpTimeoutException exception) {
            throw new RestClientException(RestClientException.Code.TIMEOUT, "HTTP request timed out", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new RestClientException(RestClientException.Code.INTERRUPTED, "HTTP request interrupted", exception);
        } catch (IOException exception) {
            throw new RestClientException(RestClientException.Code.TRANSPORT, "HTTP transport failed", exception);
        }
    }

    private StreamingClientHttpResponse invokeInterceptors(int index, MutableRequest request)
            throws IOException, InterruptedException {
        if (index == requestInterceptors.size()) {
            ClientHttpRequest encoded = request.toRequest();
            request.executedRequest = encoded;
            return connector.executeStreaming(encoded);
        }

        var downstreamResponses = new ArrayList<StreamingClientHttpResponse>();
        try {
            StreamingClientHttpResponse response = requestInterceptors.get(index).intercept(request, () -> {
                StreamingClientHttpResponse downstream = invokeInterceptors(index + 1, request);
                downstreamResponses.add(downstream);
                return downstream;
            });
            return Objects.requireNonNull(response, "request interceptor returned null");
        } catch (IOException | InterruptedException | RuntimeException | Error failure) {
            downstreamResponses.forEach(response -> closeAfterFailure(response, failure));
            throw failure;
        }
    }

    private static final class MutableRequest implements RequestInterceptorSpec {

        private final ClientHttpRequest original;
        private final Map<String, List<String>> headers = headerMap();
        private String method;
        private URI uri;
        private ClientHttpRequest executedRequest;

        MutableRequest(ClientHttpRequest original) {
            this.original = original;
            method = original.method();
            uri = original.uri();
            headers.putAll(original.headers().asMap());
        }

        @Override
        public String method() {
            return method;
        }

        @Override
        public RequestInterceptorSpec method(String method) {
            if (method == null || !HTTP_METHOD.matcher(method).matches()) {
                throw new IllegalArgumentException("Invalid HTTP method: " + method);
            }
            this.method = method;
            return this;
        }

        @Override
        public URI uri() {
            return uri;
        }

        @Override
        public RequestInterceptorSpec uri(URI uri) {
            this.uri = Objects.requireNonNull(uri, "uri");
            return this;
        }

        @Override
        public HttpHeaders headers() {
            return new HttpHeaders(headers);
        }

        @Override
        public RequestInterceptorSpec header(String name, String... values) {
            append(headers, name, values);
            return this;
        }

        @Override
        public RequestInterceptorSpec setHeader(String name, String... values) {
            replace(headers, name, values);
            return this;
        }

        @Override
        public RequestInterceptorSpec removeHeader(String name) {
            remove(headers, name);
            return this;
        }

        ClientHttpRequest toRequest() {
            return original.withMetadata(method, uri, new HttpHeaders(headers));
        }
    }

    private final class Retrieval implements ResponseSpec {

        private final Request request;
        private final List<StatusRule> handlers = new ArrayList<>();

        Retrieval(Request request) {
            this.request = request;
        }

        @Override
        public ResponseSpec onStatus(IntPredicate predicate, StatusHandler handler) {
            handlers.add(new StatusRule(predicate, handler));
            return this;
        }

        private Response response() {
            ClientHttpRequest encoded = request.prepare();
            ExecutedStreamingResponse executed = executeStreaming(encoded);
            encoded = executed.request();
            StreamingResponse response = executed.response();
            try {
                for (var rule : handlers) {
                    if (rule.predicate.test(response.statusCode())) {
                        BufferedResponse buffered = buffer(response);
                        rule.handler.handle(encoded, buffered);
                        return buffered;
                    }
                }
                for (var rule : statusRules) {
                    if (rule.predicate.test(response.statusCode())) {
                        BufferedResponse buffered = buffer(response);
                        rule.handler.handle(encoded, buffered);
                        return buffered;
                    }
                }
                if (response.statusCode() >= 400) {
                    BufferedResponse buffered = buffer(response);
                    throw new RestClientException(new ResponseEntity<>(
                            buffered.statusCode(), buffered.headers(), buffered.bytes()));
                }
                return response;
            } catch (RuntimeException | Error failure) {
                closeAfterFailure(response, failure);
                throw failure;
            }
        }

        @Override
        public <T> T body(Class<T> type) {
            Objects.requireNonNull(type, "type");
            return response().body(type);
        }

        @Override
        public <T> T body(TypeReference<T> type) {
            Objects.requireNonNull(type, "type");
            return response().body(type);
        }

        @Override
        public <T> ResponseEntity<T> toEntity(Class<T> type) {
            Objects.requireNonNull(type, "type");
            Response response = response();
            return new ResponseEntity<>(response.statusCode(), response.headers(), response.body(type));
        }

        @Override
        public <T> ResponseEntity<T> toEntity(TypeReference<T> type) {
            Objects.requireNonNull(type, "type");
            Response response = response();
            return new ResponseEntity<>(response.statusCode(), response.headers(), response.body(type));
        }

        @Override
        public ResponseEntity<Void> toBodilessEntity() {
            return toEntity(Void.class);
        }
    }

    private final class BufferedResponse implements Response {

        private final int status;
        private final HttpInputMessage input;
        private final boolean empty;

        BufferedResponse(ClientHttpResponse response, String method) {
            this(response.statusCode(), response.headers(),
                    method.equalsIgnoreCase("HEAD") || response.statusCode() == 204 || response.statusCode() == 304
                            ? new byte[0] : response.body());
        }

        BufferedResponse(int status, HttpHeaders headers, byte[] bytes) {
            this.status = status;
            input = new HttpInputMessage(headers, bytes);
            empty = bytes.length == 0;
        }

        @Override
        public int statusCode() {
            return status;
        }

        @Override
        public HttpHeaders headers() {
            return input.headers();
        }

        @Override
        public byte[] bytes() {
            return input.bytes();
        }

        @Override
        public <T> T body(Class<T> type) {
            return DefaultRestClient.this.decode(type, null, input, empty);
        }

        @Override
        public <T> T body(TypeReference<T> type) {
            TypeReference<T> declaredType = Objects.requireNonNull(type, "type");
            return DefaultRestClient.this.decode(declaredType.getRawType(), declaredType, input, empty);
        }
    }

    private final class StreamingResponse implements Response {

        private final StreamingClientHttpResponse response;
        private final String method;

        StreamingResponse(StreamingClientHttpResponse response, String method) {
            this.response = response;
            this.method = method;
        }

        @Override
        public int statusCode() {
            return response.statusCode();
        }

        @Override
        public HttpHeaders headers() {
            return response.headers();
        }

        @Override
        public byte[] bytes() {
            if (isEmpty()) {
                closeResponse();
                return new byte[0];
            }
            try (response) {
                return response.body().readAllBytes();
            } catch (IOException exception) {
                throw transportReadFailure(exception);
            }
        }

        @Override
        public <T> T body(Class<T> type) {
            return body(type, null);
        }

        @Override
        public <T> T body(TypeReference<T> type) {
            TypeReference<T> declaredType = Objects.requireNonNull(type, "type");
            return body(declaredType.getRawType(), declaredType);
        }

        @SuppressWarnings("unchecked")
        private <T> T body(Class<?> bodyClass, TypeReference<?> bodyType) {
            if (isEmpty()) {
                closeResponse();
                return decode(bodyClass, bodyType, new HttpInputMessage(headers(), new byte[0]), true);
            }
            if (bodyClass == InputStream.class) {
                return (T) new FilterInputStream(response.body()) {
                    @Override
                    public void close() throws IOException {
                        response.close();
                    }
                };
            }
            try (response) {
                return decode(bodyClass, bodyType, new HttpInputMessage(headers(), response.body()), false);
            } catch (IOException exception) {
                throw transportReadFailure(exception);
            }
        }

        private boolean isEmpty() {
            return method.equalsIgnoreCase("HEAD") || statusCode() == 204 || statusCode() == 304
                    || "0".equals(headers().first("Content-Length"));
        }

        private void closeResponse() {
            try {
                response.close();
            } catch (IOException exception) {
                throw transportReadFailure(exception);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T decode(Class<?> bodyClass, TypeReference<?> bodyType, HttpInputMessage input, boolean empty) {
        if (bodyClass == Void.class || bodyClass == void.class) {
            return null;
        }
        if (empty) {
            if (bodyClass == byte[].class) {
                return (T) new byte[0];
            }
            if (bodyClass == List.class) {
                return (T) List.of();
            }
            return null;
        }
        if (bodyClass == InputStream.class) {
            return (T) input.body();
        }
        try {
            String contentType = input.headers().first("Content-Type");
            MediaType mediaType = contentType == null
                    ? MediaType.APPLICATION_OCTET_STREAM
                    : MediaType.parse(contentType);
            for (var converter : converters) {
                boolean canRead = bodyType != null && converter instanceof GenericHttpMessageConverter generic
                        ? generic.canRead(bodyType, mediaType)
                        : converter.canRead(bodyClass, mediaType);
                if (canRead) {
                    Object result = bodyType != null && converter instanceof GenericHttpMessageConverter generic
                            ? generic.read(bodyType, input)
                            : converter.read(bodyClass, input);
                    if (result != null) {
                        result = RequestTypes.boxed(bodyClass).cast(result);
                    }
                    return (T) result;
                }
            }
            String typeName = bodyType == null ? bodyClass.getTypeName() : bodyType.getType().getTypeName();
            throw new IllegalArgumentException("No reader for " + typeName + " and " + mediaType);
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof UncheckedIOException ioException) {
                throw transportReadFailure(ioException.getCause());
            }
            String typeName = bodyType == null ? bodyClass.getTypeName() : bodyType.getType().getTypeName();
            throw conversion("Could not decode response as " + typeName, exception);
        }
    }

    private BufferedResponse buffer(StreamingResponse response) {
        try (response.response) {
            byte[] bytes = response.method.equalsIgnoreCase("HEAD")
                    || response.statusCode() == 204 || response.statusCode() == 304
                    ? new byte[0] : response.response.body().readAllBytes();
            return new BufferedResponse(response.statusCode(), response.headers(), bytes);
        } catch (IOException exception) {
            throw transportReadFailure(exception);
        }
    }

    private static void closeAfterFailure(StreamingResponse response, Throwable failure) {
        try {
            response.response.close();
        } catch (IOException closeFailure) {
            failure.addSuppressed(closeFailure);
        }
    }

    private static void closeAfterFailure(StreamingClientHttpResponse response, Throwable failure) {
        try {
            response.close();
        } catch (IOException closeFailure) {
            failure.addSuppressed(closeFailure);
        }
    }

    private static RestClientException transportReadFailure(IOException cause) {
        return new RestClientException(RestClientException.Code.TRANSPORT,
                "Failed while reading HTTP response body", cause);
    }

    private record ExecutedResponse(ClientHttpRequest request, Response response) {
    }

    private record ExecutedStreamingResponse(ClientHttpRequest request, StreamingResponse response) {
    }

    private record StatusRule(IntPredicate predicate, StatusHandler handler) {
        StatusRule {
            Objects.requireNonNull(predicate, "predicate");
            Objects.requireNonNull(handler, "handler");
        }
    }

    private static RestClientException conversion(String message, Exception cause) {
        return cause instanceof RestClientException existing
                ? existing
                : new RestClientException(RestClientException.Code.CONVERSION, message, cause);
    }

    private static Duration positive(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        return timeout;
    }

    private static Map<String, List<String>> headerMap() {
        return new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    }

    private static void append(Map<String, List<String>> headers, String name, String... values) {
        var checked = new HttpHeaders(Map.of(name, List.of(values)));
        var combined = new ArrayList<>(headers.getOrDefault(name, List.of()));
        combined.addAll(checked.get(name));
        headers.put(name, List.copyOf(combined));
    }

    private static void replace(Map<String, List<String>> headers, String name, String... values) {
        Objects.requireNonNull(values, "values");
        if (values.length == 0) {
            remove(headers, name);
            return;
        }
        HttpHeaders checked = new HttpHeaders(Map.of(name, List.of(values)));
        headers.put(name, checked.get(name));
    }

    private static void remove(Map<String, List<String>> headers, String name) {
        HttpHeaders.validateName(name);
        headers.remove(name);
    }
}
