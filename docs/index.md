# FluDa REST Client

FluDa REST Client provides fluent synchronous requests over a portable HTTP transport. Its core works in Java SE; an optional CDI module manages a shared client in Jakarta EE or Weld.

```java
String text = client.get()
        .uri("https://example.com/")
        .retrieve()
        .body(String.class);
```

- Start with [dependencies and requests](getting-started.md).
- Read [typed responses and status handling](responses.md).
- Configure [HTTP message converters](conversion.md), including optional JSON-B.
- Replace the [connector or configure CDI](connectors-cdi.md).

Java 21 is the minimum runtime. The default transport uses `java.net.http.HttpClient`, introduced in Java 11. This stage buffers request and response bodies in memory; it targets payloads that fit comfortably in the application's memory budget. Streaming, async execution, multipart, retries, and external configuration are outside this release.
