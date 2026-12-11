package com.example.specification.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Shared seed data for the specification tests. The {@code createdAt} /
 * {@code registeredAt} instants are fixed so the statistics tests can assert
 * exact buckets; they are written for "today" = 2026-03-18 in Europe/Istanbul
 * (UTC+3).
 */
public final class TestData {

    private TestData() {
    }

    public static void seed(AuthorRepository authorRepository, BookRepository bookRepository) {
        Author knuth = author("Donald Knuth", "USA", "2025-02-01T09:00:00Z");
        knuth.addBook(book("The Art of Computer Programming", 650,
                "120.00", LocalDate.of(1968, 1, 1), Genre.SCIENCE, "2024-06-10T09:00:00Z"));

        Author bloch = author("Joshua Bloch", "USA", "2026-02-10T09:00:00Z");
        bloch.addBook(book("Effective Java", 412,
                "45.50", LocalDate.of(2018, 1, 6), Genre.SCIENCE, "2026-01-15T10:00:00Z"));

        Author tolkien = author("J.R.R. Tolkien", "UK", "2026-03-10T09:00:00Z");
        tolkien.addBook(book("The Hobbit", 310,
                "15.99", LocalDate.of(1937, 9, 21), Genre.FICTION, "2026-03-03T08:00:00Z"));
        // 08:30 Istanbul time on 2026-03-18.
        tolkien.addBook(book("The Lord of the Rings", 1178,
                "29.99", LocalDate.of(1954, 7, 29), Genre.FICTION, "2026-03-18T05:30:00Z"));

        authorRepository.saveAll(List.of(knuth, bloch, tolkien));

        // A book without an author, for null checks. Created at 01:30 Istanbul
        // time on 2026-03-18, which is still 2026-03-17 in UTC.
        bookRepository.save(book("Anonymous Chronicle", 200,
                "9.99", LocalDate.of(2020, 5, 1), Genre.HISTORY, "2026-03-17T22:30:00Z"));
    }

    private static Author author(String name, String country, String registeredAt) {
        Author author = new Author(name, country);
        author.setRegisteredAt(Instant.parse(registeredAt));
        return author;
    }

    private static Book book(String title, int pages, String price, LocalDate publishedDate,
                             Genre genre, String createdAt) {
        Book book = new Book(title, pages, new BigDecimal(price), publishedDate, genre);
        book.setCreatedAt(Instant.parse(createdAt));
        return book;
    }
}
