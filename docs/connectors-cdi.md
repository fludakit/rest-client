# Connectors and CDI

## Default JDK connector

The core module contains `JdkHttpClientConnector`. A default `RestClient` creates and owns one connector with a reusable JDK HTTP client. Closing the client closes that transport. Closing twice is safe; requests through a closed client fail with `CLOSED`.

Supply a JDK client to customize transport behavior:

```java
try (HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();
     JdkHttpClientConnector connector = new JdkHttpClientConnector(http);
     RestClient client = RestClient.builder().connector(connector).build()) {
    String text = client.get().uri("https://example.com").retrieve().body(String.class);
}
```

Import `java.net.http.HttpClient` and `io.github.fludakit.rest.connector.JdkHttpClientConnector`. A connector supplied to the builder remains application-owned. A JDK client supplied to a connector also remains application-owned. The try-with-resources declaration above closes them in the appropriate order.

## Portable transports

Implement `HttpClientConnector.execute(ClientHttpRequest)` to return `ClientHttpResponse` for buffered use. The default `executeStreaming` adapts that response to a stream; connectors that support live response bodies should override it and return `StreamingClientHttpResponse`. The response owns the stream and closes it when closed. For request streaming, call `ClientHttpRequest.bodyStream()` and close the returned stream after sending; calling `body()` intentionally materializes it. Headers use FluDa's transport-neutral `HttpHeaders`; there are no JDK-specific request/response types in this contract.

The request contains method, absolute HTTP(S) URI, headers, encoded bytes, and optional request timeout. Implementations must honor the timeout when present, support concurrent requests, buffer the response, and release per-request resources before returning. Throw `IOException` for I/O failures, `HttpTimeoutException` for timeout failures, and `InterruptedException` for interrupted operations. Converter selection belongs in the fluent client, not the transport.

Jakarta REST also supplies a client API, request builders, and message-body providers. A future connector can wrap that transport without changing callers of this client; the first stage uses the JDK transport and has no Jakarta REST dependency.

## CDI

Add `io.github.fludakit:fluda-rest-cdi:1.0.0-SNAPSHOT` to enable application-scoped production and disposal. No builder bean is required for defaults.

```java
@Inject
RestClient client;
```

Implement `RestClientCustomizer` to adjust the client. The producer applies every customizer bean, including qualified ones. Order follows CDI `Instance` iteration and is unspecified, so customizers should not depend on one another.

```java
@ApplicationScoped
public class ClientSetup implements RestClientCustomizer {

    @Override
    public void customize(RestClient.Builder builder) {
        builder.baseUrl("https://api.example.com/")
                .requestTimeout(Duration.ofSeconds(10));
    }
}
```

Supply one unqualified `RestClient.Builder` bean when the starting builder itself must be replaced. Customizers still run on that builder. The builder producer's default dependent scope avoids needing a proxy for the mutable builder implementation. More than one unqualified builder bean fails with CDI ambiguity.

```java
@ApplicationScoped
public class ClientBuilderSetup {

    @Produces
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder()
                .baseUrl("https://api.example.com/")
                .requestTimeout(Duration.ofSeconds(10));
    }
}
```

Use the Jakarta `ApplicationScoped`, `Produces`, and `Inject` annotations. Register a JSON-B converter from a customizer or builder, using an application-managed `Jsonb`. The CDI disposer closes the produced client at shutdown; supplied connectors and converters retain application-managed lifetimes. There is no MicroProfile Config integration in this stage.
