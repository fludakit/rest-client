# Responses and error handling

## Terminal methods

| Method | Result |
| --- | --- |
| `body(Class<T>)` | A decoded value |
| `body(Type)` | A decoded parameterized value |
| `bodyList(Class<T>)` | A typed list |
| `toEntity(Class<T>)` | `ResponseEntity<T>` |
| `toEntity(Type)` | `ResponseEntity<T>` for a declared type |
| `toBodilessEntity()` | Status and headers in `ResponseEntity<Void>` |

`ResponseEntity` is a FluDa type with `statusCode()`, `headers()`, and `body()`. An absent single body is null, absent bytes become an empty array, and an absent list becomes an empty list. HEAD, 204, and 304 responses have no decoded body.

## Declared types

Use `bodyList(Pet.class)` for ordinary lists. JSON-B also accepts `java.lang.reflect.Type` directly, so complex types need no custom type-token class:

```java
class ResponseTypes {
    List<Pet> pets;
    Map<String, List<Pet>> groups;
}

Type petsType = ResponseTypes.class.getDeclaredField("pets").getGenericType();
ResponseEntity<List<Pet>> pets = client.get().uri("pets").retrieve().toEntity(petsType);

Type groupsType = ResponseTypes.class.getDeclaredField("groups").getGenericType();
Map<String, List<Pet>> groups = client.get().uri("groups").retrieve().body(groupsType);

client.post().uri("pets").body(newPets, petsType).retrieve().toBodilessEntity();
```

These examples require a registered JSON-B converter. Import `java.lang.reflect.Type`, `java.util.List`, and `java.util.Map`. Java does not infer the declared type from the receiving variable; the caller must match the result assignment to the supplied `Type`. There is no `TypeReference` or `toEntityList` API.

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

The buffered response view has `bytes()`, `body(Class)`, `body(Type)`, and `bodyList(Class)`; reads can be repeated without sending another request.

Other exception codes are `TRANSPORT`, `TIMEOUT`, `INTERRUPTED`, `CONVERSION`, and `CLOSED`. Causes are preserved. Interrupted calls restore the thread's interrupt flag. Invalid request arguments fail before transport execution.
