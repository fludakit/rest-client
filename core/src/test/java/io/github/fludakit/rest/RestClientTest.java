package io.github.fludakit.rest;

import io.github.fludakit.rest.connector.ClientHttpRequest;
import io.github.fludakit.rest.connector.ClientHttpResponse;
import io.github.fludakit.rest.connector.HttpClientConnector;
import io.github.fludakit.rest.connector.StreamingClientHttpResponse;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestClientTest {

    static class RecordingConnector implements HttpClientConnector {

        final List<ClientHttpRequest> requests = new ArrayList<>();
        ClientHttpResponse response = response(200, "text/plain", "hello");
        boolean closed;

        @Override
        public ClientHttpResponse execute(ClientHttpRequest request) {
            requests.add(request);
            return response;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    static ClientHttpResponse response(int status, String contentType, String body) {
        return new ClientHttpResponse(status, new HttpHeaders(Map.of("Content-Type", List.of(contentType))),
                body.getBytes(StandardCharsets.UTF_8));
    }

    static RestClient client(HttpClientConnector connector) {
        return RestClient.builder().baseUrl("https://example.test/api/").connector(connector).build();
    }

    @Test
    void defersExecutionAndEachTerminalSendsOneRequest() {
        var connector = new RecordingConnector();
        try (var client = client(connector)) {
            var response = client.get().uri("pets").retrieve();
            assertEquals(0, connector.requests.size());
            assertEquals("hello", response.body(String.class));
            assertEquals(1, connector.requests.size());
            assertEquals(200, response.toBodilessEntity().statusCode());
            assertEquals(2, connector.requests.size());
        }
        assertFalse(connector.closed);
    }

    @Test
    void expandsVariablesWithoutLeakingReservedCharacters() {
        var connector = new RecordingConnector();
        try (var client = client(connector)) {
            client.get().uri("pets/{id}?q={q}", Map.of("id", "a/b", "q", "茶 &+")).retrieve().toBodilessEntity();
            assertEquals("https://example.test/api/pets/a%2Fb?q=%E8%8C%B6%20%26%2B",
                    connector.requests.getLast().uri().toString());
            client.get().uri("pets/{id}", "a%2Fb").retrieve().toBodilessEntity();
            assertTrue(connector.requests.getLast().uri().toString().endsWith("a%252Fb"));
            client.get().uri(URI.create("https://other.test/path")).retrieve().toBodilessEntity();
            assertEquals("other.test", connector.requests.getLast().uri().getHost());
            assertThrows(IllegalArgumentException.class, () -> client.get().uri("{id}", Map.of()));
            assertThrows(IllegalArgumentException.class, () -> client.get().uri("pets", 1));
        }
    }

    @Test
    void buildsEncodedUrisWithRepeatedQueryParameters() {
        var connector = new RecordingConnector();
        try (var client = client(connector)) {
            client.get().uri(builder -> builder
                            .path("users/")
                            .pathSegment("a/b")
                            .queryParam("q", "茶 &+")
                            .queryParam("tag", "one", "two")
                            .queryParam("empty", "")
                            .queryParam("items", List.of("x/y", "你好"))
                            .build())
                    .retrieve().toBodilessEntity();
            assertEquals(
                    "https://example.test/api/users/a%2Fb?q=%E8%8C%B6%20%26%2B&tag=one&tag=two&empty=&items=x%2Fy&items=%E4%BD%A0%E5%A5%BD",
                    connector.requests.getLast().uri().toString());

            client.get().uri(builder -> builder.pathSegment("detail").queryParam("q", "x/y").build())
                    .retrieve().toBodilessEntity();
            assertEquals("https://example.test/api/detail?q=x%2Fy",
                    connector.requests.getLast().uri().toString());

            client.get().uri(URI.create("pets/already%20built?one=a%2Fb")).retrieve().toBodilessEntity();
            assertEquals("https://example.test/api/pets/already%20built?one=a%2Fb",
                    connector.requests.getLast().uri().toString());
        }
    }

    @Test
    void copiesBuilderSettingsAndIsolatesRequests() {
        var connector = new RecordingConnector();
        var builder = RestClient.builder().baseUrl("https://example.test/").connector(connector)
                .defaultHeader("X-Tag", "default").requestTimeout(Duration.ofSeconds(10));
        try (var client = builder.build()) {
            builder.defaultHeader("X-Tag", "late").messageConverters(List::clear);
            client.post().uri("one").header("x-tag", "one").header("X-TAG", "two")
                    .timeout(Duration.ofSeconds(1)).body("payload").retrieve().body(String.class);
            var first = connector.requests.getLast();
            assertEquals(List.of("one", "two"), first.headers().get("X-Tag"));
            assertEquals(Duration.ofSeconds(1), first.timeout());
            assertEquals("text/plain", first.headers().first("Content-Type"));
            assertArrayEquals("payload".getBytes(StandardCharsets.UTF_8), first.body());
            client.get().uri("two").retrieve().body(String.class);
            var second = connector.requests.getLast();
            assertEquals(List.of("default"), second.headers().get("x-tag"));
            assertEquals(Duration.ofSeconds(10), second.timeout());
            assertEquals(0, second.body().length);
        }
    }

    @Test
    void appliesRequestInterceptorsInOrderAndAllowsRequestMutation() {
        var connector = new RecordingConnector();
        var order = new ArrayList<String>();
        ResponseEntity<String> result;
        try (var client = RestClient.builder()
                .baseUrl("https://example.test/api/")
                .defaultHeader("X-Tag", "default")
                .connector(connector)
                .requestInterceptor((request, execution) -> {
                    order.add("first");
                    assertEquals("GET", request.method());
                    assertEquals("https://example.test/api/pets", request.uri().toString());
                    request.method("PATCH")
                            .uri(URI.create("https://other.test/pets"))
                            .header("X-Order", "first");
                    var response = execution.execute();
                    var responseHeaders = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
                    responseHeaders.putAll(response.headers().asMap());
                    responseHeaders.put("X-Intercepted", List.of("yes"));
                    return response.withHeaders(new HttpHeaders(responseHeaders)).withStatusCode(202);
                })
                .requestInterceptor((request, execution) -> {
                    order.add("second");
                    assertEquals("PATCH", request.method());
                    assertEquals(List.of("default"), request.headers().get("X-Tag"));
                    request.setHeader("X-Tag", "intercepted");
                    return execution.execute();
                })
                .build()) {
            result = client.get().uri("pets")
                    .header("X-Request", "initial")
                    .headers(headers -> {
                        assertEquals(List.of("initial"), headers.headers().get("X-Request"));
                        headers.setHeader("X-Request", "yes").header("X-Request", "extra");
                    })
                    .retrieve().toEntity(String.class);
        }
        assertEquals(List.of("first", "second"), order);
        ClientHttpRequest request = connector.requests.getFirst();
        assertEquals("PATCH", request.method());
        assertEquals("https://other.test/pets", request.uri().toString());
        assertEquals(List.of("intercepted"), request.headers().get("X-Tag"));
        assertEquals(List.of("first"), request.headers().get("X-Order"));
        assertEquals(List.of("yes", "extra"), request.headers().get("X-Request"));
        assertEquals(202, result.statusCode());
        assertEquals("hello", result.body());
        assertEquals(List.of("yes"), result.headers().get("X-Intercepted"));
    }

    @Test
    void requestInterceptorFailurePreventsTransportExecution() {
        var sends = new AtomicInteger();
        var failure = new IllegalStateException("interceptor failed");
        try (var client = RestClient.builder()
                .baseUrl("https://example.test/")
                .connector(request -> {
                    sends.incrementAndGet();
                    return response(200, "text/plain", "unexpected");
                })
                .requestInterceptor((request, execution) -> {
                    throw failure;
                })
                .build()) {
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> client.get().uri("pets").retrieve().body(String.class)));
        }
        assertEquals(0, sends.get());
    }

    @Test
    void closesResponseWhenInterceptorFailsAfterExecution() {
        var closed = new AtomicInteger();
        var failure = new IllegalStateException("response processing failed");
        HttpClientConnector connector = new HttpClientConnector() {
            @Override
            public ClientHttpResponse execute(ClientHttpRequest request) {
                throw new AssertionError("Streaming execution expected");
            }

            @Override
            public StreamingClientHttpResponse executeStreaming(ClientHttpRequest request) {
                InputStream body = new ByteArrayInputStream("body".getBytes(StandardCharsets.UTF_8)) {
                    @Override
                    public void close() {
                        closed.incrementAndGet();
                    }
                };
                return new StreamingClientHttpResponse(200, HttpHeaders.empty(), body);
            }
        };
        try (var client = RestClient.builder()
                .baseUrl("https://example.test/")
                .connector(connector)
                .requestInterceptor((request, execution) -> {
                    execution.execute();
                    throw failure;
                })
                .build()) {
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> client.get().uri("pets").retrieve().body(String.class)));
        }
        assertEquals(1, closed.get());
    }

    @Test
    void requestInterceptorCanShortCircuitWithAResponse() {
        var sends = new AtomicInteger();
        try (var client = RestClient.builder()
                .baseUrl("https://example.test/")
                .connector(request -> {
                    sends.incrementAndGet();
                    return response(500, "text/plain", "should not execute");
                })
                .requestInterceptor((request, execution) -> new StreamingClientHttpResponse(
                        200,
                        new HttpHeaders(Map.of("Content-Type", List.of("text/plain"))),
                        new ByteArrayInputStream("cached".getBytes(StandardCharsets.UTF_8))))
                .build()) {
            assertEquals("cached", client.get().uri("pets").retrieve().body(String.class));
        }
        assertEquals(0, sends.get());
    }

    @Test
    void exchangeReceivesTheInterceptedRequest() {
        var connector = new RecordingConnector();
        try (var client = RestClient.builder()
                .baseUrl("https://example.test/")
                .connector(connector)
                .requestInterceptor((request, execution) -> {
                    request.method("PATCH").uri(URI.create("https://other.test/changed"));
                    return execution.execute();
                })
                .build()) {
            String result = client.get().uri("original").exchange((request, response) ->
                    request.method() + " " + request.uri());
            assertEquals("PATCH https://other.test/changed", result);
        }
        assertEquals("PATCH", connector.requests.getFirst().method());
        assertEquals("https://other.test/changed", connector.requests.getFirst().uri().toString());
    }

    @Test
    void handlesStatusInRequestThenDefaultOrderAndPreservesErrors() {
        var connector = new RecordingConnector();
        connector.response = response(422, "text/plain", "invalid");
        var handled = new AtomicInteger();
        try (var client = RestClient.builder().baseUrl("https://example.test/").connector(connector)
                .defaultStatusHandler(status -> status >= 400, (request, response) -> handled.addAndGet(10))
                .build()) {
            assertEquals("invalid", client.get().uri("/").retrieve()
                    .onStatus(status -> status == 422, (request, response) -> {
                        handled.incrementAndGet();
                        assertEquals("invalid", response.body(String.class));
                    })
                    .body(String.class));
            assertEquals(1, handled.get());
            client.get().uri("/").retrieve().toBodilessEntity();
            assertEquals(11, handled.get());
            int status = client.get().uri("/").exchange((request, response) -> response.statusCode());
            assertEquals(422, status);
            assertEquals(11, handled.get());
        }
        try (var client = client(connector)) {
            var failure = assertThrows(RestClientException.class,
                    () -> client.get().uri("/").retrieve().toBodilessEntity());
            assertEquals(RestClientException.Code.HTTP_STATUS, failure.getCode());
            assertEquals(422, failure.getResponse().statusCode());
            failure.getResponse().body()[0] = 0;
            assertEquals('i', failure.getResponse().body()[0]);
        }
    }

    @Test
    void supportsEmptyBodiesAndRepeatableExchangeDecoding() {
        var connector = new RecordingConnector();
        connector.response = response(204, "text/plain", "");
        try (var client = client(connector)) {
            assertNull(client.get().uri("/").retrieve().body(String.class));
            assertEquals(0, client.get().uri("/").retrieve().body(byte[].class).length);
            assertNull(client.get().uri("/").retrieve().body(InputStream.class));
            assertEquals(List.of(), client.get().uri("/").retrieve()
                    .body(new TypeReference<List<String>>() {}));
            connector.response = response(200, "text/plain", "hello");
            assertNull(client.head().uri("/").retrieve().body(String.class));
            assertEquals("hellohello", client.get().uri("/").exchange((request, response) ->
                    response.body(String.class) + response.body(new TypeReference<String>() {})));
        }
    }

    @Test
    void transfersStreamingBodyOwnershipAndClosesAfterConversion() throws Exception {
        var closed = new ArrayList<AtomicInteger>();
        var connector = new HttpClientConnector() {
            @Override
            public ClientHttpResponse execute(ClientHttpRequest request) {
                throw new AssertionError("Streaming execution expected");
            }

            @Override
            public StreamingClientHttpResponse executeStreaming(ClientHttpRequest request) {
                var closeCount = new AtomicInteger();
                closed.add(closeCount);
                InputStream body = new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)) {
                    @Override
                    public void close() {
                        closeCount.incrementAndGet();
                    }
                };
                return new StreamingClientHttpResponse(200,
                        new HttpHeaders(Map.of("Content-Type", List.of("text/plain"))), body);
            }
        };
        try (var client = client(connector)) {
            InputStream body = client.get().uri("/").retrieve().body(InputStream.class);
            assertEquals(0, closed.getFirst().get());
            assertEquals("hello", new String(body.readAllBytes(), StandardCharsets.UTF_8));
            body.close();
            assertEquals(1, closed.getFirst().get());

            assertEquals("hello", client.get().uri("/").retrieve().body(String.class));
            assertEquals(1, closed.getLast().get());
        }
    }

    @Test
    void reportsResponseStreamCloseFailures() {
        var closeFailure = new IOException("close failed");
        var connector = new HttpClientConnector() {
            @Override
            public ClientHttpResponse execute(ClientHttpRequest request) {
                throw new AssertionError("Streaming execution expected");
            }

            @Override
            public StreamingClientHttpResponse executeStreaming(ClientHttpRequest request) {
                InputStream body = new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)) {
                    @Override
                    public void close() throws IOException {
                        throw closeFailure;
                    }
                };
                return new StreamingClientHttpResponse(200,
                        new HttpHeaders(Map.of("Content-Type", List.of("text/plain"))), body);
            }
        };
        try (var client = client(connector)) {
            var failure = assertThrows(RestClientException.class,
                    () -> client.get().uri("/").retrieve().body(String.class));
            assertEquals(RestClientException.Code.TRANSPORT, failure.getCode());
            assertSame(closeFailure, failure.getCause());
        }
    }

    @Test
    void translatesTransportTimeoutAndInterruptionAndPreservesCauses() {
        var io = new IOException("broken");
        try (var client = client(request -> {
            throw io;
        })) {
            var error = assertThrows(RestClientException.class,
                    () -> client.get().uri("/").retrieve().body(String.class));
            assertEquals(RestClientException.Code.TRANSPORT, error.getCode());
            assertSame(io, error.getCause());
        }
        try (var client = client(request -> {
            throw new HttpTimeoutException("late");
        })) {
            assertEquals(RestClientException.Code.TIMEOUT, assertThrows(RestClientException.class,
                    () -> client.get().uri("/").retrieve().body(String.class)).getCode());
        }
        try (var client = client(request -> {
            throw new InterruptedException("cancelled");
        })) {
            assertEquals(RestClientException.Code.INTERRUPTED, assertThrows(RestClientException.class,
                    () -> client.get().uri("/").retrieve().body(String.class)).getCode());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void validatesBeforeSendingAndRejectsClosedClients() {
        var connector = new RecordingConnector();
        var client = client(connector);
        assertThrows(IllegalStateException.class, () -> client.get().retrieve().body(String.class));
        assertThrows(IllegalArgumentException.class, () -> client.get().header("X", "bad\r\nvalue"));
        assertThrows(IllegalArgumentException.class, () -> client.get().timeout(Duration.ZERO));
        assertThrows(NullPointerException.class, () -> client.get().uri("/").retrieve().body((Class<?>) null));
        assertThrows(IllegalArgumentException.class, () -> client.post().body("text", Integer.class));
        assertEquals(0, connector.requests.size());
        var pending = client.get().uri("/").retrieve();
        client.close();
        client.close();
        assertEquals(RestClientException.Code.CLOSED, assertThrows(RestClientException.class,
                () -> pending.body(String.class)).getCode());
        assertFalse(connector.closed);
    }

    @Test
    void sharedClientDoesNotMixConcurrentRequests() throws Exception {
        try (var client = client(request -> new ClientHttpResponse(200, HttpHeaders.empty(),
                request.uri().getPath().getBytes(StandardCharsets.UTF_8)));
             var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = new ArrayList<Future<String>>();
            for (int index = 0; index < 40; index++) {
                int id = index;
                futures.add(executor.submit(() -> client.get().uri("{id}", id).retrieve().body(String.class)));
            }
            for (int index = 0; index < 40; index++) {
                assertEquals("/api/" + index, futures.get(index).get());
            }
        }
    }

    @Test
    void validatesMediaTypesAndPreservesDefensiveCopies() {
        var media = MediaType.parse("Application/Problem+JSON; charset=\"UTF-8\"; note=\"a;b\"");
        assertEquals("a;b", media.parameters().get("note"));
        assertTrue(MediaType.parse("application/*+json").isCompatibleWith(media));
        assertEquals(media, MediaType.parse(media.toString()));
        assertThrows(IllegalArgumentException.class, () -> MediaType.parse("text/plain; charset=\"bad"));
        var values = new ArrayList<>(List.of("one"));
        var headers = new HttpHeaders(Map.of("X", values));
        values.add("two");
        assertEquals(List.of("one"), headers.get("x"));
        assertThrows(UnsupportedOperationException.class, () -> headers.asMap().put("Y", List.of("two")));
        byte[] bytes = {1};
        var response = new ClientHttpResponse(200, headers, bytes);
        bytes[0] = 2;
        response.body()[0] = 3;
        assertEquals(1, response.body()[0]);
    }
}
