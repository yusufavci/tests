package com.example.specification.stats;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BucketPlanTest {

    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul"); // UTC+3, no DST
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 18);

    @Test
    void allTimeHasOneBucketPerYearUpToTheCurrentYear() {
        List<Bucket> buckets = BucketPlan.of(StatsView.ALL_TIME, TODAY, ISTANBUL, 2024);

        assertThat(buckets).extracting(Bucket::label).containsExactly("2024", "2025", "2026");
        assertThat(buckets.get(0).range()).isEqualTo(new TimeRange(
                Instant.parse("2023-12-31T21:00:00Z"), Instant.parse("2024-12-31T21:00:00Z")));
        assertContiguous(buckets);
    }

    @Test
    void allTimeClampsAFirstYearInTheFuture() {
        assertThat(BucketPlan.of(StatsView.ALL_TIME, TODAY, ISTANBUL, 2030))
                .extracting(Bucket::label).containsExactly("2026");
    }

    @Test
    void yearHasTwelveMonthBuckets() {
        List<Bucket> buckets = BucketPlan.of(StatsView.YEAR, TODAY, ISTANBUL, 0);

        assertThat(buckets).extracting(Bucket::label)
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12");
        assertThat(buckets.get(0).range().from()).isEqualTo(Instant.parse("2025-12-31T21:00:00Z"));
        assertThat(buckets.get(11).range().to()).isEqualTo(Instant.parse("2026-12-31T21:00:00Z"));
        assertContiguous(buckets);
    }

    @Test
    void monthHasFiveWeekBucketsWithTheRemainderInTheLast() {
        List<Bucket> buckets = BucketPlan.of(StatsView.MONTH, TODAY, ISTANBUL, 0);

        assertThat(buckets).extracting(Bucket::label).containsExactly("1", "2", "3", "4", "5");
        assertThat(buckets.get(0).range()).isEqualTo(new TimeRange(
                Instant.parse("2026-02-28T21:00:00Z"), Instant.parse("2026-03-07T21:00:00Z")));
        // Days 29-31.
        assertThat(buckets.get(4).range()).isEqualTo(new TimeRange(
                Instant.parse("2026-03-28T21:00:00Z"), Instant.parse("2026-03-31T21:00:00Z")));
        assertContiguous(buckets);
    }

    @Test
    void aTwentyEightDayFebruaryHasFourWeekBuckets() {
        List<Bucket> buckets = BucketPlan.of(StatsView.MONTH, LocalDate.of(2026, 2, 10), ISTANBUL, 0);

        assertThat(buckets).extracting(Bucket::label).containsExactly("1", "2", "3", "4");
        assertThat(buckets.get(3).range().to()).isEqualTo(Instant.parse("2026-02-28T21:00:00Z"));
    }

    @Test
    void todayHasEightThreeHourSlots() {
        List<Bucket> buckets = BucketPlan.of(StatsView.TODAY, TODAY, ISTANBUL, 0);

        assertThat(buckets).extracting(Bucket::label)
                .containsExactly("0", "3", "6", "9", "12", "15", "18", "21");
        assertThat(buckets.get(0).range()).isEqualTo(new TimeRange(
                Instant.parse("2026-03-17T21:00:00Z"), Instant.parse("2026-03-18T00:00:00Z")));
        assertThat(buckets.get(7).range().to()).isEqualTo(Instant.parse("2026-03-18T21:00:00Z"));
        assertContiguous(buckets);
    }

    @Test
    void todayCoversTheWholeDayAcrossADaylightSavingChange() {
        // Clocks go forward at 02:00 in Berlin on 2026-03-29: the day has 23 hours.
        List<Bucket> buckets = BucketPlan.of(StatsView.TODAY, LocalDate.of(2026, 3, 29),
                ZoneId.of("Europe/Berlin"), 0);

        assertThat(buckets).hasSize(8);
        assertThat(buckets.get(0).range().from()).isEqualTo(Instant.parse("2026-03-28T23:00:00Z"));
        assertThat(buckets.get(7).range().to()).isEqualTo(Instant.parse("2026-03-29T22:00:00Z"));
        assertContiguous(buckets);
    }

    @Test
    void timeRangeRejectsAnEmptyOrReversedInterval() {
        Instant instant = Instant.parse("2026-03-18T00:00:00Z");

        assertThatThrownBy(() -> new TimeRange(instant, instant))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TimeRange(instant, instant.minusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void assertContiguous(List<Bucket> buckets) {
        for (int i = 1; i < buckets.size(); i++) {
            assertThat(buckets.get(i).range().from()).isEqualTo(buckets.get(i - 1).range().to());
        }
    }
}
