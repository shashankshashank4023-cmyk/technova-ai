package com.technova;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.annotation.PreDestroy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

@RestController
@RequestMapping("/api")
public class ChatController {
    private static final Set<String> MODES = Set.of("chat", "think", "build", "create");
    public record ChatRequest(String topic, Boolean voice, Boolean live, String mode, Boolean verify, List<ClaudeService.Msg> messages) {}
    public record QuizRequest(String subject, Integer count) {}

    private final ClaudeService claude;
    private final AnswerService answers;
    private final KnowledgeStore store;
    private final ChatLogRepo logs;
    private final FileService files;
    private final ObjectMapper mapper = new ObjectMapper();
    private final ExecutorService streams = Executors.newCachedThreadPool();

    @PreDestroy
    void shutdown() { streams.shutdownNow(); }

    public ChatController(ClaudeService claude, AnswerService answers, KnowledgeStore store, ChatLogRepo logs, FileService files) {
        this.files = files;
        this.claude = claude;
        this.answers = answers;
        this.store = store;
        this.logs = logs;
    }

    @GetMapping("/topics")
    public Object topics() { return Topics.ALL.values(); }

    @GetMapping("/health")
    public Map<String, Object> health() { return Map.of("status", "ok", "aiConfigured", claude.configured()); }

    @GetMapping("/knowledge")
    public Object knowledge() { return store.recent(20); }

    @PostMapping("/chat")
    public ResponseEntity<?> chat(@RequestBody ChatRequest req, @RequestHeader(value = "X-Client-Id", required = false) String client) {
        if (req.messages() == null || req.messages().isEmpty()) return err(HttpStatus.BAD_REQUEST, "Send at least one message.");
        Topics.Topic t = Topics.ALL.getOrDefault(req.topic(), Topics.ALL.get("general"));
        boolean voice = Boolean.TRUE.equals(req.voice());
        List<ClaudeService.Msg> msgs = new ArrayList<>();
        List<ClaudeService.Msg> in = req.messages();
        for (ClaudeService.Msg m : in.subList(Math.max(0, in.size() - 12), in.size())) {
            String c = m.content() == null ? "" : m.content();
            msgs.add(new ClaudeService.Msg("assistant".equals(m.role()) ? "assistant" : "user", c.length() > 4000 ? c.substring(0, 4000) : c, voice ? List.of() : m.fileIds()));
        }
        if (!"user".equals(msgs.get(msgs.size() - 1).role())) return err(HttpStatus.BAD_REQUEST, "The last message must come from the user.");
        String mode = req.mode() != null && MODES.contains(req.mode()) ? req.mode() : "chat";
        long t0 = System.nanoTime();
        try {
            List<ClaudeService.Msg> use = voice ? msgs : files.prepare(client, msgs);
            AnswerService.Answer a = answers.answer(t, use, voice, req.live(), mode, Boolean.TRUE.equals(req.verify()));
            log(mode, msgs.get(msgs.size() - 1).content(), a, (System.nanoTime() - t0) / 1_000_000);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("reply", a.reply());
            out.put("sources", a.sources());
            out.put("live", a.live());
            out.put("asOf", a.asOf());
            out.put("cached", a.cached());
            out.put("dataUsed", a.dataUsed());
            out.put("dataAsOf", a.dataAsOf());
            out.put("verified", a.verified());
            out.put("note", a.note());
            out.put("mode", mode);
            return ResponseEntity.ok(out);
        } catch (IllegalStateException e) {
            return err(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        } catch (Exception e) {
            return err(HttpStatus.BAD_GATEWAY, "The AI service is busy. Please try again.");
        }
    }

    private void log(String mode, String question, AnswerService.Answer a, long ms) {
        try {
            ChatLog l = new ChatLog();
            l.mode = mode;
            l.question = question.length() > 500 ? question.substring(0, 500) : question;
            l.live = a.live();
            l.dataUsed = a.dataUsed();
            l.verified = a.verified();
            l.sourceCount = a.sources().size();
            l.answerChars = a.reply().length();
            l.latencyMs = ms;
            l.note = a.note() != null && a.note().length() > 160 ? a.note().substring(0, 160) : a.note();
            logs.save(l);
        } catch (Exception ignored) {
            // analytics must never break a chat answer
        }
    }

    /**
     * Streams answers as server-sent events. Events: "t" (a piece of text as a JSON string), "meta" (JSON about the finished
     * answer), "fallback" (this answer needs web search or a second pass; use POST /api/chat), "done" and "error".
     * Voice requests use the fast voice model with no web search; typed chat, build and create use the main model.
     */
    @PostMapping("/chat/stream")
    public ResponseEntity<SseEmitter> stream(@RequestBody ChatRequest req, @RequestHeader(value = "X-Client-Id", required = false) String client) {
        boolean voice = Boolean.TRUE.equals(req.voice());
        String mode = req.mode() != null && MODES.contains(req.mode()) ? req.mode() : "chat";
        SseEmitter em = new SseEmitter(voice ? 75_000L : 200_000L);
        List<ClaudeService.Msg> msgs = new ArrayList<>();
        List<ClaudeService.Msg> in = req.messages() == null ? List.of() : req.messages();
        int clip = voice ? 1500 : 4000;
        for (ClaudeService.Msg m : in.subList(Math.max(0, in.size() - (voice ? 8 : 12)), in.size())) {
            String c = m.content() == null ? "" : m.content();
            msgs.add(new ClaudeService.Msg("assistant".equals(m.role()) ? "assistant" : "user", c.length() > clip ? c.substring(0, clip) : c, voice ? List.of() : m.fileIds()));
        }
        Topics.Topic t = Topics.ALL.getOrDefault(req.topic(), Topics.ALL.get("general"));
        streams.execute(() -> {
            try {
                if (msgs.isEmpty() || !"user".equals(msgs.get(msgs.size() - 1).role())) throw new IllegalArgumentException("Send a question to answer.");
                String question = msgs.get(msgs.size() - 1).content();
                if (voice) {
                    if (!claude.configured()) {
                        pieceSender(em, null).accept(answers.voiceFallback(question));
                    } else {
                        claude.stream(answers.voiceSystem(t, question), msgs, 200, pieceSender(em, null));
                    }
                } else {
                    List<ClaudeService.Msg> use = files.prepare(client, msgs);
                    Optional<AnswerService.StreamPlan> plan = answers.streamPlan(t, use, mode, req.live(), Boolean.TRUE.equals(req.verify()));
                    if (plan.isEmpty()) {
                        em.send(SseEmitter.event().name("fallback").data("{}"));
                        return;
                    }
                    AnswerService.StreamPlan p = plan.get();
                    StringBuilder acc = new StringBuilder();
                    long t0 = System.nanoTime();
                    claude.stream(p.system(), use, p.maxTokens(), claude.defaultModel(), pieceSender(em, acc));
                    AnswerService.Answer a = new AnswerService.Answer(acc.toString(), List.of(), false, Instant.now().toString(), false,
                            p.dataUsed(), p.dataAsOf(), false, "");
                    log(mode, question, a, (System.nanoTime() - t0) / 1_000_000);
                    Map<String, Object> meta = new LinkedHashMap<>();
                    meta.put("live", false);
                    meta.put("asOf", a.asOf());
                    meta.put("dataUsed", a.dataUsed());
                    meta.put("dataAsOf", a.dataAsOf());
                    meta.put("mode", mode);
                    em.send(SseEmitter.event().name("meta").data(mapper.writeValueAsString(meta)));
                }
                em.send(SseEmitter.event().name("done").data("{}"));
            } catch (Exception e) {
                try {
                    boolean known = e instanceof IllegalStateException || e instanceof IllegalArgumentException;
                    em.send(SseEmitter.event().name("error").data(mapper.writeValueAsString(known ? e.getMessage() : "The answer failed. Please try again.")));
                } catch (Exception ignored) {
                    // connection already closed
                }
            } finally {
                em.complete();
            }
        });
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM)
                .header("Cache-Control", "no-cache").header("X-Accel-Buffering", "no").body(em);
    }

