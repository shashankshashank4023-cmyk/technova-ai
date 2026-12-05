package com.technova;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;

import java.time.Instant;

@Entity
public class StoredImage {
    @Id @Column(length = 36) public String id;
    @Column(length = 1200) public String prompt;
    @Column(nullable = false, length = 40) public String mime;
    @Column(nullable = false, length = 20) public String provider;
    @Lob @Column(nullable = false) public byte[] data;
    @Column(nullable = false) public Instant createdAt = Instant.now();
}
