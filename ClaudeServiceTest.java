package com.technova;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ClaudeServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void extractsTextFromStreamingEvent() throws Exception {
        String event = "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello\"}}";
        assertEquals("Hello", ClaudeService.deltaText(mapper.readTree(event)));
    }

    @Test
    void ignoresOtherEvents() throws Exception {
        assertNull(ClaudeService.deltaText(mapper.readTree("{\"type\":\"message_start\"}")));
        assertNull(ClaudeService.deltaText(mapper.readTree("{\"type\":\"content_block_delta\",\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"x\"}}")));
    }
}
