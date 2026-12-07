package io.github.fludakit.rest;

import io.github.fludakit.rest.connector.ClientHttpRequest;
import io.github.fludakit.rest.connector.ClientHttpResponse;
import io.github.fludakit.rest.connector.HttpClientConnector;
import io.github.fludakit.rest.connector.JdkHttpClientConnector;
import io.github.fludakit.rest.converter.ByteArrayHttpMessageConverter;
import io.github.fludakit.rest.converter.HttpInputMessage;
import io.github.fludakit.rest.converter.HttpMessageConverter;
import io.github.fludakit.rest.converter.HttpOutputMessage;
import io.github.fludakit.rest.converter.StringHttpMessageConverter;

import java.io.IOException;
import java.lang.reflect.Type;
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
import java.util.function.IntPredicate;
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
    private final List<StatusRule> statusRules;
    private final AtomicBoolean closed = new AtomicBoolean();

    private DefaultRestClient(ClientBuilder builder) {
        baseUrl = builder.baseUrl;
        defaults = new HttpHeaders(builder.headers);
        timeout = builder.timeout;
        converters = List.copyOf(builder.converters);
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
        private Type bodyType;

        Request(String method) {
            this.method = method;
        }

        @Override
        public RequestSpec uri(URI uri) {
            this.uri = Objects.requireNonNull(uri, "uri");
            return this;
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
            return body(body, body.getClass());
        }

        @Override
        public RequestSpec body(Object body, Type declaredType) {
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(declaredType, "declaredType");
            Class<?> raw = RequestTypes.rawClass(declaredType);
            if (raw != null && !RequestTypes.boxed(raw).isInstance(body)) {
                throw new IllegalArgumentException("Body does not match declared type " + declaredType.getTypeName());
            }
            this.body = body instanceof byte[] bytes ? bytes.clone() : body;
            bodyType = declaredType;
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
            return exchange.exchange(request, execute(request));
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
            var output = new HttpOutputMessage(new HttpHeaders(combined));
            if (body != null) {
                try {
                    String contentType = output.headers().first("Content-Type");
                    MediaType mediaType = contentType == null ? null : MediaType.parse(contentType);
                    HttpMessageConverter selected = null;
                    for (var converter : converters) {
                        if (converter.canWrite(bodyType, mediaType)) {
                            selected = converter;
                            break;
                        }
                    }
                    if (selected == null) {
                        throw new IllegalArgumentException(
                                "No writer for " + bodyType.getTypeName() + " and " + mediaType);
                    }
                    if (mediaType == null) {
                        output.header("Content-Type", selected.defaultContentType(bodyType).toString());
                    }
                    selected.write(body, bodyType, output);
                } catch (IOException | RuntimeException exception) {
                    throw conversion("Could not encode request body", exception);
                }
            }
            return new ClientHttpRequest(method, target, output.headers(), output.bytes(), requestTimeout);
        }
    }

    private Response execute(ClientHttpRequest request) {
        checkOpen();
        try {
            return new BufferedResponse(connector.execute(request), request.method());
        } catch (HttpTimeoutException exception) {
            throw new RestClientException(RestClientException.Code.TIMEOUT, "HTTP request timed out", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new RestClientException(RestClientException.Code.INTERRUPTED, "HTTP request interrupted", exception);
        } catch (IOException exception) {
            throw new RestClientException(RestClientException.Code.TRANSPORT, "HTTP transport failed", exception);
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
            Response response = execute(encoded);
            for (var rule : handlers) {
                if (rule.predicate.test(response.statusCode())) {
                    rule.handler.handle(encoded, response);
                    return response;
                }
            }
            for (var rule : statusRules) {
                if (rule.predicate.test(response.statusCode())) {
                    rule.handler.handle(encoded, response);
                    return response;
                }
            }
            if (response.statusCode() >= 400) {
                throw new RestClientException(
                        new ResponseEntity<>(response.statusCode(), response.headers(), response.bytes()));
            }
            return response;
        }

        @Override
        public <T> T body(Class<T> type) {
            Objects.requireNonNull(type, "type");
            return response().body(type);
        }

        @Override
        public <T> T body(Type type) {
            Objects.requireNonNull(type, "type");
            return response().body(type);
        }

        @Override
        public <T> List<T> bodyList(Class<T> elementType) {
            return body(RequestTypes.listType(elementType));
        }

        @Override
        public <T> ResponseEntity<T> toEntity(Class<T> type) {
            return toEntity((Type) type);
        }

        @Override
        public <T> ResponseEntity<T> toEntity(Type type) {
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
            status = response.statusCode();
            byte[] bytes = method.equalsIgnoreCase("HEAD") || status == 204 || status == 304
                    ? new byte[0]
                    : response.body();
            input = new HttpInputMessage(response.headers(), bytes);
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
            return body((Type) type);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T body(Type type) {
            Objects.requireNonNull(type, "type");
            if (type == Void.class || type == void.class) {
                return null;
            }
            if (empty) {
                if (type == byte[].class) {
                    return (T) new byte[0];
                }
                if (RequestTypes.rawClass(type) == List.class) {
                    return (T) List.of();
                }
                return null;
            }
            try {
                String contentType = headers().first("Content-Type");
                MediaType mediaType = contentType == null
                        ? MediaType.APPLICATION_OCTET_STREAM
                        : MediaType.parse(contentType);
                for (var converter : converters) {
                    if (converter.canRead(type, mediaType)) {
                        Object result = converter.read(type, input);
                        Class<?> raw = RequestTypes.rawClass(type);
                        if (result != null && raw != null) {
                            result = RequestTypes.boxed(raw).cast(result);
                        }
                        return (T) result;
                    }
                }
                throw new IllegalArgumentException("No reader for " + type.getTypeName() + " and " + mediaType);
            } catch (IOException | RuntimeException exception) {
                throw conversion("Could not decode response as " + type.getTypeName(), exception);
            }
        }

        @Override
        public <T> List<T> bodyList(Class<T> elementType) {
            List<T> result = body(RequestTypes.listType(elementType));
            return result == null ? List.of() : result;
        }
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
}
