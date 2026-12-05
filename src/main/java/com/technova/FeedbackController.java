package com.technova;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** Collects thumbs up/down so answer quality is measured, not guessed. */
@RestController
@RequestMapping("/api")
public class FeedbackController {
    public record FeedbackRequest(String question, Integer rating, Boolean live) {}

    private final FeedbackRepo feedback;
    private final LiveDataService live;
    private final KnowledgeStore store;
    private final ImageService images;
    private final AlertService alerts;
    private final ChatLogRepo logs;
    private final ConversationStore conversations;

    public FeedbackController(FeedbackRepo feedback, LiveDataService live, KnowledgeStore store, ImageService images, AlertService alerts,
                              ChatLogRepo logs, ConversationStore conversations) {
        this.feedback = feedback; this.live = live; this.store = store; this.images = images; this.alerts = alerts;
        this.logs = logs; this.conversations = conversations;
    }

    @PostMapping("/feedback")
    public ResponseEntity<?> rate(@RequestBody FeedbackRequest req) {
        if (req.rating() == null || (req.rating() != 1 && req.rating() != -1)) return ChatController.err(HttpStatus.BAD_REQUEST, "Rating must be 1 or -1.");
        Feedback f = new Feedback();
        String q = req.question() == null ? "" : req.question().trim();
        f.question = q.length() > 500 ? q.substring(0, 500) : q;
        f.rating = req.rating();
        f.live = Boolean.TRUE.equals(req.live());
        feedback.save(f);
        return ResponseEntity.ok(Map.of("ok", true));
    }

    @GetMapping("/metrics")
    public Map<String, Object> metrics() {
        long up = feedback.countByRating(1), down = feedback.countByRating(-1);
        long liveUp = feedback.countByLiveAndRating(true, 1), liveDown = feedback.countByLiveAndRating(true, -1);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ratings", up + down);
        m.put("helpful", up);
        m.put("helpfulPct", up + down == 0 ? 0 : Math.round(100.0 * up / (up + down)));
        m.put("liveRatings", liveUp + liveDown);
        m.put("liveHelpfulPct", liveUp + liveDown == 0 ? 0 : Math.round(100.0 * liveUp / (liveUp + liveDown)));
        m.put("dataPoints", live.dataPointCount());
        m.put("headlines", live.headlineCount());
        m.put("storedAnswers", store.recent(50).size());
        m.put("images", images.count());
        m.put("activeAlerts", alerts.activeCount());
        m.put("imageProvider", images.activeProvider());
        m.put("chats", logs.count());
        Map<String, Object> byMode = new LinkedHashMap<>();
        for (String mode : new String[]{"chat", "think", "build", "create"}) byMode.put(mode, logs.countByMode(mode));
        m.put("byMode", byMode);
        Double avg = logs.averageLatency();
        m.put("avgLatencyMs", avg == null ? 0 : Math.round(avg));
        m.put("conversationStore", conversations.kind());
        return m;
    }
}
