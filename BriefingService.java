package com.technova;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A short daily briefing written by Claude strictly from the data our pipeline has stored. */
@Service
public class BriefingService {
    private static final String SYSTEM = "You write a short daily briefing for a general reader using ONLY the data provided. "
            + "Format: 'Markets and currency:' one sentence; 'Weather:' one sentence; 'Top stories:' three bullets starting with '- '. "
            + "Maximum 120 words. Neutral tone, no predictions, no investment advice, nothing that is not in the data.";

    private final LiveDataService live;
    private final ClaudeService claude;
    private final Cache<String, Map<String, String>> cache = Caffeine.newBuilder().maximumSize(1).expireAfterWrite(Duration.ofMinutes(30)).build();

    public BriefingService(LiveDataService live, ClaudeService claude) {
        this.live = live;
        this.claude = claude;
    }

    public Map<String, String> briefing() throws Exception {
        Map<String, String> hit = cache.getIfPresent("brief");
        if (hit != null) return hit;
        LiveDataService.Context ctx = live.snapshot();
        Map<String, String> out = new LinkedHashMap<>();
        if (ctx == null) {
            out.put("text", "Live data is still loading. Try again in a minute.");
            out.put("asOf", "");
            return out;
        }
        String text = claude.configured()
                ? claude.complete(SYSTEM, List.of(new ClaudeService.Msg("user", "DATA:\n" + ctx.text())), 450)
                : ctx.text();
        out.put("text", text);
        out.put("asOf", ctx.asOf().toString());
        cache.put("brief", out);
        return out;
    }
}
