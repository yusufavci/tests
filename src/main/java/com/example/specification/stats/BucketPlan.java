package com.example.specification.stats;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns a {@link StatsView} into the concrete, contiguous buckets to count.
 * All boundaries are calendar boundaries in the given zone; pure date maths,
 * no persistence involved.
 */
public final class BucketPlan {

    private BucketPlan() {
    }

    /**
     * @param today     the current date in {@code zone}
     * @param firstYear first year of the {@link StatsView#ALL_TIME} view
     *                  (ignored by the other views; clamped to the current year)
     */
    public static List<Bucket> of(StatsView view, LocalDate today, ZoneId zone, int firstYear) {
        return switch (view) {
            case ALL_TIME -> years(Math.min(firstYear, today.getYear()), today.getYear(), zone);
            case YEAR -> months(today.getYear(), zone);
            case MONTH -> weeksOfMonth(YearMonth.from(today), zone);
            case TODAY -> threeHourSlots(today, zone);
        };
    }

    /** Labels are the years: {@code "2024"}, {@code "2025"}, ... */
    static List<Bucket> years(int firstYear, int lastYear, ZoneId zone) {
        List<Bucket> buckets = new ArrayList<>();
        for (int year = firstYear; year <= lastYear; year++) {
            buckets.add(bucket(String.valueOf(year),
                    LocalDate.of(year, 1, 1), LocalDate.of(year + 1, 1, 1), zone));
        }
        return buckets;
    }

    /** Labels are the month numbers {@code "1"} to {@code "12"}. */
    static List<Bucket> months(int year, ZoneId zone) {
        List<Bucket> buckets = new ArrayList<>();
        for (int month = 1; month <= 12; month++) {
            LocalDate first = LocalDate.of(year, month, 1);
            buckets.add(bucket(String.valueOf(month), first, first.plusMonths(1), zone));
        }
        return buckets;
    }

    /**
     * Labels {@code "1"} to {@code "5"}: days 1-7, 8-14, 15-21, 22-28 and
     * 29-end. A 28-day February has no fifth bucket.
     */
    static List<Bucket> weeksOfMonth(YearMonth month, ZoneId zone) {
        LocalDate nextMonth = month.plusMonths(1).atDay(1);
        List<Bucket> buckets = new ArrayList<>();
        for (int week = 0; week < 5; week++) {
            LocalDate from = month.atDay(1).plusDays(7L * week);
            if (!from.isBefore(nextMonth)) {
                break;
            }
            LocalDate to = week == 4 ? nextMonth : from.plusDays(7);
            buckets.add(bucket(String.valueOf(week + 1), from, to, zone));
        }
        return buckets;
    }

    /** Labels are the slot start hours: {@code "0"}, {@code "3"}, ... {@code "21"}. */
    static List<Bucket> threeHourSlots(LocalDate day, ZoneId zone) {
        List<Bucket> buckets = new ArrayList<>();
        for (int hour = 0; hour < 24; hour += 3) {
            Instant from = hour == 0
                    ? day.atStartOfDay(zone).toInstant()
                    : day.atTime(hour, 0).atZone(zone).toInstant();
            Instant to = hour == 21
                    ? day.plusDays(1).atStartOfDay(zone).toInstant()
                    : day.atTime(hour + 3, 0).atZone(zone).toInstant();
            buckets.add(new Bucket(String.valueOf(hour), new TimeRange(from, to)));
        }
        return buckets;
    }

    private static Bucket bucket(String label, LocalDate from, LocalDate to, ZoneId zone) {
        return new Bucket(label,
                new TimeRange(from.atStartOfDay(zone).toInstant(), to.atStartOfDay(zone).toInstant()));
    }
}
