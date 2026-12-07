package io.github.fludakit.rest.cdi;

import io.github.fludakit.rest.RestClient;

/**
 * Adjusts the {@link RestClient.Builder} the CDI producer builds.
 *
 * <p>Customizers are ordinary CDI beans. The producer applies every one of them, including beans
 * that carry a qualifier, after it has chosen a starting builder. When the application produces
 * one unqualified {@link RestClient.Builder}, that builder is the starting point; otherwise the
 * producer starts from {@link RestClient#builder()}. Iteration follows the CDI {@code Instance}
 * order and is not significant unless the customizers depend on one another.</p>
 *
 * <pre>{@code
 * @ApplicationScoped
 * public class ClientSetup implements RestClientCustomizer {
 *
 *     @Override
 *     public void customize(RestClient.Builder builder) {
 *         builder.baseUrl("https://api.example.com/")
 *                 .requestTimeout(Duration.ofSeconds(10));
 *     }
 * }
 * }</pre>
 *
 * @see RestClientProducer
 */
@FunctionalInterface
public interface RestClientCustomizer {

    /**
     * Customizes the builder before {@link RestClient.Builder#build()}.
     *
     * @param builder the builder being configured, never {@code null}
     */
    void customize(RestClient.Builder builder);
}
