package io.github.fludakit.rest.cdi;

import io.github.fludakit.rest.RestClient;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;

/**
 * Produces the application-scoped {@link RestClient}. An unqualified {@link RestClient.Builder}
 * bean, when exactly one is present, is the starting builder. Every {@link RestClientCustomizer}
 * bean is then applied. The disposer closes the produced client and leaves borrowed connectors open.
 */
@ApplicationScoped
public class RestClientProducer {

    /**
     * Builds the shared client.
     *
     * @param builders unqualified builder beans; more than one is ambiguous
     * @param customizers every customizer bean, qualified or not
     * @return the built client
     */
    @Produces
    @ApplicationScoped
    public RestClient produce(Instance<RestClient.Builder> builders,
                              @Any Instance<RestClientCustomizer> customizers) {
        RestClient.Builder builder = builders.isUnsatisfied() ? RestClient.builder() : builders.get();
        for (RestClientCustomizer customizer : customizers) {
            customizer.customize(builder);
        }
        return builder.build();
    }

    /**
     * Closes the produced client.
     *
     * @param client the client being disposed
     */
    public void dispose(@Disposes RestClient client) {
        client.close();
    }
}
