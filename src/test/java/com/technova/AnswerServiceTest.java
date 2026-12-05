package com.technova;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnswerServiceTest {
    @Test
    void detectsLiveQuestions() {
        assertTrue(AnswerService.looksLive("What is the Nifty 50 today?"));
        assertTrue(AnswerService.looksLive("Who won the match yesterday"));
    }

    @Test
    void leavesTimelessQuestionsAlone() {
        assertFalse(AnswerService.looksLive("Explain recursion with an example"));
        assertFalse(AnswerService.looksLive(null));
    }

    @Test
    void hasDefaultTopic() {
        assertNotNull(Topics.ALL.get("general"));
    }

    @Test
    void buildsOfflineReplyWithLiveSnapshot() {
        var snap = new LiveDataService.Context("- USD/INR = ₹93.07 (as of 5 Dec, 9:00 PM IST)\n", java.time.Instant.now());
        String matched = AnswerService.offlineReply("usd rate", "chat", false, true, snap);
        assertTrue(matched.contains("TechNova Data Store"));
        assertTrue(matched.contains("USD/INR"));
        String general = AnswerService.offlineReply("explain recursion", "think", false, false, snap);
        assertTrue(general.contains("Live Data Demo Mode"));
        assertTrue(general.contains("ANTHROPIC_API_KEY"));
    }
}
