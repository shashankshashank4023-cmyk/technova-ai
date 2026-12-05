package com.technova;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;

/** A file a user attached to a chat message. Images and PDFs keep their bytes; text and DOCX keep extracted text. */
@Entity
@Table(name = "stored_file", indexes = @Index(name = "idx_file_client", columnList = "clientId"))
public class StoredFile {
    @Id @Column(length = 36) public String id;
    @Column(nullable = false, length = 64) public String clientId;
    @Column(nullable = false, length = 200) public String name;
    @Column(nullable = false, length = 10) public String kind;
    @Column(nullable = false, length = 120) public String mime;
    @Column(nullable = false) public long sizeBytes;
    @Column(length = 70000) public String text;
    @Lob public byte[] data;
    @Column(nullable = false) public boolean truncated;
    @Column(nullable = false) public Instant createdAt = Instant.now();
}
