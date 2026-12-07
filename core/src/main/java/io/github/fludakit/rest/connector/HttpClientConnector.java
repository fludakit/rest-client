package io.github.fludakit.rest.connector;

import java.io.IOException;

/**
 * Portable synchronous HTTP transport. Implementations must support concurrent calls.
 */
@FunctionalInterface
public interface HttpClientConnector extends AutoCloseable {

    /**
     * Executes one request and returns a fully buffered response.
     *
     * @param request encoded request
     * @return buffered response
     * @throws IOException when transport fails
     * @throws InterruptedException when the calling thread is interrupted
     */
    ClientHttpResponse execute(ClientHttpRequest request) throws IOException, InterruptedException;

    /**
     * Releases resources owned by this connector. Borrowed resources must remain open.
     */
    @Override
    default void close() {
    }
}
