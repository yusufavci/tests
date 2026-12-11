package com.example.specification.stats;

import java.util.List;
import java.util.function.Function;

/** Group counts per bucket for one {@link StatsView}, in chronological order. */
public record Timeline<K>(StatsView view, List<BucketCounts<K>> buckets) {

    public Timeline {
        buckets = List.copyOf(buckets);
    }

    public long total() {
        return buckets.stream().mapToLong(BucketCounts::total).sum();
    }

    public <R> Timeline<R> mapKeys(Function<? super K, ? extends R> mapper) {
        return new Timeline<>(view, buckets.stream().map(bucket -> bucket.<R>mapKeys(mapper)).toList());
    }
}
