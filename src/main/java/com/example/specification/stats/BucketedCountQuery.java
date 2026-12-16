package com.example.specification.stats;

import com.example.specification.EntityPaths;
import com.example.specification.FilterGroup;
import com.example.specification.GenericSpecification;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Selection;
import jakarta.persistence.criteria.Subquery;
import jakarta.persistence.metamodel.EntityType;
import org.springframework.data.jpa.domain.Specification;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Counts the rows of an entity per group key (e.g. per status) for several
 * time ranges at once, in a single query:
 *
 * <pre>
 * select e.status,
 *        sum(case when e.createdAt in range_1 then 1 else 0 end),
 *        sum(case when e.createdAt in range_2 then 1 else 0 end), ...
 * from Entity e
 * where e.createdAt in overall range
 *   and e.id in (select f.id from Entity f where &lt;filter&gt;)
 * group by e.status
 * </pre>
 *
 * <p>The optional filter runs inside the {@code IN} subquery, so its joins
 * never reach the aggregate query. Because {@code IN} has set semantics, a
 * filter may freely traverse collection associations: an entity matching
 * through several child rows is still counted once.</p>
 *
 * <p>{@code groupField} and {@code timeField} are entity paths and may be
 * nested through to-one associations ({@code customer.createdAt}); they may
 * not cross a collection. The time attribute may be an {@code Instant},
 * {@code LocalDateTime}, {@code LocalDate}, {@code OffsetDateTime},
 * {@code ZonedDateTime}, {@code java.util.Date} or {@code Timestamp};
 * zone-less types are interpreted in the configured zone.</p>
 *
 * <p>When the key type is an enum, every constant is reported, with zero for
 * the ones without rows. A nullable group column yields a {@code null} key.</p>
 *
 * @param <T> entity type
 * @param <K> type of the group attribute
 */
public final class BucketedCountQuery<T, K> {

    private static final String GROUP_ALIAS = "grp";

    private final EntityManager entityManager;
    private final Class<T> entityType;
    private final String groupField;
    private final Class<K> keyType;
    private final String timeField;
    private final ZoneId zone;

    private BucketedCountQuery(EntityManager entityManager, Class<T> entityType, String groupField,
                               Class<K> keyType, String timeField, ZoneId zone) {
        this.entityManager = entityManager;
        this.entityType = entityType;
        this.groupField = groupField;
        this.keyType = keyType;
        this.timeField = timeField;
        this.zone = zone;
    }

    public static <T, K> BucketedCountQuery<T, K> of(EntityManager entityManager, Class<T> entityType,
                                                     String groupField, Class<K> keyType,
                                                     String timeField, ZoneId zone) {
        return new BucketedCountQuery<>(entityManager, entityType, groupField, keyType, timeField, zone);
    }

    /** The counts for every bucket of the view; {@code today} is the current date in the configured zone. */
    public Timeline<K> timeline(StatsView view, LocalDate today, FilterGroup filter) {
        return timeline(view, today, toSpecification(filter));
    }

    /** As {@link #timeline(StatsView, LocalDate, FilterGroup)}, for any pure-predicate specification. */
    public Timeline<K> timeline(StatsView view, LocalDate today, Specification<T> filter) {
        int firstYear = today.getYear();
        if (view == StatsView.ALL_TIME) {
            firstYear = earliest(filter).map(instant -> instant.atZone(zone).getYear()).orElse(firstYear);
        }
        List<Bucket> buckets = BucketPlan.of(view, today, zone, firstYear);
        List<GroupCounts<K>> counts = count(filter, buckets.stream().map(Bucket::range).toList());

        List<BucketCounts<K>> result = new ArrayList<>(buckets.size());
        for (int i = 0; i < buckets.size(); i++) {
            result.add(new BucketCounts<>(buckets.get(i).label(), counts.get(i)));
        }
        return new Timeline<>(view, result);
    }

    /** Counts per group key for each range, in the order of the ranges, with one query. */
    public List<GroupCounts<K>> count(FilterGroup filter, List<TimeRange> ranges) {
        return count(toSpecification(filter), ranges);
    }

    /** As {@link #count(FilterGroup, List)}, for any pure-predicate specification. */
    public List<GroupCounts<K>> count(Specification<T> filter, List<TimeRange> ranges) {
        if (ranges.isEmpty()) {
            return List.of();
        }
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = cb.createTupleQuery();
        Root<T> root = query.from(entityType);

        Predicate matchesFilter = matchesFilter(filter, root, query, cb);
        Path<?> groupPath = singleValuedPath(root, groupField);
        Class<?> timeType = singleValuedPath(root, timeField).getJavaType();

        List<Selection<?>> selections = new ArrayList<>();
        selections.add(groupPath.alias(GROUP_ALIAS));
        for (TimeRange range : ranges) {
            Predicate inBucket = inRange(range, timeType, root, query, cb);
            selections.add(cb.sum(cb.<Long>selectCase().when(inBucket, 1L).otherwise(0L)));
        }

        Instant from = ranges.stream().map(TimeRange::from).min(Comparator.naturalOrder()).orElseThrow();
        Instant to = ranges.stream().map(TimeRange::to).max(Comparator.naturalOrder()).orElseThrow();
        List<Predicate> where = new ArrayList<>();
        where.add(inRange(new TimeRange(from, to), timeType, root, query, cb));
        if (matchesFilter != null) {
            where.add(matchesFilter);
        }

        query.multiselect(selections).where(where.toArray(Predicate[]::new)).groupBy(groupPath);
        return toGroupCounts(entityManager.createQuery(query).getResultList(), ranges.size());
    }

