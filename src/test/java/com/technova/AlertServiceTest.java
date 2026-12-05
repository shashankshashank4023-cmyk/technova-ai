package com.technova;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertServiceTest {
    private static final List<String> KNOWN = List.of("usd_inr", "btc_inr", "temp_bengaluru");

    @Test
    void parsesFxAlert() {
        var p = AlertService.parse("alert me when USD/INR goes above 90", KNOWN);
        assertTrue(p.isPresent());
        assertEquals("usd_inr", p.get().metric());
        assertEquals("ABOVE", p.get().op());
        assertEquals(90.0, p.get().threshold(), 0.001);
    }

    @Test
    void parsesBelowWithCommas() {
        var p = AlertService.parse("notify me if bitcoin falls below 5,000,000", KNOWN);
        assertTrue(p.isPresent());
        assertEquals("btc_inr", p.get().metric());
        assertEquals("BELOW", p.get().op());
        assertEquals(5_000_000.0, p.get().threshold(), 0.001);
    }

    @Test
    void parsesTemperatureAlert() {
        var p = AlertService.parse("alert me when the temperature in Bengaluru is above 35", KNOWN);
        assertTrue(p.isPresent());
        assertEquals("temp_bengaluru", p.get().metric());
    }

    @Test
    void rejectsUnclearAlerts() {
        assertTrue(AlertService.parse("alert me about stuff", KNOWN).isEmpty());
        assertTrue(AlertService.parse("alert me when ethereum goes above 5", KNOWN).isEmpty()); // unknown metric
    }
}
