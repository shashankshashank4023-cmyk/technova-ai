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
}
