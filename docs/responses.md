# Responses and error handling

## Terminal methods

| Method | Result |
| --- | --- |
| `body(Class<T>)` | A decoded value |
| `body(TypeReference<T>)` | A decoded parameterized value |
| `toEntity(Class<T>)` | `ResponseEntity<T>` |
| `toEntity(TypeReference<T>)` | `ResponseEntity<T>` for a parameterized type |
| `toBodilessEntity()` | Status and headers in `ResponseEntity<Void>` |

`ResponseEntity` is a FluDa type with `statusCode()`, `headers()`, and `body()`. An absent single body is null, absent bytes become an empty array, and an absent list becomes an empty list. HEAD, 204, and 304 responses have no decoded body.

The JDK connector receives response bodies as live streams. Message converters consume that stream
to produce the requested value; converters such as the byte-array converter materialize the body
because that is the requested result type. Requesting `InputStream.class` returns the live response
body without consuming it. The caller owns that stream and must close it to release the response:

```java
try (InputStream stream = client.get().uri("large-file").retrieve().body(InputStream.class)) {
    stream.transferTo(destination);
}
```

`toEntity(InputStream.class)` follows the same ownership rule for `ResponseEntity.body()`.

## Declared types

Use `TypeReference` for parameterized responses, including lists and nested types:

```java
TypeReference<List<Pet>> petsType = new TypeReference<>() {};
ResponseEntity<List<Pet>> pets = client.get().uri("pets").retrieve().toEntity(petsType);

TypeReference<Map<String, List<Pet>>> groupsType = new TypeReference<>() {};
Map<String, List<Pet>> groups = client.get().uri("groups").retrieve().body(groupsType);

client.post().uri("pets").body(newPets, petsType).retrieve().toBodilessEntity();
```

These examples require a registered JSON-B converter. Import `TypeReference`, `java.util.List`, and `java.util.Map`. The type token captures the generic type at compile time. No separate list-specific body method is needed.

## Status handlers

Unhandled status codes 400–599 throw `RestClientException` with code `HTTP_STATUS`. The exception's `getResponse()` returns status, headers, and a defensive copy of the response bytes.

```java
String result = client.get().uri("optional")
        .retrieve()
        .onStatus(status -> status == 404, (request, response) -> {
            // Returning normally suppresses the default error for this response.
        })
        .body(String.class);
```

Request handlers precede builder `defaultStatusHandler` handlers. The first match takes responsibility, even if it returns normally. Handlers can inspect status and decode structured errors with `response.body(ErrorDetails.class)` using the same converter collection.

`exchange` executes immediately and bypasses status handlers:

```java
int status = client.get().uri("health")
        .exchange((request, response) -> response.statusCode());
```

The response view passed to `exchange` and status handlers is buffered and repeatable. Its `bytes()`,
`body(Class)`, and `body(TypeReference)` methods can be called repeatedly without sending another
request. `retrieve()` response conversion instead reads the live transport stream; only an
`InputStream` result escapes the call and remains the caller's responsibility to close.

Other exception codes are `TRANSPORT`, `TIMEOUT`, `INTERRUPTED`, `CONVERSION`, and `CLOSED`. Causes are preserved. Interrupted calls restore the thread's interrupt flag. Invalid request arguments fail before transport execution.
