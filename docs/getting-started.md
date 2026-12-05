# Getting started

## Dependencies

Add the core client:

```xml
<dependency>
    <groupId>io.github.fludakit</groupId>
    <artifactId>fluda-rest-core</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

The project is currently a snapshot; run `sh ./mvnw install` (Windows: `.\mvnw.cmd install`) from a checkout to install it locally. The first stage contains `core` and `cdi`, with no `config` artifact.

For JSON in Java SE, also add `jakarta.json.bind:jakarta.json.bind-api:3.0.1` and `org.eclipse.yasson:yasson:3.0.5`. A Jakarta EE runtime normally supplies these APIs and a provider; use provided scope where appropriate.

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

## Requests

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

Entry points include `get`, `head`, `post`, `put`, `patch`, `delete`, `options`, and `method(String)`. Bodies can be strings, bytes, or values supported by a registered converter.

URI variables are encoded as data, including reserved characters and percent signs. Supply a `URI` directly for a pre-encoded URI. Relative paths use standard `URI.resolve` behavior: a base ending in `/v1/` plus `pets` becomes `/v1/pets`; `/pets` replaces the base path, and a base ending in `/v1` treats `v1` as the final replaceable segment. An absolute request URI overrides the base.

Headers are case-insensitive and multi-valued. Request values replace matching defaults; repeated `header` calls append request values. `contentType` and `accept` set representation headers directly.

`retrieve()` only builds a specification. A terminal method sends one request; invoking another terminal method sends a new request. Reuse clients across threads, but keep builders and request specifications local. Avoid mutating request body objects while a request is executing.

The default transport imposes no request timeout and does not follow redirects. A configured timeout must be positive. Configure connection timeout, TLS, proxy, and authentication on a supplied JDK HTTP client; see [connectors](connectors-cdi.md).
