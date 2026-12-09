# FluDa REST Client

[![Build](https://github.com/fludakit/rest-client/actions/workflows/build.yml/badge.svg)](https://github.com/fludakit/rest-client/actions/workflows/build.yml)

A fluent synchronous REST client for Java 21+, with a portable HTTP connector and optional Jakarta JSON Binding conversion. Works in Java SE and CDI without Spring.

## Modules

- `fluda-rest-core`: fluent requests, `ResponseEntity<T>`, message converters, and the default JDK HTTP connector.
- `fluda-rest-cdi`: application-scoped client production, `RestClientCustomizer` beans, and disposal.

There is no configuration module or MicroProfile Config dependency in this first stage.

## Usage

```java
try (RestClient client = RestClient.builder()
        .baseUrl("https://api.example.com/")
        .defaultHeader("User-Agent", "my-application")
        .requestTimeout(Duration.ofSeconds(10))
        .build()) {
    ResponseEntity<String> response = client.get()
            .uri("pets/{id}", 42)
            .retrieve()
            .toEntity(String.class);

    System.out.println(response.statusCode());
    System.out.println(response.body());
}
```

Register JSON-B on the builder to work with objects and lists:

```java
try (Jsonb jsonb = JsonbBuilder.create();
     RestClient client = RestClient.builder()
             .baseUrl("https://api.example.com/")
             .messageConverters(converters ->
                     converters.add(new JsonbHttpMessageConverter(jsonb)))
             .build()) {
    List<Pet> pets = client.get().uri("pets").retrieve()
            .body(new TypeReference<List<Pet>>() {});
    Pet created = client.post().uri("pets").body(newPet).retrieve().body(Pet.class);
}
```

JSON-B is optional: supply its API and a provider in Java SE, or use the ones supplied by your Jakarta EE runtime. Raw text and bytes need neither. See [Getting Started](docs/getting-started.md) for dependencies and imports.

## Building

```shell
sh ./mvnw verify
```

On Windows, use `.\mvnw.cmd verify`. Run on Java 21 or newer. Tests use an embedded Tomcat loopback server and Weld; no external services or containers are required.

See the [documentation](docs/index.md) for [responses and declared types](docs/responses.md), [conversion](docs/conversion.md), and [connectors and CDI](docs/connectors-cdi.md). See [CONTRIBUTING.md](CONTRIBUTING.md) for development guidance.
