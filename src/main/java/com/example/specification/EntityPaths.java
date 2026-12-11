package com.example.specification;

import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;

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

    private static Join<?, ?> getOrCreateJoin(From<?, ?> from, String attribute) {
        for (Join<?, ?> join : from.getJoins()) {
            if (join.getAttribute().getName().equals(attribute) && join.getJoinType() == JoinType.LEFT) {
                return join;
            }
        }
        return from.join(attribute, JoinType.LEFT);
    }
}
