package com.technova;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/** Database-backed store of verified live answers (replaces the earlier JSON file). */
@Service
public class KnowledgeStore {
    public record Item(String topic, String question, String answer, List<ClaudeService.Source> sources, String asOf, long ts) {}

    private final StoredAnswerRepo repo;
    private final ObjectMapper mapper = new ObjectMapper();

    public KnowledgeStore(StoredAnswerRepo repo) { this.repo = repo; }

    public Optional<Item> fresh(String topic, String question, long ttlMs) {
        long min = System.currentTimeMillis() - ttlMs;
        return repo.findFirstByTopicAndQuestionAndCreatedMsGreaterThanOrderByCreatedMsDesc(topic, clip(question, 500), min).map(this::toItem);
    }

    public void put(Item i) {
        StoredAnswer a = new StoredAnswer();
        a.topic = clip(i.topic(), 40);
        a.question = clip(i.question(), 500);
        a.answer = clip(i.answer(), 20000);
        a.asOf = i.asOf();
        a.createdMs = i.ts();
        try { a.sourcesJson = clip(mapper.writeValueAsString(i.sources()), 4000); } catch (Exception e) { a.sourcesJson = "[]"; }
        if (a.sourcesJson.length() >= 4000) a.sourcesJson = "[]"; // truncated JSON would be invalid
        repo.save(a);
    }

    public List<Item> recent(int n) {
        return repo.findAllByOrderByCreatedMsDesc(PageRequest.of(0, Math.max(1, Math.min(n, 50)))).stream().map(this::toItem).toList();
    }

    private Item toItem(StoredAnswer a) {
        List<ClaudeService.Source> sources;
        try { sources = mapper.readValue(a.sourcesJson == null ? "[]" : a.sourcesJson, new TypeReference<List<ClaudeService.Source>>() {}); }
        catch (Exception e) { sources = List.of(); }
        return new Item(a.topic, a.question, a.answer, sources, a.asOf, a.createdMs);
    }

    private static String clip(String s, int max) { return s == null ? "" : s.length() > max ? s.substring(0, max) : s; }
}
