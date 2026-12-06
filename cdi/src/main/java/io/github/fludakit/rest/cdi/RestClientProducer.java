package io.github.fludakit.rest.cdi;

import io.github.fludakit.rest.RestClient;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;

/** Produces a shared client using an optional application-provided builder. */
@ApplicationScoped
public class RestClientProducer {
    @Produces
    @ApplicationScoped
    public RestClient produce(Instance<RestClient.Builder> builders) {
        return (builders.isUnsatisfied() ? RestClient.builder() : builders.get()).build();
    }
    public void dispose(@Disposes RestClient client) { client.close(); }
}
