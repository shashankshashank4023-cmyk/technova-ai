package com.technova;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

import java.time.Instant;

/** One row per answered question, for analytics: latency, mode, grounding and verification. No answer text is kept. */
@Entity
public class ChatLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(nullable = false) public Instant ts = Instant.now();
    @Column(nullable = false, length = 16) public String mode;
    @Column(length = 500) public String question;
    public boolean live;
    public boolean dataUsed;
    public boolean verified;
    public int sourceCount;
    public int answerChars;
    public long latencyMs;
    @Column(length = 160) public String note;
}
