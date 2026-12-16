package com.example.specification;

import java.io.Serial;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import jakarta.persistence.metamodel.EntityType;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A {@link Specification} driven by a {@link FilterGroup} tree, supporting
 * arbitrarily nested AND/OR groups and dot-notation paths across associations
 * (resolved with reused LEFT joins, see {@link EntityPaths}).
 *
 * <p>A filter that walks through a collection association would match an
 * entity once per joined child row. Such a filter is therefore evaluated in a
 * subquery and applied as {@code id IN (subquery)}: every entity is returned
 * once, the outer query carries no joins and no {@code DISTINCT}, and sorting
 * and paging work on any path. Filters over to-one paths join directly.</p>
 *
 * <p>All text matching is case-insensitive: the LIKE family always, and
 * EQUALS/NOT_EQUALS/IN/NOT_IN whenever the attribute is a String.</p>
 */
public class GenericSpecification<T> implements Specification<T> {

    // Specification extends Serializable, so the class and its filter tree are
    // serializable-friendly for strict IDE/static-analysis settings.
    @Serial
    private static final long serialVersionUID = 1L;

    private final FilterGroup filter;

    public GenericSpecification(FilterGroup filter) {
        this.filter = filter;
    }

    public static <T> GenericSpecification<T> of(FilterGroup filter) {
        return new GenericSpecification<>(filter);
    }

    /** Convenience for a specification with a single condition. */
    public static <T> GenericSpecification<T> of(FilterCriteria criteria) {
        return new GenericSpecification<>(FilterGroup.and().addCondition(criteria));
    }

    @Override
    public Predicate toPredicate(Root<T> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        if (filter == null || filter.isEmpty()) {
            return cb.conjunction();
        }
        if (query != null && crossesCollection(filter, root.getModel())) {
            Predicate matching = idInMatching(root, query, cb);
            if (matching != null) {
                return matching;
            }
            // No single id attribute to select: fall back to joining and de-duplicating.
            query.distinct(true);
        }
        return toJoinPredicate(root, cb);
    }

    /**
     * The filter as a predicate on the given root, with the association joins
     * it needs added to that root. When the filter walks through a collection
     * the root's rows are multiplied; use this only where that is harmless,
     * such as inside an {@code IN} / {@code EXISTS} subquery.
     */
    public Predicate toJoinPredicate(Root<T> root, CriteriaBuilder cb) {
        if (filter == null || filter.isEmpty()) {
            return cb.conjunction();
        }
        return buildGroupPredicate(filter, root, cb);
    }

    /** {@code id IN (select id from T where <filter>)}, or null when T has no single id attribute. */
    @SuppressWarnings("unchecked")
    private <I> Predicate idInMatching(Root<T> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        EntityType<T> entity = root.getModel();
        if (!entity.hasSingleIdAttribute()) {
            return null;
        }
        Class<I> idType = (Class<I>) entity.getIdType().getJavaType();
        String idName = entity.getId(idType).getName();

        Subquery<I> matching = query.subquery(idType);
        Root<T> candidate = matching.from(entity);
        matching.select(candidate.<I>get(idName)).where(buildGroupPredicate(filter, candidate, cb));
        return cb.in(root.<I>get(idName)).value(matching);
    }

    private static boolean crossesCollection(FilterGroup group, EntityType<?> entity) {
        for (FilterCriteria criteria : group.getConditions()) {
            if (criteria.field() != null && EntityPaths.crossesCollection(entity, criteria.field())) {
                return true;
            }
        }
        for (FilterGroup nested : group.getGroups()) {
            if (crossesCollection(nested, entity)) {
                return true;
            }
        }
        return false;
    }

