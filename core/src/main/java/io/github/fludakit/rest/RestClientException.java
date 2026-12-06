package io.github.fludakit.rest;

/** Consistent failure contract for transport, conversion, status handling, and lifecycle errors. */
public class RestClientException extends RuntimeException {
    public enum Code { TRANSPORT, TIMEOUT, INTERRUPTED, CONVERSION, HTTP_STATUS, CLOSED }
    private final Code code;
    private final ResponseEntity<byte[]> response;

    public RestClientException(Code code, String message, Throwable cause) {
        super(message, cause);
        this.code = java.util.Objects.requireNonNull(code, "code");
        this.response = null;
    }

    public RestClientException(ResponseEntity<byte[]> response) {
        super("HTTP request failed with status " + response.statusCode());
        this.code = Code.HTTP_STATUS;
        this.response = new ResponseEntity<>(response.statusCode(), response.headers(), response.body().clone());
    }

    public Code getCode() { return code; }

    /** Response metadata and a defensive copy of the bytes, or null for a non-status failure. */
    public ResponseEntity<byte[]> getResponse() {
        return response == null ? null : new ResponseEntity<>(response.statusCode(), response.headers(), response.body().clone());
    }
}
