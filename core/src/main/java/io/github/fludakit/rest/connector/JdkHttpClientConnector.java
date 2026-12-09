package io.github.fludakit.rest.connector;

import io.github.fludakit.rest.HttpHeaders;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * JDK HTTP transport. Only the no-arg constructor creates an owned HTTP client.
 */
public final class JdkHttpClientConnector implements HttpClientConnector {

    private final HttpClient client;
    private final boolean owned;
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Creates a connector that owns a default {@link HttpClient}.
     */
    public JdkHttpClientConnector() {
        this(HttpClient.newHttpClient(), true);
    }

    /**
     * Borrows an application-owned HTTP client. Closing this connector does not close it.
     *
     * @param client HTTP client to borrow
     */
    public JdkHttpClientConnector(HttpClient client) {
        this(client, false);
    }

    private JdkHttpClientConnector(HttpClient client, boolean owned) {
        this.client = Objects.requireNonNull(client, "client");
        this.owned = owned;
    }

    @Override
    public ClientHttpResponse execute(ClientHttpRequest request) throws IOException, InterruptedException {
        ensureOpen();
        var response = client.send(buildRequest(request), BodyHandlers.ofByteArray());
        return new ClientHttpResponse(response.statusCode(), new HttpHeaders(response.headers().map()), response.body());
    }

    @Override
    public StreamingClientHttpResponse executeStreaming(ClientHttpRequest request)
            throws IOException, InterruptedException {
        ensureOpen();
        HttpResponse<InputStream> response = client.send(buildRequest(request), BodyHandlers.ofInputStream());
        return new StreamingClientHttpResponse(response.statusCode(), new HttpHeaders(response.headers().map()),
                response.body());
    }

    private void ensureOpen() throws IOException {
        if (closed.get()) {
            throw new IOException("HTTP connector is closed");
        }
    }

    private static HttpRequest buildRequest(ClientHttpRequest request) {
        var builder = HttpRequest.newBuilder(request.uri());
        if (request.timeout() != null) {
            builder.timeout(request.timeout());
        }
        request.headers().asMap().forEach((name, values) -> values.forEach(value -> builder.header(name, value)));
        BodyPublisher bodyPublisher;
        if (request.hasStreamingBody()) {
            long contentLength = request.contentLength();
            if (contentLength == 0) {
                bodyPublisher = BodyPublishers.noBody();
            } else {
                bodyPublisher = BodyPublishers.ofInputStream(request::bodyStream);
                if (contentLength > 0) {
                    bodyPublisher = BodyPublishers.fromPublisher(bodyPublisher, contentLength);
                }
            }
        } else {
            byte[] body = request.body();
            bodyPublisher = body.length == 0
                    ? BodyPublishers.noBody()
                    : BodyPublishers.ofByteArray(body);
        }
        builder.method(request.method(), bodyPublisher);
        return builder.build();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true) && owned) {
            client.close();
        }
    }
}