    private Predicate buildGroupPredicate(FilterGroup group, Root<T> root, CriteriaBuilder cb) {
        List<Predicate> predicates = new ArrayList<>();
        for (FilterCriteria criteria : group.getConditions()) {
            predicates.add(buildConditionPredicate(criteria, root, cb));
        }
        for (FilterGroup nested : group.getGroups()) {
            if (!nested.isEmpty()) {
                predicates.add(buildGroupPredicate(nested, root, cb));
            }
        }
        if (predicates.isEmpty()) {
            return cb.conjunction();
        }
        Predicate[] array = predicates.toArray(new Predicate[0]);
        return group.getOperator() == LogicalOperator.OR ? cb.or(array) : cb.and(array);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Predicate buildConditionPredicate(FilterCriteria criteria, Root<T> root,
                                              CriteriaBuilder cb) {
        if (criteria.field() == null || criteria.field().isBlank()) {
            throw new IllegalArgumentException("Filter condition is missing a field: " + criteria);
        }
        if (criteria.operator() == null) {
            throw new IllegalArgumentException("Filter condition is missing an operator: " + criteria);
        }

        Path<?> path = EntityPaths.resolve(root, criteria.field());
        Class<?> javaType = path.getJavaType();

        return switch (criteria.operator()) {
            case EQUALS -> equal(cb, path, criteria, javaType);
            case NOT_EQUALS -> cb.not(equal(cb, path, criteria, javaType));
            case GREATER_THAN ->
                    cb.greaterThan((Expression<Comparable>) path, (Comparable) convert(criteria, javaType));
            case GREATER_THAN_OR_EQUAL ->
                    cb.greaterThanOrEqualTo((Expression<Comparable>) path, (Comparable) convert(criteria, javaType));
            case LESS_THAN ->
                    cb.lessThan((Expression<Comparable>) path, (Comparable) convert(criteria, javaType));
            case LESS_THAN_OR_EQUAL ->
                    cb.lessThanOrEqualTo((Expression<Comparable>) path, (Comparable) convert(criteria, javaType));
            case LIKE -> like(cb, path, criteria);
            case IN -> in(cb, path, criteria, javaType);
            case NOT_IN -> cb.not(in(cb, path, criteria, javaType));
            case IS_NULL -> cb.isNull(path);
            case IS_NOT_NULL -> cb.isNotNull(path);
            case BETWEEN -> between(cb, path, criteria, javaType);
        };
    }

    /** Equality; case-insensitive when the attribute is a String, unless the condition opts out. */
    private Predicate equal(CriteriaBuilder cb, Path<?> path, FilterCriteria criteria,
                            Class<?> javaType) {
        Object value = convert(criteria, javaType);
        if (value instanceof String text && !criteria.caseSensitive()) {
            return cb.equal(cb.lower(path.as(String.class)), text.toLowerCase(Locale.ROOT));
        }
        return cb.equal(path, value);
    }

    /** Membership; case-insensitive when the attribute is a String, unless the condition opts out. */
    private Predicate in(CriteriaBuilder cb, Path<?> path, FilterCriteria criteria,
                         Class<?> javaType) {
        List<Object> values = convertList(criteria, javaType);
        if (javaType == String.class && !criteria.caseSensitive()) {
            return cb.lower(path.as(String.class))
                    .in(values.stream().map(v -> v.toString().toLowerCase(Locale.ROOT)).toList());
        }
        return path.in(values);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Predicate between(CriteriaBuilder cb, Path<?> path, FilterCriteria criteria,
                              Class<?> javaType) {
        List<Object> range = convertList(criteria, javaType);
        if (range.size() != 2) {
            throw new IllegalArgumentException(
                    "BETWEEN expects exactly 2 values for field '" + criteria.field() + "'");
        }
        return cb.between((Expression<Comparable>) path,
                (Comparable) range.get(0), (Comparable) range.get(1));
    }

    /** Case-insensitive "contains", unless the condition opts into exact case. */
    private Predicate like(CriteriaBuilder cb, Path<?> path, FilterCriteria criteria) {
        Object value = requireValue(criteria);
        if (criteria.caseSensitive()) {
            return cb.like(path.as(String.class), "%" + value + "%");
        }
        return cb.like(cb.lower(path.as(String.class)),
                "%" + value.toString().toLowerCase(Locale.ROOT) + "%");
    }

    private Object convert(FilterCriteria criteria, Class<?> targetType) {
        return ValueConverter.convert(requireValue(criteria), targetType, criteria.field());
    }

    private List<Object> convertList(FilterCriteria criteria, Class<?> targetType) {
        List<Object> values = criteria.values();
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException(
                    criteria.operator() + " requires non-empty 'values' for field '" + criteria.field() + "'");
        }
        List<Object> converted = new ArrayList<>(values.size());
        for (Object value : values) {
            converted.add(ValueConverter.convert(value, targetType, criteria.field()));
        }
        return converted;
    }

    private Object requireValue(FilterCriteria criteria) {
        Object value = criteria.value();
        if (value == null) {
            throw new IllegalArgumentException(
                    criteria.operator() + " requires a 'value' for field '" + criteria.field() + "'");
        }
        return value;
    }
}