    private Consumer<String> pieceSender(SseEmitter em, StringBuilder acc) {
        return text -> {
            try {
                if (acc != null) acc.append(text);
                em.send(SseEmitter.event().name("t").data(mapper.writeValueAsString(text)));
            } catch (IOException e) {
                throw new UncheckedIOException(e); // client left: stop reading from the model
            }
        };
    }

    /** Called when the voice assistant opens, so the first spoken question does not pay for connection set-up. */
    @PostMapping("/voice/warm")
    public Map<String, Object> warm() {
        streams.execute(claude::warm);
        return Map.of("ok", true);
    }

    @PostMapping("/quiz")
    public ResponseEntity<?> quiz(@RequestBody QuizRequest req) {
        String subject = req.subject() == null ? "" : req.subject().trim();
        if (subject.isEmpty() || subject.length() > 120) return err(HttpStatus.BAD_REQUEST, "Enter a subject (max 120 chars).");
        int n = Math.min(Math.max(req.count() == null ? 5 : req.count(), 3), 10);
        String system = "You write multiple-choice quizzes. Reply with ONLY a JSON array, no prose, no code fences. "
                + "Each item: {\"q\":string,\"options\":[4 strings],\"answer\":0-3 index,\"explain\":one short sentence}.";
        try {
            String raw = claude.complete(system, List.of(new ClaudeService.Msg("user", "Create " + n + " questions on: " + subject)), 1800);
            String json = raw.replaceAll("(?s)^.*?(\\[)", "[").replaceAll("(?s)\\][^\\]]*$", "]");
            JsonNode parsed = mapper.readTree(json);
            if (!parsed.isArray() || parsed.isEmpty()) throw new IllegalStateException("bad quiz");
            return ResponseEntity.ok(parsed);
        } catch (IllegalStateException e) {
            return err(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        } catch (Exception e) {
            return err(HttpStatus.BAD_GATEWAY, "Could not build a quiz. Try again.");
        }
    }

    static ResponseEntity<Map<String, String>> err(HttpStatus s, String msg) {
        return ResponseEntity.status(s).body(Map.of("error", msg));
    }
}
