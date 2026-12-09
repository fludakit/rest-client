package io.github.fludakit.rest;

import io.github.fludakit.rest.connector.ClientHttpRequest;
import io.github.fludakit.rest.connector.JdkHttpClientConnector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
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

/**
 * Runs {@link JdkHttpClientConnector} against an embedded Tomcat on the loopback interface. The container, not the
 * connector, owns the server threads: {@link #stop()} releases every latch a handler waits on before closing.
 */
class JdkConnectorTest {

    private static final byte[] CAF_LATIN1 = "café".getBytes(StandardCharsets.ISO_8859_1);

    private final AtomicReference<String> received = new AtomicReference<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private final CountDownLatch uploadRelease = new CountDownLatch(1);
    private final CountDownLatch uploadFirstChunk = new CountDownLatch(1);
    private TomcatTestServer server;
    private String base;

    @BeforeEach
    void start() throws Exception {
        server = new TomcatTestServer();
        server.on("/echo", (request, response) -> {
            String body = new String(request.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            received.set(request.getMethod() + ":" + body);
            response.addHeader("X-Multi", "one");
            response.addHeader("X-Multi", "two");
            TomcatTestServer.respond(response, 200, "text/plain; charset=ISO-8859-1", CAF_LATIN1);
        });
        server.on("/redirect", (request, response) -> {
            response.setHeader("Location", "/echo");
            TomcatTestServer.respond(response, 302, null, new byte[0]);
        });
        server.on("/error", (request, response) ->
                TomcatTestServer.respond(response, 503, null, new byte[]{1, 2, 3}));
        server.on("/slow", (request, response) -> {
            TomcatTestServer.await(release);
            TomcatTestServer.respond(response, 204, null, new byte[0]);
        });
        server.on("/stream", (request, response) -> {
            response.setStatus(200);
            response.setContentType("text/event-stream");
            response.flushBuffer();
            OutputStream body = response.getOutputStream();
            body.write("first\n".getBytes(StandardCharsets.UTF_8));
            body.flush();
            TomcatTestServer.await(release);
        });
        server.on("/upload-stream", (request, response) -> {
            InputStream body = request.getInputStream();
            received.set(new String(body.readNBytes(5), StandardCharsets.UTF_8));
            uploadFirstChunk.countDown();
            received.set(received.get() + new String(body.readAllBytes(), StandardCharsets.UTF_8));
            TomcatTestServer.respond(response, 204, null, new byte[0]);
        });
        server.start();
        base = server.base();
    }

    @AfterEach
    void stop() {
        release.countDown();
        uploadRelease.countDown();
        if (server != null) {
            server.close();
        }
    }

    @Test
    void sendsVerbsBodiesAndDecodesDeclaredCharset() {
        try (var client = RestClient.builder().baseUrl(base).build()) {
            for (String method : List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")) {
                var response = client.method(method).uri("echo").body("payload").retrieve().toEntity(String.class);
                assertEquals(method + ":payload", received.get());
                assertEquals("café", response.body());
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
