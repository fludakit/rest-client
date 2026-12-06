package io.github.fludakit.rest.cdi;

import io.github.fludakit.rest.HttpHeaders;
import io.github.fludakit.rest.RestClient;
import io.github.fludakit.rest.RestClientException;
import io.github.fludakit.rest.connector.ClientHttpResponse;
import io.github.fludakit.rest.converter.JsonbHttpMessageConverter;
import jakarta.enterprise.inject.AmbiguousResolutionException;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.se.SeContainerInitializer;
import jakarta.json.bind.JsonbBuilder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RestClientProducerTest {
    private SeContainerInitializer initializer(Class<?>... extra) {
        return SeContainerInitializer.newInstance().disableDiscovery().addBeanClasses(RestClientProducer.class).addBeanClasses(extra);
    }

    @Test void producesDefaultSharedClientAndDisposesIt() {
        var container = initializer().initialize();
        RestClient client;
        try {
            client = container.select(RestClient.class).get();
            assertNotNull(client.get());
            assertEquals(container.select(RestClient.class).get(), client);
        } finally { container.close(); }
    }

    public static class Pet { public String name; }
    public static class CustomBuilder {
        static RestClient built;
        static boolean borrowedClosed;
        @Produces public RestClient.Builder builder() {
            var connector = new io.github.fludakit.rest.connector.HttpClientConnector() {
                public ClientHttpResponse execute(io.github.fludakit.rest.connector.ClientHttpRequest request) {
                    assertEquals("https://example.test/pets", request.uri().toString());
                    return new ClientHttpResponse(200, new HttpHeaders(Map.of("Content-Type", List.of("application/json"))),
                            "{\"name\":\"Milo\"}".getBytes(StandardCharsets.UTF_8));
                }
                public void close() { borrowedClosed = true; }
            };
            // Capture the actual instance for verifying the producer's disposer after shutdown.
            RestClient.Builder delegate = RestClient.builder().baseUrl("https://example.test/").connector(connector)
                    .messageConverters(list -> list.add(new JsonbHttpMessageConverter(jsonb)));
            return (RestClient.Builder) java.lang.reflect.Proxy.newProxyInstance(RestClient.Builder.class.getClassLoader(),
                    new Class<?>[]{RestClient.Builder.class}, (proxy, method, args) -> {
                        Object value = method.invoke(delegate, args);
                        if (value instanceof RestClient client) built = client;
                        return value;
                    });
        }
        static jakarta.json.bind.Jsonb jsonb;
    }

    @Test void appliesBuilderCustomizationAndClosesOnlyTheClient() throws Exception {
        CustomBuilder.borrowedClosed = false;
        try (var jsonb = JsonbBuilder.create()) {
            CustomBuilder.jsonb = jsonb;
            try (var container = initializer(CustomBuilder.class).initialize()) {
                assertEquals("Milo", container.select(RestClient.class).get().get().uri("pets").retrieve().body(Pet.class).name);
            }
            assertEquals(RestClientException.Code.CLOSED, assertThrows(RestClientException.class,
                    () -> CustomBuilder.built.get()).getCode());
            assertFalse(CustomBuilder.borrowedClosed);
            assertNotNull(jsonb.toJson(new Pet()));
        }
    }

    public static class FirstBuilder { @Produces public RestClient.Builder builder() { return RestClient.builder(); } }
    public static class SecondBuilder { @Produces public RestClient.Builder builder() { return RestClient.builder(); } }
    @Test void reportsAmbiguousBuildersInsteadOfIgnoringThem() {
        try (var container = initializer(FirstBuilder.class, SecondBuilder.class).initialize()) {
            assertThrows(AmbiguousResolutionException.class, () -> container.select(RestClient.class).get().get());
        }
    }
}
