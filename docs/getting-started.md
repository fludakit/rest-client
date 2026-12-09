# Getting Started

This guide covers adding FluDa REST Client to your project, creating a client in Java SE or CDI, and sending your
first request.

## Requirements

- JDK 21 or later.
- A CDI-compatible runtime, such as Weld SE or a Jakarta EE runtime, when using the `cdi` module.
- A JSON-B API and provider when using JSON conversion in Java SE. Plain text and byte arrays need neither.

## Adding dependencies

### Using the core `RestClient`

Add the core client:

```xml
<dependency>
    <groupId>io.github.fludakit</groupId>
    <artifactId>fluda-rest-core</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

### Integrating with CDI

For a CDI-managed client, add the CDI artifact, which depends on core:

```xml
<dependency>
    <groupId>io.github.fludakit</groupId>
    <artifactId>fluda-rest-cdi</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

All modules use the same version. Run `sh ./mvnw install` (Windows: `.\mvnw.cmd install`) from a checkout to
install this version locally. The first stage contains `core` and `cdi`, with no `config` artifact.

### Adding JSON conversion

For JSON in Java SE, also add `jakarta.json.bind:jakarta.json.bind-api:3.0.1` and `org.eclipse.yasson:yasson:3.0.6`. A Jakarta EE runtime normally supplies these APIs and a provider; use provided scope where appropriate.

Register the converter explicitly as shown in [message conversion](conversion.md#json-b).

## Creating a `RestClient`

### In a Java SE application

Useful imports:

```java
import io.github.fludakit.rest.RestClient;
import io.github.fludakit.rest.ResponseEntity;
import io.github.fludakit.rest.converter.JsonbHttpMessageConverter;
import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbBuilder;
import java.time.Duration;
import java.util.List;
import java.util.Map;
```

```java
try (RestClient client = RestClient.builder()
        .baseUrl("https://api.example.com/v1/")
        .defaultHeader("User-Agent", "my-application")
        .requestTimeout(Duration.ofSeconds(10))
        .build()) {
    String text = client.get()
            .uri("pets/{id}?name={name}", Map.of("id", 42, "name", "Milo & Otis"))
            .accept("application/json")
            .timeout(Duration.ofSeconds(2))
            .retrieve()
            .body(String.class);
}
```

### In a CDI environment

After adding `fluda-rest-cdi`, inject the application-scoped client:

```java
import io.github.fludakit.rest.RestClient;
import jakarta.inject.Inject;

@Inject
RestClient client;
```

The CDI module supplies a default client and closes it when the application shuts down. See
[connectors and CDI](connectors-cdi.md#cdi) to customize it with `RestClientCustomizer` beans or one builder bean.

## Sending requests

Entry points include `get`, `head`, `post`, `put`, `patch`, `delete`, `options`, and `method(String)`. Bodies can be strings, bytes, or values supported by a registered converter.

### Streaming uploads

Use `streamBody` for a large upload. Its supplier must open a fresh stream for each send attempt; the connector closes each stream after sending. Supply an exact byte length when known, or omit it to use an unknown-length request body:

The example uses `java.io.IOException`, `java.io.UncheckedIOException`, `java.nio.file.Files`, and `java.nio.file.Path`.

```java
Path file = Path.of("archive.bin");
client.post().uri("uploads")
        .contentType("application/octet-stream")
        .streamBody(() -> {
            try {
                return Files.newInputStream(file);
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }, Files.size(file))
        .retrieve().toBodilessEntity();
```

The JDK connector streams this body without building a byte array. A custom connector can use `ClientHttpRequest.bodyStream()` to stream it; `body()` intentionally materializes the full payload for compatibility.

### URI variables

URI variables are encoded as data, including reserved characters and percent signs. Supply a `URI` directly for a pre-encoded URI. Relative paths use standard `URI.resolve` behavior: a base ending in `/v1/` plus `pets` becomes `/v1/pets`; `/pets` replaces the base path, and a base ending in `/v1` treats `v1` as the final replaceable segment. An absolute request URI overrides the base.

### URI builder

Like Spring's `RestClient`, the URI overload accepts a function that configures a URI builder and returns the built URI.
Use `path` for slash-delimited path data, `pathSegment` for individual segments, and `queryParam` for query values:

```java
client.get()
        .uri(builder -> builder
                .path("users/")
                .pathSegment("a/b")
                .queryParam("q", "茶 &+")
                .queryParam("tag", "one", "two")
                .queryParam("empty", "")
                .build())
        .retrieve()
        .toBodilessEntity();
```

Each path segment and each parameter name/value is encoded as data, so reserved characters and Unicode are encoded
once. Use `uri(URI)` when passing an already-encoded URI; it is not encoded again. Repeated `queryParam` calls or
multiple values produce repeated names. A null or empty value produces `name=`.

The resulting URI follows the same base-relative and absolute composition rules as `uri(URI)`: relative builders
resolve against the configured base URL, while absolute URIs passed through `uri(URI)` override the base.

### Headers

Headers are case-insensitive and multi-valued. Request values replace matching defaults; repeated `header` calls
append request values. `contentType` and `accept` set representation headers directly. Configure several request
headers through a live `HeadersSpec`, similar to Spring's `RequestHeadersSpec.headers(Consumer)`:

```java
client.get().uri("pets")
        .headers(headers -> headers
                .setHeader("X-Trace-Id", traceId)
                .header("X-Feature", "one", "two"))
        .retrieve()
        .toBodilessEntity();
```

Calling `headers()` on a `HeadersSpec` reads an immutable snapshot; use the consumer's `header`, `setHeader`, and
`removeHeader` methods to edit values.

### Request interceptors

Register interceptors on the builder for client-wide cross-cutting behavior. They run in registration order and wrap
the transport execution. Each interceptor can inspect or change request metadata, continue the chain, and inspect or
replace the response:

```java
RestClient client = RestClient.builder()
        .baseUrl("https://api.example.com/")
        .requestInterceptor((request, execution) -> {
            request.header("X-Trace-Id", traceId);
            var response = execution.execute();
            return response.statusCode() == 401 ? response.withStatusCode(403) : response;
        })
        .build();
```

The `RequestInterceptorSpec` exposes the current method, resolved URI, and header snapshot, with methods to mutate
them. Calling `execution.execute()` continues through the remaining interceptors and connector; returning without
calling it short-circuits the request. If an interceptor throws after receiving a response, the client closes that
response. Interceptors can also be registered through CDI `RestClientCustomizer`; use one customizer when several
interceptors need a specific order. As in Spring, `RestClient.mutate()` clones client configuration—it is not a
per-request interceptor mechanism. Use request-spec methods such as `headers(Consumer)` for per-request changes.

### Execution and timeouts

`retrieve()` only builds a specification. A terminal method sends one request; invoking another terminal method sends a new request. Reuse clients across threads, but keep builders and request specifications local. Avoid mutating request body objects while a request is executing.

The default transport imposes no request timeout and does not follow redirects. A configured timeout must be positive. Configure connection timeout, TLS, proxy, and authentication on a supplied JDK HTTP client; see [connectors](connectors-cdi.md).

## Next steps

See [responses and error handling](responses.md) for typed bodies and status handlers. Explore
[message conversion](conversion.md) for JSON-B and custom converters, or [connectors and CDI](connectors-cdi.md)
for transport customization and managed clients.
