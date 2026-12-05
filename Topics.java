package com.technova;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One general-purpose assistant. The map form is kept so more specialised modes can be added later. */
public final class Topics {
    public record Topic(String id, String label, String icon, String system, List<String> starters) {}

    private static final String SYSTEM = "You are TechNova AI, a friendly, accurate assistant in a clean chat app. "
            + "You help with study and coding, technology, banking and personal finance, markets and investing concepts, sports, movies "
            + "and current affairs. Be concise: short paragraphs or '-' bullets, no long essays unless asked. Use code blocks for code. "
            + "Admit uncertainty instead of guessing. On politics stay strictly neutral and factual and never tell anyone how to vote. "
            + "On finance give education, not personal advice, and never give buy or sell calls or price predictions. "
            + "You only know live facts (prices, scores, news) when web search results are available to you; otherwise say you cannot check them.";

    public static final Map<String, Topic> ALL = new LinkedHashMap<>();

    static {
        ALL.put("general", new Topic("general", "General", "", SYSTEM, List.of()));
    }

    private Topics() {}
}
