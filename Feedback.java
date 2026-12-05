package com.technova;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

import java.time.Instant;

/** A thumbs up (+1) or thumbs down (-1) on an answer. Drives the measured answer-quality figure. */
@Entity
public class Feedback {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(length = 500) public String question;
    @Column(nullable = false) public int rating;
    @Column(nullable = false) public boolean live;
    @Column(nullable = false) public Instant createdAt = Instant.now();
}
