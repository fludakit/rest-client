package io.github.fludakit.rest;

import io.github.fludakit.rest.converter.HttpInputMessage;
import io.github.fludakit.rest.converter.HttpOutputMessage;
import io.github.fludakit.rest.converter.GenericHttpMessageConverter;
import io.github.fludakit.rest.converter.JsonbHttpMessageConverter;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbBuilder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonbConversionTest {

    public static class Pet {
        public String name;

        public Pet() {
        }

        Pet(String name) {
            this.name = name;
        }
    }

    private RestClient client(RestClientTest.RecordingConnector connector, Jsonb jsonb) {
        return RestClient.builder().baseUrl("https://example.test/").connector(connector)
                .messageConverters(converters -> converters.add(new JsonbHttpMessageConverter(jsonb))).build();
    }

    @Test
    void decodesObjectsListsAndNestedDeclaredTypes() throws Exception {
        var connector = new RestClientTest.RecordingConnector();
        try (var jsonb = JsonbBuilder.create(); var client = client(connector, jsonb)) {
            connector.response = RestClientTest.response(200, "application/json", "{\"name\":\"Milo\"}");
            var pet = client.get().uri("pet").retrieve().toEntity(Pet.class);
            assertEquals(200, pet.statusCode());
            assertEquals("Milo", pet.body().name);
            connector.response = RestClientTest.response(200, "application/problem+json", "[{\"name\":\"Milo\"}]");
            var petListType = new TypeReference<List<Pet>>() {};
            assertEquals("Milo", client.get().uri("pets").retrieve().body(petListType).getFirst().name);
            ResponseEntity<List<Pet>> entity = client.get().uri("pets").retrieve().toEntity(petListType);
            assertInstanceOf(Pet.class, entity.body().getFirst());
            connector.response = RestClientTest.response(200, "application/json", "{\"home\":[{\"name\":\"Milo\"}]}");
            var groupsType = new TypeReference<Map<String, List<Pet>>>() {};
            Map<String, List<Pet>> groups = client.get().uri("groups").retrieve().body(groupsType);
            assertEquals("Milo", groups.get("home").getFirst().name);
        }
    }

    @Test
    void encodesObjectsAndListsWithDeclaredTypes() throws Exception {
        var connector = new RestClientTest.RecordingConnector();
        try (var jsonb = JsonbBuilder.create(); var client = client(connector, jsonb)) {
            client.post().uri("pets").body(new Pet("Milo")).retrieve().toBodilessEntity();
            var sent = connector.requests.getLast();
            assertEquals("application/json", sent.headers().first("Content-Type"));
            assertEquals("Milo", jsonb.fromJson(new String(sent.body(), StandardCharsets.UTF_8), Pet.class).name);
            var type = new TypeReference<List<Pet>>() {};
            client.put().uri("pets").body(List.of(new Pet("Otis")), type).retrieve().toBodilessEntity();
            List<Pet> result = jsonb.fromJson(new String(connector.requests.getLast().body(), StandardCharsets.UTF_8),
                    type.getType());
            assertEquals("Otis", result.getFirst().name);
            client.post().uri("pets").body(List.of(new Pet("Milo"))).retrieve().toBodilessEntity();
            assertTrue(new String(connector.requests.getLast().body(), StandardCharsets.UTF_8).contains("Milo"));
        }
    }

    @Test
    void preservesRawStringsAndAllowsExplicitConverterReordering() throws Exception {
        var connector = new RestClientTest.RecordingConnector();
        connector.response = RestClientTest.response(200, "application/json", "\"hello\"");
        try (var jsonb = JsonbBuilder.create(); var client = client(connector, jsonb)) {
            assertEquals("\"hello\"", client.get().uri("/").retrieve().body(String.class));
            assertArrayEquals("\"hello\"".getBytes(StandardCharsets.UTF_8),
                    client.get().uri("/").retrieve().body(byte[].class));
            try (var reordered = RestClient.builder().baseUrl("https://example.test/").connector(connector)
                    .messageConverters(converters -> converters.addFirst(new JsonbHttpMessageConverter(jsonb)))
                    .build()) {
                assertEquals("hello", reordered.get().uri("/").retrieve().body(String.class));
            }
        }
    }

    @Test
    void exposesHeadersAndDeclaredTypeToCustomConverters() throws Exception {
        var type = new TypeReference<List<Pet>>() {};
        Type reflectiveType = type.getType();
        var seen = new AtomicReference<Type>();
        GenericHttpMessageConverter custom = new GenericHttpMessageConverter() {
            @Override
            public boolean canRead(TypeReference<?> target, MediaType media) {
                return target.getType().equals(reflectiveType);
            }

            @Override
            public Object read(TypeReference<?> target, HttpInputMessage input) {
                seen.set(target.getType());
                return List.of(new Pet("custom"));
            }

            @Override
            public boolean canWrite(TypeReference<?> target, MediaType media) {
                return target.getType().equals(reflectiveType);
            }

            @Override
            public void write(Object value, TypeReference<?> target, HttpOutputMessage output) throws IOException {
                seen.set(target.getType());
                output.header("X-Converter", "custom");
                output.body().write("custom".getBytes(StandardCharsets.UTF_8));
            }
        };
        var connector = new RestClientTest.RecordingConnector();
        try (var client = RestClient.builder().baseUrl("https://example.test/").connector(connector)
                .messageConverters(converters -> converters.add(custom)).build()) {
            List<Pet> pets = client.post().uri("/").body(List.of(new Pet("input")), type).retrieve().body(type);
            assertEquals("custom", pets.getFirst().name);
            assertEquals(reflectiveType, seen.get());
            assertEquals("custom", connector.requests.getLast().headers().first("X-Converter"));
        }
    }

    @Test
    void reportsMalformedJsonAndUnsupportedConversions() throws Exception {
        var connector = new RestClientTest.RecordingConnector();
        connector.response = RestClientTest.response(200, "application/json", "{broken");
        try (var jsonb = JsonbBuilder.create(); var client = client(connector, jsonb)) {
            var failure = assertThrows(RestClientException.class, () -> client.get().uri("/").retrieve().body(Pet.class));
            assertEquals(RestClientException.Code.CONVERSION, failure.getCode());
            assertNotNull(failure.getCause());
            connector.response = RestClientTest.response(200, "text/plain", "not a pet");
            assertEquals(RestClientException.Code.CONVERSION, assertThrows(RestClientException.class,
                    () -> client.get().uri("/").retrieve().body(Pet.class)).getCode());
        }
        try (var client = RestClientTest.client(connector)) {
            assertEquals(RestClientException.Code.CONVERSION, assertThrows(RestClientException.class,
                    () -> client.post().uri("/").body(new Pet("Milo")).retrieve().toBodilessEntity()).getCode());
        }
    }

    @Test
    void jsonbConverterLeavesBorrowedJsonbOpenAndOwnedConverterCloses() throws Exception {
        var closed = new AtomicBoolean();
        Jsonb borrowed = (Jsonb) Proxy.newProxyInstance(Jsonb.class.getClassLoader(), new Class<?>[]{Jsonb.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("close")) {
                        closed.set(true);
                    }
                    return null;
                });
        new JsonbHttpMessageConverter(borrowed).close();
        assertFalse(closed.get());
        var owned = new JsonbHttpMessageConverter();
        owned.close();
        owned.close();
        assertThrows(IllegalStateException.class, () -> owned.read(Pet.class,
                new HttpInputMessage(HttpHeaders.empty(), "{}".getBytes(StandardCharsets.UTF_8))));
        try (var jsonb = JsonbBuilder.create()) {
            var converter = new JsonbHttpMessageConverter(jsonb);
            var connector = new RestClientTest.RecordingConnector();
            var client = RestClient.builder().connector(connector)
                    .messageConverters(list -> list.add(converter)).build();
            client.close();
            assertNotNull(converter.read(Pet.class,
                    new HttpInputMessage(HttpHeaders.empty(), "{}".getBytes(StandardCharsets.UTF_8))));
        }
    }
}
