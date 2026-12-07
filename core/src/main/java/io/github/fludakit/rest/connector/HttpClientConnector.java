package io.github.fludakit.rest.connector;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * Portable synchronous HTTP transport. Implementations must support concurrent calls.
 */
@FunctionalInterface
public interface HttpClientConnector extends AutoCloseable {

    /**
     * Executes one request and returns a fully buffered response. Calling
     * {@link ClientHttpRequest#body()} materializes a streaming request body; connectors that
     * support streaming should read it through {@link ClientHttpRequest#bodyStream()}.
     *
     * @param request encoded request
     * @return buffered response
     * @throws IOException when transport fails
     * @throws InterruptedException when the calling thread is interrupted
     */
    ClientHttpResponse execute(ClientHttpRequest request) throws IOException, InterruptedException;

    /**
     * Executes one request and returns a response with a live body stream. The default adapts
     * buffered-only connectors; streaming connectors should override this method.
     *
     * @param request encoded request
     * @return response whose body stream is owned by the response
     * @throws IOException when transport fails
     * @throws InterruptedException when the calling thread is interrupted
     */
    default StreamingClientHttpResponse executeStreaming(ClientHttpRequest request)
            throws IOException, InterruptedException {
        ClientHttpResponse response = execute(request);
        return new StreamingClientHttpResponse(response.statusCode(), response.headers(),
                new ByteArrayInputStream(response.body()));
    }

    /**
     * Releases resources owned by this connector. Borrowed resources must remain open.
     */
    @Override
    default void close() {
    }
}
