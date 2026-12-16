package com.example.specification;

import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.SingularAttribute;

/**
 * Resolves dot-notation property paths ({@code author.country}) against a
 * Criteria {@link From}. Every segment before the last is treated as an
 * association and resolved with a LEFT join; joins already present on the
 * {@code From} are reused, so several paths through the same association
 * share one join.
 */
public final class EntityPaths {

    private EntityPaths() {
    }

    public static Path<?> resolve(From<?, ?> from, String field) {
        return resolve(from, field, new boolean[1]);
    }

    /**
     * Same as {@link #resolve(From, String)}; additionally sets
     * {@code collectionJoined[0]} to {@code true} when the path walks through
     * a collection association (the caller's rows may then be multiplied).
     */
    public static Path<?> resolve(From<?, ?> from, String field, boolean[] collectionJoined) {
        String[] parts = field.split("\\.");
        From<?, ?> current = from;
        for (int i = 0; i < parts.length - 1; i++) {
            Join<?, ?> join = getOrCreateJoin(current, parts[i]);
            if (join.getAttribute().isCollection()) {
                collectionJoined[0] = true;
            }
            current = join;
        }
        return current.get(parts[parts.length - 1]);
    }

    /**
     * Whether resolving the path would join a collection association, decided
     * from the metamodel alone (no joins are created). Unknown segments answer
     * {@code false}; {@link #resolve(From, String)} reports those.
     */
    public static boolean crossesCollection(ManagedType<?> type, String field) {
        String[] parts = field.split("\\.");
        ManagedType<?> current = type;
        for (int i = 0; i < parts.length - 1; i++) {
            Attribute<?, ?> attribute;
            try {
                attribute = current.getAttribute(parts[i]);
            } catch (IllegalArgumentException unknownAttribute) {
                return false;
            }
            if (attribute.isCollection()) {
                return true;
            }
            if (!(attribute instanceof SingularAttribute<?, ?> singular
                    && singular.getType() instanceof ManagedType<?> next)) {
                return false;
            }
            current = next;
        }
        return false;
    }

    private static Join<?, ?> getOrCreateJoin(From<?, ?> from, String attribute) {
        for (Join<?, ?> join : from.getJoins()) {
            if (join.getAttribute().getName().equals(attribute) && join.getJoinType() == JoinType.LEFT) {
                return join;
            }
        }
        return from.join(attribute, JoinType.LEFT);
    }
}