    /** The earliest time value among the rows matching the filter, if any. */
    public Optional<Instant> earliest(FilterGroup filter) {
        return earliest(toSpecification(filter));
    }

    /** As {@link #earliest(FilterGroup)}, for any pure-predicate specification. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Optional<Instant> earliest(Specification<T> filter) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Object> query = cb.createQuery(Object.class);
        Root<T> root = query.from(entityType);

        Predicate matchesFilter = matchesFilter(filter, root, query, cb);
        Expression time = singleValuedPath(root, timeField);
        query.select(cb.least(time));
        if (matchesFilter != null) {
            query.where(matchesFilter);
        }
        return Optional.ofNullable(entityManager.createQuery(query).getSingleResult()).map(this::toInstant);
    }

    /**
     * {@code id IN (select id from T where <filter>)}, or {@code null} when
     * there is nothing to filter on. The specification only ever sees the
     * subquery root, so whatever it joins stays inside the subquery; anything
     * it set on the outer query (distinct, ordering) is undone.
     */
    @SuppressWarnings("unchecked")
    private <I> Predicate matchesFilter(Specification<T> filter, Root<T> root,
                                        CriteriaQuery<?> query, CriteriaBuilder cb) {
        if (filter == null) {
            return null;
        }
        EntityType<T> entity = entityManager.getMetamodel().entity(entityType);
        if (!entity.hasSingleIdAttribute()) {
            throw new IllegalArgumentException("Statistics filters need a single id attribute; "
                    + entityType.getSimpleName() + " uses a composite id class");
        }
        Class<I> idType = (Class<I>) entity.getIdType().getJavaType();
        String idName = entity.getId(idType).getName();

        Subquery<I> matching = query.subquery(idType);
        Root<T> candidate = matching.from(entityType);
        // A generic filter joins straight onto the candidate; it needs no subquery of its own in here.
        Predicate predicate = filter instanceof GenericSpecification<T> generic
                ? generic.toJoinPredicate(candidate, cb)
                : filter.toPredicate(candidate, query, cb);
        query.distinct(false);
        query.orderBy();
        if (!candidate.getFetches().isEmpty()) {
            throw new IllegalArgumentException(
                    "Statistics filters must be pure predicates; fetch joins are not supported");
        }
        if (predicate == null) {
            return null;
        }
        matching.select(candidate.<I>get(idName)).where(predicate);
        return cb.in(root.<I>get(idName)).value(matching);
    }

    private Path<?> singleValuedPath(Root<T> root, String field) {
        boolean[] collectionJoined = {false};
        Path<?> path = EntityPaths.resolve(root, field, collectionJoined);
        if (collectionJoined[0]) {
            throw new IllegalArgumentException("Statistics field '" + field
                    + "' may not traverse a collection association");
        }
        return path;
    }

    /** The half-open range on the time field, built through the generic specification. */
    private Predicate inRange(TimeRange range, Class<?> timeType, Root<T> root,
                              CriteriaQuery<?> query, CriteriaBuilder cb) {
        FilterGroup filter = TimeRangeFilters.halfOpen(timeField,
                toColumn(range.from(), timeType), toColumn(range.to(), timeType));
        return GenericSpecification.<T>of(filter).toPredicate(root, query, cb);
    }

    private List<GroupCounts<K>> toGroupCounts(List<Tuple> rows, int bucketCount) {
        List<K> allKeys = keyType.isEnum() ? List.of(keyType.getEnumConstants()) : List.of();
        List<GroupCounts<K>> result = new ArrayList<>(bucketCount);
        for (int bucket = 0; bucket < bucketCount; bucket++) {
            Map<K, Long> counts = new LinkedHashMap<>();
            allKeys.forEach(key -> counts.put(key, 0L));
            for (Tuple row : rows) {
                K key = keyType.cast(row.get(0));
                counts.put(key, ((Number) row.get(bucket + 1)).longValue());
            }
            result.add(new GroupCounts<>(counts));
        }
        return result;
    }

    private Specification<T> toSpecification(FilterGroup filter) {
        return filter == null || filter.isEmpty() ? null : GenericSpecification.of(filter);
    }

    /** An instant as a value of the time attribute's type. */
    private Object toColumn(Instant instant, Class<?> type) {
        if (type == Instant.class) {
            return instant;
        }
        if (type == LocalDateTime.class) {
            return LocalDateTime.ofInstant(instant, zone);
        }
        if (type == LocalDate.class) {
            return instant.atZone(zone).toLocalDate();
        }
        if (type == OffsetDateTime.class) {
            return instant.atZone(zone).toOffsetDateTime();
        }
        if (type == ZonedDateTime.class) {
            return instant.atZone(zone);
        }
        if (type == Timestamp.class) {
            return Timestamp.from(instant);
        }
        if (type == Date.class) {
            return Date.from(instant);
        }
        throw new IllegalArgumentException("Unsupported time attribute type " + type.getName()
                + " for field '" + timeField + "'");
    }

    private Instant toInstant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof LocalDateTime dateTime) {
            return dateTime.atZone(zone).toInstant();
        }
        if (value instanceof LocalDate date) {
            return date.atStartOfDay(zone).toInstant();
        }
        if (value instanceof OffsetDateTime dateTime) {
            return dateTime.toInstant();
        }
        if (value instanceof ZonedDateTime dateTime) {
            return dateTime.toInstant();
        }
        if (value instanceof Date date) {
            return Instant.ofEpochMilli(date.getTime());
        }
        throw new IllegalArgumentException("Unsupported time attribute type " + value.getClass().getName()
                + " for field '" + timeField + "'");
    }
}
