package io.github.fludakit.rest;

import org.apache.catalina.Context;
import org.apache.catalina.startup.Tomcat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Loopback HTTP fixture backed by embedded Tomcat, so connector tests run against a real servlet container rather
 * than the {@code com.sun.net.httpserver} classes of the JDK.
 * <p>
 * Register each path with {@link #on(String, Handler)} before {@link #start()}, then release the container with
 * {@link #close()}. Handlers run on container threads, so a handler that blocks keeps that thread until it returns:
 * release every latch it waits on before closing.
 */
final class TomcatTestServer implements AutoCloseable {

    private static final String LOOPBACK = "127.0.0.1";

    static {
        // Tomcat reports its whole lifecycle to JUL at INFO and WARNING, which buries the test output.
        for (String logger : List.of("org.apache.catalina", "org.apache.coyote", "org.apache.tomcat")) {
            Logger.getLogger(logger).setLevel(Level.SEVERE);
        }
    }

    /**
     * Serves one registered path, whatever the request method.
     */
    @FunctionalInterface
    interface Handler {

        void handle(HttpServletRequest request, HttpServletResponse response) throws IOException, ServletException;
    }

    private final Path baseDir;
    private final Map<String, Handler> handlers = new LinkedHashMap<>();
    private final Tomcat tomcat = new Tomcat();
    private boolean started;
    private int port;

    TomcatTestServer() throws IOException {
        baseDir = Files.createTempDirectory("fluda-rest-tomcat");
        tomcat.setBaseDir(baseDir.toString());
        tomcat.setPort(0);
    }

    /**
     * Maps an exact request path to a handler.
     *
     * @param path request path to serve
     * @param handler handler to invoke
     * @return this server
     */
    TomcatTestServer on(String path, Handler handler) {
        if (started) {
            throw new IllegalStateException("Handlers must be registered before the server starts");
        }
        handlers.put(path, handler);
        return this;
    }

    /**
     * Starts the container on a free loopback port.
     *
     * @throws Exception when the container fails to start
     */
    void start() throws Exception {
        tomcat.getConnector().setProperty("address", LOOPBACK);
        Context context = tomcat.addContext("", baseDir.toString());
        Tomcat.addServlet(context, "dispatcher", new Dispatcher());
        context.addServletMappingDecoded("/", "dispatcher");
        tomcat.start();
        started = true;
        port = tomcat.getConnector().getLocalPort();
    }

    /**
     * @return the absolute base URL of the running container
     */
    String base() {
        return "http://" + LOOPBACK + ":" + port + "/";
    }

    @Override
    public void close() {
        try {
            tomcat.stop();
        } catch (Exception exception) {
            // Best effort: every handler is already released by the caller
        }
        try {
            tomcat.destroy();
        } catch (Exception exception) {
            // Best effort: the container is discarded once the test ends
        }
        deleteQuietly(baseDir);
    }

    /**
     * Writes a fixed response. Statuses that forbid a body get none, and the container suppresses the body of a
     * {@code HEAD} response.
     *
     * @param response the response to write to
     * @param status the HTTP status
     * @param contentType the content type, or {@code null} to keep the container default
     * @param body the response body
     * @throws IOException when the response cannot be written
     */
    static void respond(HttpServletResponse response, int status, String contentType, byte[] body)
            throws IOException {
        response.setStatus(status);
        if (contentType != null) {
            response.setContentType(contentType);
        }
        if (status == 204 || status == 304) {
            response.flushBuffer();
            return;
        }
        response.setContentLength(body.length);
        OutputStream output = response.getOutputStream();
        output.write(body);
        output.flush();
    }

    /**
     * Waits for a latch without letting the checked interruption escape a handler.
     *
     * @param latch the latch to wait for
     */
    static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static void deleteQuietly(Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException exception) {
                    // Windows holds the directory until the container thread lets go of it
                    path.toFile().deleteOnExit();
                }
            }
        } catch (IOException exception) {
            // Nothing else can be cleaned up
        }
    }

    private final class Dispatcher extends HttpServlet {

        @Override
        protected void service(HttpServletRequest request, HttpServletResponse response)
                throws IOException, ServletException {
            Handler handler = handlers.get(request.getRequestURI());
            if (handler == null) {
                response.sendError(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            handler.handle(request, response);
        }
    }
}
