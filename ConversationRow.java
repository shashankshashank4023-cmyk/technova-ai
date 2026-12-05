package com.technova;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "conversation", indexes = @Index(name = "idx_conv_client", columnList = "clientId, updatedAt"))
public class ConversationRow {
    @Id @Column(length = 36) public String id;
    @Column(nullable = false, length = 64) public String clientId;
    @Column(nullable = false, length = 200) public String title;
    @Column(nullable = false, length = 16) public String mode;
    @Column(nullable = false) public Instant updatedAt;
    @Column(nullable = false, length = 300000) public String messagesJson;
}
