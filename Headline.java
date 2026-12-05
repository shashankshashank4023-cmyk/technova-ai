package com.technova;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

import java.time.Instant;

@Entity
public class Headline {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(nullable = false, length = 500) public String title;
    @Column(nullable = false, length = 1000) public String link;
    @Column(length = 200) public String source;
    @Column(nullable = false) public Instant publishedAt;
    @Column(nullable = false) public Instant fetchedAt;

    public Headline() {}

    public Headline(String title, String link, String source, Instant publishedAt, Instant fetchedAt) {
        this.title = title; this.link = link; this.source = source; this.publishedAt = publishedAt; this.fetchedAt = fetchedAt;
    }
}
