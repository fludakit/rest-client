package io.github.fludakit.rest;

import java.util.Objects;

/**
 * Consistent failure contract for transport, conversion, status handling, and lifecycle errors.
 */
public class RestClientException extends RuntimeException {

    /**
     * Why a request failed.
     */
    public enum Code {
        TRANSPORT,
        TIMEOUT,
        INTERRUPTED,
        CONVERSION,
        HTTP_STATUS,
        CLOSED
    }

    private final Code code;
    private final ResponseEntity<byte[]> response;

    /**
     * Creates a failure that is not an HTTP status error.
     *
     * @param code failure category
     * @param message description
     * @param cause underlying failure, or {@code null}
     */
    public RestClientException(Code code, String message, Throwable cause) {
        super(message, cause);
        this.code = Objects.requireNonNull(code, "code");
        this.response = null;
    }

    /**
     * Creates an HTTP status failure and copies the response bytes.
     *
     * @param response status, headers, and body bytes
     */
    public RestClientException(ResponseEntity<byte[]> response) {
        super("HTTP request failed with status " + response.statusCode());
        this.code = Code.HTTP_STATUS;
        this.response = new ResponseEntity<>(response.statusCode(), response.headers(), response.body().clone());
    }

    /**
     * @return the failure category
     */
    public Code getCode() {
        return code;
    }

    /**
     * Response metadata and a defensive copy of the bytes, or {@code null} for a non-status failure.
     *
     * @return a fresh copy of the status response, or {@code null}
     */
    public ResponseEntity<byte[]> getResponse() {
        return response == null
                ? null
                : new ResponseEntity<>(response.statusCode(), response.headers(), response.body().clone());
    }
}
