package io.github.fludakit.rest;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Builds request URIs by appending path data and query parameters.
 * Path data and parameter names/values are encoded as data. This mutable builder is not
 * thread-safe.
 */
public final class UriBuilder {

    private final StringBuilder path = new StringBuilder();
    private final List<QueryParameter> parameters = new ArrayList<>();

    private UriBuilder() {
    }

    static UriBuilder create() {
        return new UriBuilder();
    }

    /**
     * Appends path data, preserving slash separators and encoding each segment.
     *
     * @param path path to append
     * @return this builder
     */
    public UriBuilder path(String path) {
        Objects.requireNonNull(path, "path");
        String[] segments = path.split("/", -1);
        for (int index = 0; index < segments.length; index++) {
            if (index > 0) {
                this.path.append('/');
            }
            this.path.append(RequestTypes.encode(segments[index]));
        }
        return this;
    }

    /**
     * Appends path segments, encoding each segment as data.
     *
     * @param segments path segment values
     * @return this builder
     */
    public UriBuilder pathSegment(String... segments) {
        Objects.requireNonNull(segments, "segments");
        for (String segment : segments) {
            Objects.requireNonNull(segment, "segment");
            if (!path.isEmpty() && path.charAt(path.length() - 1) != '/') {
                path.append('/');
            }
            path.append(RequestTypes.encode(segment));
        }
        return this;
    }

    /**
     * Appends one or more values for a query parameter. A null or empty value list produces
     * {@code name=}; a null value is also encoded as an empty value.
     *
     * @param name parameter name
     * @param values parameter values
     * @return this builder
     */
    public UriBuilder queryParam(String name, Object... values) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(values, "values");
        if (values.length == 0) {
            parameters.add(new QueryParameter(name, ""));
        } else {
            for (Object value : values) {
                parameters.add(new QueryParameter(name,
                        value == null ? "" : value.toString()));
            }
        }
        return this;
    }

    /**
     * Appends values for a query parameter. An empty collection produces {@code name=}.
     *
     * @param name parameter name
     * @param values parameter values
     * @return this builder
     */
    public UriBuilder queryParam(String name, Collection<?> values) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(values, "values");
        if (values.isEmpty()) {
            parameters.add(new QueryParameter(name, ""));
            return this;
        }
        for (Object value : values) {
            parameters.add(new QueryParameter(name, value == null ? "" : value.toString()));
        }
        return this;
    }

    /**
     * Builds the composed relative URI.
     *
     * @return the composed URI
     */
    public URI build() {
        var result = new StringBuilder(path);
        for (QueryParameter parameter : parameters) {
            result.append(result.indexOf("?") >= 0 ? '&' : '?');
            result.append(RequestTypes.encode(parameter.name()))
                    .append('=')
                    .append(RequestTypes.encode(parameter.value()));
        }
        try {
            return new URI(result.toString());
        } catch (java.net.URISyntaxException exception) {
            throw new IllegalArgumentException("Could not build URI", exception);
        }
    }

    private record QueryParameter(String name, String value) {
    }
}
