package com.example.specification.stats;

import com.example.specification.FilterGroup;
import com.example.specification.GenericSpecification;
import com.example.specification.domain.Author;
import com.example.specification.domain.AuthorRepository;
import com.example.specification.domain.Book;
import com.example.specification.domain.BookRepository;
import com.example.specification.domain.Genre;
import com.example.specification.domain.TestData;
import com.example.specification.query.FilterExpressionParser;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Seed data and its timestamps are described in {@link TestData}. */
@DataJpaTest
class BucketedCountQueryTest {

    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 18);
    private static final FilterGroup NO_FILTER = null;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private BookRepository bookRepository;

    @Autowired
    private AuthorRepository authorRepository;

    @BeforeEach
    void seed() {
        TestData.seed(authorRepository, bookRepository);
    }

    @Test
    void allTimeStartsAtTheFirstYearWithDataAndZeroFillsEveryGenre() {
        Timeline<Genre> timeline = booksByGenre(ISTANBUL).timeline(StatsView.ALL_TIME, TODAY, NO_FILTER);

        assertThat(timeline.view()).isEqualTo(StatsView.ALL_TIME);
        assertThat(timeline.buckets()).extracting(BucketCounts::label)
                .containsExactly("2024", "2025", "2026");
        assertCounts(timeline.buckets().get(0), 1, 0, 0);
        assertCounts(timeline.buckets().get(1), 0, 0, 0);
        assertCounts(timeline.buckets().get(2), 1, 2, 1);
        assertThat(timeline.buckets().get(1).counts().counts())
                .containsOnlyKeys(Genre.SCIENCE, Genre.FICTION, Genre.HISTORY);
        assertThat(timeline.total()).isEqualTo(5);
    }

    @Test
    void yearBucketsByMonth() {
        Timeline<Genre> timeline = booksByGenre(ISTANBUL).timeline(StatsView.YEAR, TODAY, NO_FILTER);

        assertThat(timeline.buckets()).hasSize(12);
        assertCounts(timeline.buckets().get(0), 1, 0, 0);
        assertCounts(timeline.buckets().get(1), 0, 0, 0);
        assertCounts(timeline.buckets().get(2), 0, 2, 1);
        assertThat(timeline.total()).isEqualTo(4);
    }

    @Test
    void monthBucketsByWeekOfMonth() {
        Timeline<Genre> timeline = booksByGenre(ISTANBUL).timeline(StatsView.MONTH, TODAY, NO_FILTER);

        assertThat(timeline.buckets()).extracting(BucketCounts::label)
                .containsExactly("1", "2", "3", "4", "5");
        assertCounts(timeline.buckets().get(0), 0, 1, 0);
        assertCounts(timeline.buckets().get(2), 0, 1, 1);
        assertThat(timeline.total()).isEqualTo(3);
    }

    @Test
    void todayBucketsByThreeHourSlot() {
        Timeline<Genre> timeline = booksByGenre(ISTANBUL).timeline(StatsView.TODAY, TODAY, NO_FILTER);

        assertThat(timeline.buckets()).extracting(BucketCounts::label)
                .containsExactly("0", "3", "6", "9", "12", "15", "18", "21");
        assertCounts(timeline.buckets().get(0), 0, 0, 1); // 01:30 local
        assertCounts(timeline.buckets().get(2), 0, 1, 0); // 08:30 local
        assertThat(timeline.total()).isEqualTo(2);
    }

    @Test
    void theZoneDecidesWhichDayARowBelongsTo() {
        // 22:30Z on the 17th is "today" in Istanbul but not in UTC.
        Timeline<Genre> timeline = booksByGenre(ZoneOffset.UTC).timeline(StatsView.TODAY, TODAY, NO_FILTER);

        assertCounts(timeline.buckets().get(1), 0, 1, 0); // 05:30Z
        assertThat(timeline.total()).isEqualTo(1);
    }

    @Test
    void clientFilterNarrowsTheCountedRows() {
        FilterGroup filter = FilterExpressionParser.parse("genre eq 'FICTION' or title like 'java'");

        Timeline<Genre> timeline = booksByGenre(ISTANBUL).timeline(StatsView.YEAR, TODAY, filter);

        assertCounts(timeline.buckets().get(0), 1, 0, 0);
        assertCounts(timeline.buckets().get(2), 0, 2, 0);
        assertThat(timeline.total()).isEqualTo(3);
    }

    @Test
    void filterOnANestedToOnePath() {
        FilterGroup filter = FilterExpressionParser.parse("author.country eq 'usa'");

        Timeline<Genre> timeline = booksByGenre(ISTANBUL).timeline(StatsView.ALL_TIME, TODAY, filter);

        assertThat(timeline.buckets()).extracting(BucketCounts::label)
                .containsExactly("2024", "2025", "2026");
        assertThat(timeline.buckets()).extracting(bucket -> bucket.counts().of(Genre.SCIENCE))
                .containsExactly(1L, 0L, 1L);
        assertThat(timeline.total()).isEqualTo(2);
    }

    @Test
    void filterAcrossACollectionCountsEachEntityOnce() {
        // Both Tolkien books match through two sibling rows each (book -> author -> books).
        // Joined directly into the aggregate query that would report FICTION = 4.
        FilterGroup filter = FilterExpressionParser.parse("author.books.pages gt 100");

        Timeline<Genre> timeline = booksByGenre(ISTANBUL).timeline(StatsView.ALL_TIME, TODAY, filter);

        assertThat(timeline.buckets()).extracting(BucketCounts::label)
                .containsExactly("2024", "2025", "2026");
        assertCounts(timeline.buckets().get(0), 1, 0, 0);
        assertCounts(timeline.buckets().get(2), 1, 2, 0);
        assertThat(timeline.total()).isEqualTo(4);
    }

    @Test
    void collectionFilterComposedWithAnotherSpecification() {
        Specification<Book> generic = GenericSpecification.of(
                FilterExpressionParser.parse("author.books.pages gt 100"));
        Specification<Book> fictionOnly = (root, query, cb) -> cb.equal(root.get("genre"), Genre.FICTION);

        Timeline<Genre> timeline = booksByGenre(ISTANBUL)
                .timeline(StatsView.ALL_TIME, TODAY, generic.and(fictionOnly));

        assertThat(timeline.buckets()).extracting(BucketCounts::label).containsExactly("2026");
        assertCounts(timeline.buckets().get(0), 0, 2, 0);
    }

    @Test
    void timeFieldOnANestedEntity() {
        BucketedCountQuery<Book, Genre> query = BucketedCountQuery.of(
                entityManager, Book.class, "genre", Genre.class, "author.registeredAt", ISTANBUL);

        Timeline<Genre> timeline = query.timeline(StatsView.YEAR, TODAY, NO_FILTER);

        assertCounts(timeline.buckets().get(1), 1, 0, 0); // Bloch registered in February
        assertCounts(timeline.buckets().get(2), 0, 2, 0); // Tolkien registered in March
        assertThat(timeline.total()).isEqualTo(3);
        assertThat(query.earliest(NO_FILTER)).contains(Instant.parse("2025-02-01T09:00:00Z"));
    }

    @Test
    void groupFieldOnANestedEntityWithNonEnumKeys() {
        BucketedCountQuery<Book, String> query = BucketedCountQuery.of(
                entityManager, Book.class, "author.country", String.class, "createdAt", ISTANBUL);

        Timeline<String> timeline = query.timeline(StatsView.ALL_TIME, TODAY, NO_FILTER);

        GroupCounts<String> thisYear = timeline.buckets().get(2).counts();
        assertThat(thisYear.of("USA")).isEqualTo(1);
        assertThat(thisYear.of("UK")).isEqualTo(2);
        assertThat(thisYear.of(null)).isEqualTo(1); // the book without an author
        assertThat(timeline.buckets().get(0).counts().of("USA")).isEqualTo(1);
        assertThat(timeline.buckets().get(0).counts().of("UK")).isZero();
        assertThat(timeline.total()).isEqualTo(5);
    }

    @Test
    void countsArbitraryRangesOnALocalDateColumn() {
        BucketedCountQuery<Book, Genre> query = BucketedCountQuery.of(
                entityManager, Book.class, "genre", Genre.class, "publishedDate", ISTANBUL);
        List<TimeRange> ranges = List.of(year(2018), year(2020));

        List<GroupCounts<Genre>> counts = query.count(NO_FILTER, ranges);

        assertThat(counts).hasSize(2);
        assertThat(counts.get(0).counts()).containsEntry(Genre.SCIENCE, 1L).containsEntry(Genre.HISTORY, 0L);
        assertThat(counts.get(1).counts()).containsEntry(Genre.SCIENCE, 0L).containsEntry(Genre.HISTORY, 1L);
        assertThat(query.count(NO_FILTER, List.of())).isEmpty();
    }

    @Test
    void earliestHonoursTheFilter() {
        BucketedCountQuery<Book, Genre> query = booksByGenre(ISTANBUL);

        assertThat(query.earliest(NO_FILTER)).contains(Instant.parse("2024-06-10T09:00:00Z"));
        assertThat(query.earliest(FilterExpressionParser.parse("genre eq FICTION")))
                .contains(Instant.parse("2026-03-03T08:00:00Z"));
        assertThat(query.earliest(FilterExpressionParser.parse("title eq 'missing'"))).isEmpty();
    }

    @Test
    void allTimeWithoutMatchesIsASingleZeroedBucketForTheCurrentYear() {
        Timeline<Genre> timeline = booksByGenre(ISTANBUL).timeline(
                StatsView.ALL_TIME, TODAY, FilterExpressionParser.parse("title eq 'missing'"));

        assertThat(timeline.buckets()).extracting(BucketCounts::label).containsExactly("2026");
        assertCounts(timeline.buckets().get(0), 0, 0, 0);
    }

    @Test
    void distinctAndOrderingSetByASpecificationAreUndone() {
        Specification<Book> spec = (root, query, cb) -> {
            query.distinct(true);
            query.orderBy(cb.asc(root.get("title")));
            return cb.equal(root.get("genre"), Genre.FICTION);
        };

        Timeline<Genre> timeline = booksByGenre(ISTANBUL).timeline(StatsView.YEAR, TODAY, spec);

        assertCounts(timeline.buckets().get(2), 0, 2, 0);
        assertThat(timeline.total()).isEqualTo(2);
    }

    @Test
    void specificationWithAFetchJoinIsRejected() {
        Specification<Book> spec = (root, query, cb) -> {
            root.fetch("author");
            return cb.conjunction();
        };

        assertThatThrownBy(() -> booksByGenre(ISTANBUL).timeline(StatsView.YEAR, TODAY, spec))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fetch joins");
    }

    @Test
    void groupOrTimeFieldAcrossACollectionIsRejected() {
        BucketedCountQuery<Author, Genre> query = BucketedCountQuery.of(
                entityManager, Author.class, "books.genre", Genre.class, "registeredAt", ISTANBUL);

        assertThatThrownBy(() -> query.timeline(StatsView.YEAR, TODAY, NO_FILTER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("books.genre");
    }

    private BucketedCountQuery<Book, Genre> booksByGenre(ZoneId zone) {
        return BucketedCountQuery.of(entityManager, Book.class, "genre", Genre.class, "createdAt", zone);
    }

    private static TimeRange year(int year) {
        return new TimeRange(LocalDate.of(year, 1, 1).atStartOfDay(ISTANBUL).toInstant(),
                LocalDate.of(year + 1, 1, 1).atStartOfDay(ISTANBUL).toInstant());
    }

    private static void assertCounts(BucketCounts<Genre> bucket, long science, long fiction, long history) {
        assertThat(bucket.counts().of(Genre.SCIENCE)).as("SCIENCE in bucket %s", bucket.label()).isEqualTo(science);
        assertThat(bucket.counts().of(Genre.FICTION)).as("FICTION in bucket %s", bucket.label()).isEqualTo(fiction);
        assertThat(bucket.counts().of(Genre.HISTORY)).as("HISTORY in bucket %s", bucket.label()).isEqualTo(history);
    }
}
