package io.github.fludakit.rest;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds request URIs from path segments and query parameters.
 * Path segments and parameter names/values are encoded as data; already encoded
 * URIs supplied through {@link #from(URI)} or {@link #from(String)} are preserved.
 */
public final class UriBuilder {

    private final URI template;
    private final List<String> segments = new ArrayList<>();
    private final List<QueryParameter> parameters = new ArrayList<>();

    private UriBuilder(URI template) {
        this.template = Objects.requireNonNull(template, "template");
    }

    /**
     * Starts building from an already-encoded URI.
     *
     * @param uri URI whose path, query, and fragment are preserved
     * @return a new URI builder
     */
    public static UriBuilder from(URI uri) {
        return new UriBuilder(uri);
    }

    /**
     * Starts building from an already-encoded URI string.
     *
     * @param uri URI string whose path, query, and fragment are preserved
     * @return a new URI builder
     */
    public static UriBuilder from(String uri) {
        URI parsed = URI.create(Objects.requireNonNull(uri, "uri"));
        return from(parsed);
    }

    /**
     * Starts building a relative URI.
     *
     * @return a new URI builder
     */
    public static UriBuilder create() {
        return from(URI.create(""));
    }

    /**
     * Appends encoded path segments.
     *
     * @param segments segment values
     * @return this builder
     */
    public UriBuilder path(String... segments) {
        Objects.requireNonNull(segments, "segments");
        for (String segment : segments) {
            this.segments.add(Objects.requireNonNull(segment, "segment"));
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
        } else if (values.length == 1 && values[0] instanceof Iterable<?> iterable) {
            return queryParams(name, iterable);
        } else if (values.length == 1 && values[0] instanceof Object[] array) {
            for (Object value : array) {
                parameters.add(new QueryParameter(name, value == null ? "" : value.toString()));
            }
        } else {
            for (Object value : values) {
                parameters.add(new QueryParameter(name,
                        value == null ? "" : value.toString()));
            }
        }
        return this;
    }

    /**
     * Appends values for a query parameter. An empty iterable produces {@code name=}.
     *
     * @param name parameter name
     * @param values parameter values
     * @return this builder
     */
    public UriBuilder queryParams(String name, Iterable<?> values) {
        Objects.requireNonNull(values, "values");
        boolean found = false;
        for (Object value : values) {
            found = true;
            parameters.add(new QueryParameter(
                    Objects.requireNonNull(name, "name"),
                    value == null ? "" : value.toString()));
        }
        if (!found) {
            parameters.add(new QueryParameter(Objects.requireNonNull(name, "name"), ""));
        }
        return this;
    }

    /**
     * Builds the composed URI without further encoding the preserved URI components.
     *
     * @return the composed URI
     */
    public URI build() {
        String rawPath = template.getRawPath();
        if (rawPath == null) {
            rawPath = "";
        }
        var resultPath = new StringBuilder(rawPath);
        for (String segment : segments) {
            if (resultPath.length() == 0 || resultPath.charAt(resultPath.length() - 1) != '/') {
                if (resultPath.length() > 0) {
                    resultPath.append('/');
                } else if (template.getRawAuthority() != null) {
                    resultPath.append('/');
                }
            }
            resultPath.append(segment.isEmpty() ? "" : RequestTypes.encode(segment));
        }

        String rawQuery = template.getRawQuery();
        var resultQuery = new StringBuilder(rawQuery == null ? "" : rawQuery);
        for (QueryParameter parameter : parameters) {
            if (!resultQuery.isEmpty()) {
                resultQuery.append('&');
            }
            resultQuery.append(RequestTypes.encode(parameter.name()))
                    .append('=')
                    .append(RequestTypes.encode(parameter.value()));
        }
        var result = new StringBuilder();
        if (template.getScheme() != null) {
            result.append(template.getScheme()).append(':');
        }
        if (template.getRawAuthority() != null) {
            result.append("//").append(template.getRawAuthority());
        }
        result.append(resultPath);
        if (!resultQuery.isEmpty()) {
            result.append('?').append(resultQuery);
        }
        if (template.getRawFragment() != null) {
            result.append('#').append(template.getRawFragment());
        }
        return URI.create(result.toString());
    }

    private record QueryParameter(String name, String value) {
    }
}
