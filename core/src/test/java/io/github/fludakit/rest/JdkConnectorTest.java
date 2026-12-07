package io.github.fludakit.rest;

import com.sun.net.httpserver.HttpServer;
import io.github.fludakit.rest.connector.ClientHttpRequest;
import io.github.fludakit.rest.connector.JdkHttpClientConnector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JdkConnectorTest {

    private HttpServer server;
    private ExecutorService executor;
    private String base;
    private final AtomicReference<String> received = new AtomicReference<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private final CountDownLatch uploadRelease = new CountDownLatch(1);
    private final CountDownLatch uploadFirstChunk = new CountDownLatch(1);

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/echo", exchange -> {
            try (exchange) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                received.set(exchange.getRequestMethod() + ":" + body);
                exchange.getResponseHeaders().add("X-Multi", "one");
                exchange.getResponseHeaders().add("X-Multi", "two");
                exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=ISO-8859-1");
                if (exchange.getRequestMethod().equals("HEAD")) {
                    exchange.sendResponseHeaders(200, -1);
                    return;
                }
                byte[] result = "caf\u00e9".getBytes(StandardCharsets.ISO_8859_1);
                exchange.sendResponseHeaders(200, result.length);
                exchange.getResponseBody().write(result);
            }
        });
        server.createContext("/redirect", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().add("Location", "/echo");
                exchange.sendResponseHeaders(302, -1);
            }
        });
        server.createContext("/error", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(503, 3);
                exchange.getResponseBody().write(new byte[]{1, 2, 3});
            }
        });
        server.createContext("/slow", exchange -> {
            try (exchange) {
                try {
                    release.await();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
                exchange.sendResponseHeaders(204, -1);
            }
        });
        server.createContext("/stream", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write("first\n".getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
                try {
                    release.await();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        server.createContext("/upload-stream", exchange -> {
            try (exchange) {
                byte[] first = exchange.getRequestBody().readNBytes(5);
                received.set(new String(first, StandardCharsets.UTF_8));
                uploadFirstChunk.countDown();
                byte[] remainder = exchange.getRequestBody().readAllBytes();
                received.set(received.get() + new String(remainder, StandardCharsets.UTF_8));
                exchange.sendResponseHeaders(204, -1);
            }
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    @AfterEach
    void stop() {
        release.countDown();
        uploadRelease.countDown();
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.close();
        }
    }

    @Test
    void sendsVerbsBodiesAndDecodesDeclaredCharset() {
        try (var client = RestClient.builder().baseUrl(base).build()) {
            for (String method : List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")) {
                var response = client.method(method).uri("echo").body("payload").retrieve().toEntity(String.class);
                assertEquals(method + ":payload", received.get());
                assertEquals("caf\u00e9", response.body());
                assertEquals(List.of("one", "two"), response.headers().get("x-multi"));
            }
            assertNull(client.head().uri("echo").retrieve().body(String.class));
            assertEquals(302, client.get().uri("redirect").retrieve().toBodilessEntity().statusCode());
        }
    }

    @Test
    void preservesHttpErrorsAndReportsTimeout() {
        try (var client = RestClient.builder().baseUrl(base).build()) {
            var error = assertThrows(RestClientException.class,
                    () -> client.get().uri("error").retrieve().body(byte[].class));
            assertEquals(503, error.getResponse().statusCode());
            assertArrayEquals(new byte[]{1, 2, 3}, error.getResponse().body());
            var timeout = assertThrows(RestClientException.class, () -> client.get().uri("slow")
                    .timeout(Duration.ofMillis(150)).retrieve().toBodilessEntity());
            assertEquals(RestClientException.Code.TIMEOUT, timeout.getCode());
            release.countDown();
        }
    }

    @Test
    void returnsLiveResponseStreamBeforeTheServerFinishesWriting() throws Exception {
        try (var client = RestClient.builder().baseUrl(base).build();
             var reader = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                var firstChunk = reader.submit(() -> {
                    try (InputStream body = client.get().uri("stream").retrieve().body(InputStream.class)) {
                        return new String(body.readNBytes(6), StandardCharsets.UTF_8);
                    }
                });
                assertEquals("first\n", firstChunk.get(3, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void streamsRequestBodyBeforeTheSupplierFinishesProducingIt() throws Exception {
        byte[] prefix = new byte[64 * 1024];
        Arrays.fill(prefix, (byte) 'a');
        byte[] suffix = "-second".getBytes(StandardCharsets.UTF_8);
        var sourceClosed = new AtomicBoolean();
        InputStream source = new InputStream() {
            private int position;

            @Override
            public int read() throws IOException {
                if (position == prefix.length) {
                    awaitUploadRelease();
                }
                if (position == prefix.length + suffix.length) {
                    return -1;
                }
                return position < prefix.length
                        ? prefix[position++] & 0xff
                        : suffix[position++ - prefix.length] & 0xff;
            }

            @Override
            public int read(byte[] bytes, int offset, int length) throws IOException {
                if (length == 0) {
                    return 0;
                }
                if (position == prefix.length) {
                    awaitUploadRelease();
                }
                if (position == prefix.length + suffix.length) {
                    return -1;
                }
                byte[] current = position < prefix.length ? prefix : suffix;
                int currentOffset = position < prefix.length ? position : position - prefix.length;
                int count = Math.min(length, current.length - currentOffset);
                System.arraycopy(current, currentOffset, bytes, offset, count);
                position += count;
                return count;
            }

            private void awaitUploadRelease() throws IOException {
                try {
                    uploadRelease.await();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Upload interrupted", exception);
                }
            }

            @Override
            public void close() {
                sourceClosed.set(true);
            }
        };
        try (var client = RestClient.builder().baseUrl(base).build();
             var sender = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                var upload = sender.submit(() -> client.post().uri("upload-stream")
                        .streamBody(() -> source)
                        .retrieve().toBodilessEntity());
                assertTrue(uploadFirstChunk.await(3, TimeUnit.SECONDS));
                assertEquals("aaaaa", received.get());
                uploadRelease.countDown();
                upload.get(3, TimeUnit.SECONDS);
                assertTrue(received.get().endsWith("-second"));
                assertEquals(prefix.length + suffix.length, received.get().length());
                assertTrue(sourceClosed.get());
            } finally {
                uploadRelease.countDown();
            }
        }
    }

    @Test
    void streamsRequestBodyWithUnknownLength() {
        try (var client = RestClient.builder().baseUrl(base).build()) {
            client.post().uri("echo")
                    .streamBody(() -> new ByteArrayInputStream("streamed".getBytes(StandardCharsets.UTF_8)))
                    .retrieve().toBodilessEntity();
            assertEquals("POST:streamed", received.get());
        }
    }

    @Test
    void streamsRequestBodyWithKnownLength() {
        byte[] body = "known-length".getBytes(StandardCharsets.UTF_8);
        try (var client = RestClient.builder().baseUrl(base).build()) {
            client.post().uri("echo")
                    .streamBody(() -> new ByteArrayInputStream(body), body.length)
                    .retrieve().toBodilessEntity();
            assertEquals("POST:known-length", received.get());
        }
    }

    @Test
    void reportsStreamingRequestReadFailuresAndClosesTheStream() {
        var sourceClosed = new AtomicBoolean();
        InputStream source = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("source failed");
            }

            @Override
            public void close() {
                sourceClosed.set(true);
            }
        };
        try (var client = RestClient.builder().baseUrl(base).build()) {
            var failure = assertThrows(RestClientException.class, () -> client.post().uri("echo")
                    .streamBody(() -> source)
                    .retrieve().toBodilessEntity());
            assertEquals(RestClientException.Code.TRANSPORT, failure.getCode());
            assertTrue(sourceClosed.get());
        }
    }

    @Test
    void preservesBorrowedClientSettingsAndOwnership() throws Exception {
        try (var http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).build()) {
            var connector = new JdkHttpClientConnector(http);
            try (var client = RestClient.builder().baseUrl(base).connector(connector).build()) {
                assertEquals(200, client.get().uri("redirect").retrieve().toBodilessEntity().statusCode());
            }
            var request = new ClientHttpRequest("GET", URI.create(base + "echo"), HttpHeaders.empty(), new byte[0], null);
            assertEquals(200, connector.execute(request).statusCode());
            connector.close();
            assertFalse(http.isTerminated());
            assertEquals(200, http.send(HttpRequest.newBuilder(request.uri()).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode());
        }
        var owned = new JdkHttpClientConnector();
        owned.close();
        owned.close();
        assertThrows(IOException.class, () -> owned.execute(
                new ClientHttpRequest("GET", URI.create(base), HttpHeaders.empty(), new byte[0], null)));
    }
}
