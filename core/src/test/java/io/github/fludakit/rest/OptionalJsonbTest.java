package io.github.fludakit.rest;

import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OptionalJsonbTest {

    @Test
    void plainClientLoadsWithoutJsonbApi() throws Exception {
        var server = new TomcatTestServer();
        server.on("/", (request, response) -> TomcatTestServer.respond(response, 200, "text/plain;charset=UTF-8",
                "hello".getBytes(StandardCharsets.UTF_8)));
        server.start();
        URL classes = RestClient.class.getProtectionDomain().getCodeSource().getLocation();
        try (var isolated = new URLClassLoader(new URL[]{classes}, ClassLoader.getPlatformClassLoader())) {
            assertThrows(ClassNotFoundException.class, () -> isolated.loadClass("jakarta.json.bind.Jsonb"));
            Class<?> api = isolated.loadClass("io.github.fludakit.rest.RestClient");
            try (var client = (AutoCloseable) api.getMethod("create").invoke(null)) {
                Object request = api.getMethod("get").invoke(client);
                Class<?> requestApi = isolated.loadClass("io.github.fludakit.rest.RestClient$RequestSpec");
                requestApi.getMethod("uri", URI.class).invoke(request, URI.create(server.base()));
                Object retrieval = requestApi.getMethod("retrieve").invoke(request);
                Class<?> responseApi = isolated.loadClass("io.github.fludakit.rest.RestClient$ResponseSpec");
                assertEquals("hello", responseApi.getMethod("body", Class.class).invoke(retrieval, String.class));
                assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8),
                        (byte[]) responseApi.getMethod("body", Class.class).invoke(retrieval, byte[].class));
            }
            var converterType = isolated.loadClass("io.github.fludakit.rest.converter.StringHttpMessageConverter");
            var converter = converterType.getConstructor().newInstance();
            var mediaType = isolated.loadClass("io.github.fludakit.rest.MediaType");
            assertEquals(true, converterType.getMethod("canRead", Class.class, mediaType)
                    .invoke(converter, String.class, null));
        } finally {
            server.close();
        }
    }

    @Test
    void providerDiscoveryReportsMissingApiAndMissingProvider() throws Throwable {
        URL classes = RestClient.class.getProtectionDomain().getCodeSource().getLocation();
        URL jsonbApi = jakarta.json.bind.Jsonb.class.getProtectionDomain().getCodeSource().getLocation();
        for (URL[] urls : new URL[][]{{classes}, {classes, jsonbApi}}) {
            try (var isolated = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
                var original = Thread.currentThread().getContextClassLoader();
                try {
                    Thread.currentThread().setContextClassLoader(isolated);
                    var type = isolated.loadClass("io.github.fludakit.rest.converter.JsonbHttpMessageConverter");
                    var constructor = MethodHandles.publicLookup().findConstructor(type, MethodType.methodType(void.class));
                    var failure = assertThrows(Throwable.class, () -> constructor.invokeWithArguments());
                    assertEquals("io.github.fludakit.rest.RestClientException", failure.getClass().getName());
                    assertTrue(failure.getMessage().contains("provider"));
                } finally {
                    Thread.currentThread().setContextClassLoader(original);
                }
            }
        }
    }
}
