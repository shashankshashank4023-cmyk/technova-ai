package com.technova;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class LiveController {
    public record AlertRequest(String text) {}

    private final LiveDataService live;
    private final AlertService alerts;
    private final BriefingService briefing;

    public LiveController(LiveDataService live, AlertService alerts, BriefingService briefing) {
        this.live = live;
        this.alerts = alerts;
        this.briefing = briefing;
    }

    @GetMapping("/live/summary")
    public List<Map<String, Object>> summary() { return live.summary(); }

    @GetMapping("/live/series")
    public List<Map<String, Object>> series(@RequestParam String metric, @RequestParam(defaultValue = "24") int hours) {
        return live.series(metric, hours);
    }

    @GetMapping("/live/headlines")
    public List<Map<String, Object>> headlines(@RequestParam(defaultValue = "10") int limit) { return live.headlineList(limit); }

    @GetMapping("/briefing")
    public ResponseEntity<?> briefing() {
        try {
            return ResponseEntity.ok(briefing.briefing());
        } catch (Exception e) {
            return ChatController.err(HttpStatus.BAD_GATEWAY, "Could not write the briefing. Try again.");
        }
    }

    @PostMapping("/alerts")
    public Map<String, Object> createAlert(@RequestBody AlertRequest req) { return alerts.create(req.text()); }

    @GetMapping("/alerts")
    public List<Map<String, Object>> listAlerts() { return alerts.list(); }

    @DeleteMapping("/alerts/{id}")
    public void deleteAlert(@PathVariable long id) { alerts.delete(id); }

    @GetMapping("/alerts/due")
    public List<Map<String, Object>> due() { return alerts.due(); }
}
