package com.technova;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(name = "stored_answer", indexes = @Index(name = "idx_sa_lookup", columnList = "topic, question, createdMs"))
public class StoredAnswer {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(nullable = false, length = 40) public String topic;
    @Column(nullable = false, length = 500) public String question;
    @Column(nullable = false, length = 20000) public String answer;
    @Column(length = 4000) public String sourcesJson;
    @Column(length = 40) public String asOf;
    @Column(nullable = false) public long createdMs;
}
