package io.github.fludakit.rest;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Objects;

/**
 * Captures a generic type for request and response body conversion.
 *
 * <pre>{@code
 * TypeReference<List<Pet>> petsType = new TypeReference<>() {};
 * }</pre>
 *
 * @param <T> captured type
 */
public abstract class TypeReference<T> {

    private final Type type;

    /**
     * Captures the type parameter from an anonymous subclass.
     */
    protected TypeReference() {
        Type superclass = getClass().getGenericSuperclass();
        if (!(superclass instanceof ParameterizedType parameterized)) {
            throw new IllegalStateException("TypeReference must be created with a type parameter");
        }
        type = parameterized.getActualTypeArguments()[0];
    }

    private TypeReference(Type type) {
        this.type = Objects.requireNonNull(type, "type");
    }

    /**
     * Creates a type reference for a non-parameterized class.
     *
     * @param type body class
     * @param <T> body type
     * @return a type reference for the class
     */
    public static <T> TypeReference<T> of(Class<T> type) {
        return new TypeReference<>(type) {};
    }

    /**
     * Returns the captured reflective type for message converters.
     *
     * @return the captured type
     */
    public final Type getType() {
        return type;
    }

    /**
     * Returns the raw class represented by this type reference.
     *
     * @return the raw body class
     * @throws IllegalStateException if the captured type has no raw class
     */
    public final Class<?> getRawType() {
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        if (type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> clazz) {
            return clazz;
        }
        throw new IllegalStateException("TypeReference does not declare a raw class: " + type.getTypeName());
    }
}
