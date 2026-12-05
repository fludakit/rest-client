package io.github.fludakit.rest.connector;

import java.io.IOException;

/** Portable synchronous HTTP transport. Implementations must support concurrent calls. */
@FunctionalInterface
public interface HttpClientConnector extends AutoCloseable {
    ClientHttpResponse execute(ClientHttpRequest request) throws IOException, InterruptedException;

    /** Releases resources owned by this connector. Borrowed resources must remain open. */
    @Override default void close() { }
}
