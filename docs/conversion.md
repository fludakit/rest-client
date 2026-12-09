# Message conversion

`HttpMessageConverter` owns representation conversion. `HttpClientConnector` owns HTTP execution. A regular converter receives the declared `Class<?>`, media type, and headers/body context through `HttpInputMessage` and `HttpOutputMessage`. `GenericHttpMessageConverter` is the specialization for parameterized types and receives a `TypeReference<?>`.

Readers expose `canRead` and `read`; writers expose `canWrite` and `write`. `defaultContentType` selects the outgoing media type when none was specified. Writers can set representation headers through `HttpOutputMessage.header`.

The first compatible converter wins. The default order is byte arrays, then strings; both accept any media type. Strings honor the declared charset, defaulting to UTF-8. Default outgoing media types are `application/octet-stream` and `text/plain` respectively. A response without Content-Type is treated as `application/octet-stream`.

## JSON-B

```java
try (Jsonb jsonb = JsonbBuilder.create();
     RestClient client = RestClient.builder()
             .messageConverters(converters ->
                     converters.add(new JsonbHttpMessageConverter(jsonb)))
             .build()) {
    Pet pet = client.get().uri("https://api.example.com/pets/42")
            .retrieve().body(Pet.class);
}
```

`JsonbHttpMessageConverter` supports `application/json` and `application/*+json`, with UTF-8 unless a charset is declared. As a `GenericHttpMessageConverter`, it handles both classes and parameterized types such as lists and nested structures. Invalid JSON or an unsupported representation raises a conversion failure.

Appending it preserves raw text semantics: `body(String.class)` returns JSON text verbatim. To deliberately decode JSON string values instead, insert the JSON converter before the string converter with `converters.addFirst(...)`.

JSON-B is optional. No provider is discovered automatically when building the client. `new JsonbHttpMessageConverter()` discovers a provider explicitly and reports a clear error if absent. It is closeable and owns that provider instance. The constructor accepting a `Jsonb` borrows it. Clients never close registered converters; manage their lifetime in the application.

## Custom converters

Use `messageConverters` to append, remove, replace, or reorder converters. Configuration is copied at build time. Shared converters must support concurrent use. Response converters read from the live transport stream; converter-generated request bodies remain buffered. Use `streamBody` for a caller-supplied upload stream. The REST client closes response streams after conversion, except when the requested result is `InputStream`, whose lifecycle transfers to the caller.

Implement `HttpMessageConverter` for a class-based conversion. Implement `GenericHttpMessageConverter` when conversion needs parameterized type information; its class-based methods delegate to its `TypeReference` methods.
