package com.example.specification.web;

import com.example.specification.domain.Book;
import com.example.specification.domain.BookRepository;
import com.example.specification.domain.Genre;
import com.example.specification.stats.BucketCounts;
import com.example.specification.stats.BucketedCountQuery;
import com.example.specification.stats.StatsView;
import com.example.specification.stats.Timeline;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Demo controller showing the intended wiring: the controller only binds the
 * generic {@link QueryRequest} DTO, registers its endpoint-specific field
 * mappings, and hands the derived Specification and Pageable to the
 * repository. The statistics endpoint feeds the same filter into a
 * {@link BucketedCountQuery}.
 */
@RestController
@RequestMapping("/books")
class BookSearchController {

    /** Client-facing field names translated to entity paths. */
    private static final Map<String, String> FIELD_MAPPINGS = Map.of(
            "authorName", "author.name",
            "authorCountry", "author.country");

    private final BookRepository repository;
    private final EntityManager entityManager;
    private final Clock clock;

    BookSearchController(BookRepository repository, EntityManager entityManager, Clock clock) {
        this.repository = repository;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @GetMapping("/search")
    Page<Book> search(@ModelAttribute QueryRequest query) {
        query.withFieldMappings(FIELD_MAPPINGS);
        return repository.findAll(query.<Book>toSpecification(), query.toPageable());
    }

    /** Book counts per genre, bucketed by creation time; accepts the same {@code filter} as the search. */
    @GetMapping("/statistics")
    StatisticsResponse statistics(@RequestParam(defaultValue = "ALL_TIME") StatsView view,
                                  @ModelAttribute QueryRequest query) {
        query.withFieldMappings(FIELD_MAPPINGS);
        Timeline<Genre> timeline = BucketedCountQuery
                .of(entityManager, Book.class, "genre", Genre.class, "createdAt", clock.getZone())
                .timeline(view, LocalDate.now(clock), query.toFilterGroup());
        return StatisticsResponse.from(timeline);
    }

    record StatisticsResponse(StatsView view, List<BucketResponse> buckets, long total) {

        static StatisticsResponse from(Timeline<Genre> timeline) {
            return new StatisticsResponse(timeline.view(),
                    timeline.buckets().stream().map(BucketResponse::from).toList(),
                    timeline.total());
        }
    }

    record BucketResponse(String label, Map<Genre, Long> counts, long total) {

        static BucketResponse from(BucketCounts<Genre> bucket) {
            return new BucketResponse(bucket.label(), bucket.counts().counts(), bucket.total());
        }
    }
}
