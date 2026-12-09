# REST Client

Part of the [FluDa](https://fludakit.github.io/) toolkit — [module source](https://github.com/fludakit/rest-client).

FluDa REST Client provides fluent synchronous requests over a portable HTTP transport without a Spring dependency.
Its core works in Java SE; an optional CDI module manages a shared client in Jakarta EE or Weld.

The project is organized into two modules:

| Module | Artifact | Description |
| --- | --- | --- |
| `core` | `fluda-rest-core` | Fluent `RestClient` API, `ResponseEntity`, message converters, and the default JDK HTTP connector. |
| `cdi` | `fluda-rest-cdi` | CDI production and disposal of an application-scoped `RestClient`. |

The first stage has no `config` module or MicroProfile Config integration. JSON-B conversion is optional;
plain text and byte-array requests and responses require only the JDK.

## First request

```java
try (RestClient client = RestClient.create()) {
    String text = client.get()
            .uri("https://example.com/")
            .retrieve()
            .body(String.class);
}
```

Import `io.github.fludakit.rest.RestClient`. Java 21 is the minimum runtime. The default transport uses
`java.net.http.HttpClient`, introduced in Java 11.

## Reading order

- Start with [getting started](getting-started.md) to add dependencies, create a client, and send requests.
- Explore [responses and error handling](responses.md) for typed bodies, declared types, and status handlers.
- Configure [message conversion](conversion.md), including optional JSON-B and custom converters.
- Read [connectors and CDI](connectors-cdi.md) to customize transport behavior or use a managed client.

## Scope

Request converter output is buffered by default; `streamBody` provides an opt-in streaming upload. Response
converters read from the transport stream, and callers can request a live `InputStream` response. Async execution,
multipart, retries, and external configuration are outside this release.

---

[FluDa Toolkit — browse all modules](https://fludakit.github.io/){ .md-button .md-button--primary }
