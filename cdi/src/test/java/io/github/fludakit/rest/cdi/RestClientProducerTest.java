package io.github.fludakit.rest.cdi;

import io.github.fludakit.rest.HttpHeaders;
import io.github.fludakit.rest.RestClient;
import io.github.fludakit.rest.RestClientException;
import io.github.fludakit.rest.connector.ClientHttpRequest;
import io.github.fludakit.rest.connector.ClientHttpResponse;
import io.github.fludakit.rest.connector.HttpClientConnector;
import io.github.fludakit.rest.converter.JsonbHttpMessageConverter;
import org.junit.jupiter.api.Test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.AmbiguousResolutionException;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.se.SeContainerInitializer;
import jakarta.inject.Qualifier;
import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RestClientProducerTest {

    private SeContainerInitializer initializer(Class<?>... extra) {
        return SeContainerInitializer.newInstance()
                .disableDiscovery()
                .addBeanClasses(RestClientProducer.class)
                .addBeanClasses(extra);
    }

    @Test
    void producesDefaultSharedClientAndDisposesIt() {
        var container = initializer().initialize();
        RestClient client;
        try {
            client = container.select(RestClient.class).get();
            assertNotNull(client.get());
            assertEquals(container.select(RestClient.class).get(), client);
        } finally {
            container.close();
        }
    }

    @Test
    void appliesOneCustomizer() {
        try (var container = initializer(EndpointCustomizer.class).initialize()) {
            container.select(RestClient.class).get().get().uri("pets").retrieve().toBodilessEntity();
            assertEquals("https://example.test/pets", EndpointCustomizer.capture.request.uri().toString());
        }
    }

    @Test
    void appliesEveryCustomizerIncludingQualifiedBeans() {
        try (var container = initializer(EndpointCustomizer.class, HeaderCustomizer.class, TracedHeader.class)
                .initialize()) {
            container.select(RestClient.class).get().get().uri("pets").retrieve().toBodilessEntity();
            ClientHttpRequest request = EndpointCustomizer.capture.request;
            assertEquals("https://example.test/pets", request.uri().toString());
            assertEquals(List.of("one"), request.headers().get("X-Trace"));
            assertEquals(List.of("yes"), request.headers().get("X-Intercepted"));
            assertEquals(List.of("yes"), request.headers().get("X-Qualified"));
        }
    }

    @Test
    void appliesCustomizersOnTopOfAProducedBuilder() {
        try (var container = initializer(PreparedBuilder.class, HeaderCustomizer.class).initialize()) {
            container.select(RestClient.class).get().get().uri("pets").retrieve().toBodilessEntity();
            ClientHttpRequest request = PreparedBuilder.capture.request;
            assertEquals("https://from-builder.test/pets", request.uri().toString());
            assertEquals(List.of("one"), request.headers().get("X-Trace"));
        }
    }

    public static class Pet {
        public String name;
    }

    public static class CustomBuilder {
        static RestClient built;
        static boolean borrowedClosed;

        @Produces
        public RestClient.Builder builder() {
            var connector = new HttpClientConnector() {
                @Override
                public ClientHttpResponse execute(ClientHttpRequest request) {
                    assertEquals("https://example.test/pets", request.uri().toString());
                    return new ClientHttpResponse(200,
                            new HttpHeaders(Map.of("Content-Type", List.of("application/json"))),
                            "{\"name\":\"Milo\"}".getBytes(StandardCharsets.UTF_8));
                }

                @Override
                public void close() {
                    borrowedClosed = true;
                }
            };
            RestClient.Builder delegate = RestClient.builder()
                    .baseUrl("https://example.test/")
                    .connector(connector)
                    .messageConverters(list -> list.add(new JsonbHttpMessageConverter(jsonb)));
            return (RestClient.Builder) java.lang.reflect.Proxy.newProxyInstance(
                    RestClient.Builder.class.getClassLoader(),
                    new Class<?>[]{RestClient.Builder.class},
                    (proxy, method, args) -> {
                        Object value = method.invoke(delegate, args);
                        if (value instanceof RestClient client) {
                            built = client;
                        }
                        return value;
                    });
        }

        static Jsonb jsonb;
    }

    @Test
    void appliesBuilderCustomizationAndClosesOnlyTheClient() throws Exception {
        CustomBuilder.borrowedClosed = false;
        try (var jsonb = JsonbBuilder.create()) {
            CustomBuilder.jsonb = jsonb;
            try (var container = initializer(CustomBuilder.class).initialize()) {
                assertEquals("Milo", container.select(RestClient.class).get()
                        .get().uri("pets").retrieve().body(Pet.class).name);
            }
            assertEquals(RestClientException.Code.CLOSED, assertThrows(RestClientException.class,
                    () -> CustomBuilder.built.get()).getCode());
            assertFalse(CustomBuilder.borrowedClosed);
            assertNotNull(jsonb.toJson(new Pet()));
        }
    }

    public static class FirstBuilder {
        @Produces
        public RestClient.Builder builder() {
            return RestClient.builder();
        }
    }

    public static class SecondBuilder {
        @Produces
        public RestClient.Builder builder() {
            return RestClient.builder();
        }
    }

    @Test
    void reportsAmbiguousBuildersInsteadOfIgnoringThem() {
        try (var container = initializer(FirstBuilder.class, SecondBuilder.class, HeaderCustomizer.class)
                .initialize()) {
            assertThrows(AmbiguousResolutionException.class, () -> container.select(RestClient.class).get().get());
        }
    }

    static final class Capture implements HttpClientConnector {
        ClientHttpRequest request;

        @Override
        public ClientHttpResponse execute(ClientHttpRequest request) {
            this.request = request;
            return new ClientHttpResponse(204, HttpHeaders.empty(), new byte[0]);
        }
    }

    @ApplicationScoped
    public static class EndpointCustomizer implements RestClientCustomizer {
        static Capture capture;

        @Override
        public void customize(RestClient.Builder builder) {
            capture = new Capture();
            builder.baseUrl("https://example.test/").connector(capture);
        }
    }

    @ApplicationScoped
    public static class HeaderCustomizer implements RestClientCustomizer {
        @Override
        public void customize(RestClient.Builder builder) {
            builder.defaultHeader("X-Trace", "one")
                    .requestInterceptor((request, execution) -> {
                        request.header("X-Intercepted", "yes");
                        return execution.execute();
                    });
        }
    }

    @ApplicationScoped
    @Traced
    public static class TracedHeader implements RestClientCustomizer {
        @Override
        public void customize(RestClient.Builder builder) {
            builder.defaultHeader("X-Qualified", "yes");
        }
    }

    public static class PreparedBuilder {
        static Capture capture;

        @Produces
        public RestClient.Builder builder() {
            capture = new Capture();
            return RestClient.builder().baseUrl("https://from-builder.test/").connector(capture);
        }
    }

    @Qualifier
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.TYPE, ElementType.METHOD, ElementType.FIELD, ElementType.PARAMETER})
    public @interface Traced {
    }
}
