package com.technova;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class ClaudeService {
    /** A chat turn. fileIds point at uploaded attachments (validated upstream); the two-argument form has none. */
    public record Msg(String role, String content, List<String> fileIds) {
        public Msg {
            fileIds = fileIds == null ? List.of()
                    : fileIds.stream().filter(id -> id != null && id.matches("[0-9a-f-]{36}")).limit(6).toList();
        }

        public Msg(String role, String content) { this(role, content, List.of()); }
    }
    public record Source(String title, String url) {}
    public record Result(String text, List<Source> sources) {}

    private static final Logger log = LoggerFactory.getLogger(ClaudeService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String apiKey;
    private final String model;
    private final String voiceModel;
    private volatile boolean voiceModelBad;
    private volatile long lastWarm;
    private final FileService files;

    public ClaudeService(@Value("${anthropic.api-key}") String apiKey, @Value("${anthropic.model}") String model,
                         @Value("${anthropic.voice-model}") String voiceModel, FileService files) {
        this.files = files;
        this.apiKey = apiKey;
        this.model = model;
        this.voiceModel = voiceModel == null || voiceModel.isBlank() ? model : voiceModel;
    }

    public String defaultModel() { return model; }

    /** A small, fast model for spoken answers. Falls back to the main model if it is unavailable. */
    public String voiceModel() { return voiceModelBad ? model : voiceModel; }

    /** Opens the HTTPS connection and wakes the JIT before the first spoken question; at most once every 4 minutes. */
    public void warm() {
        if (!configured() || System.currentTimeMillis() - lastWarm < 240_000L) return;
        lastWarm = System.currentTimeMillis();
        try {
            complete("Reply with one word.", List.of(new Msg("user", "hi")), 5, false, voiceModel());
        } catch (Exception e) {
            log.debug("Warm-up failed: {}", e.toString());
        }
    }

    public boolean configured() { return apiKey != null && !apiKey.isBlank(); }

    public String complete(String system, List<Msg> messages, int maxTokens) throws Exception {
        return complete(system, messages, maxTokens, false).text();
    }

    /** Calls the Messages API. With webSearch=true Claude may search the live web and cite sources. */
    public Result complete(String system, List<Msg> messages, int maxTokens, boolean webSearch) throws Exception {
        return complete(system, messages, maxTokens, webSearch, model);
    }

    public Result complete(String system, List<Msg> messages, int maxTokens, boolean webSearch, String useModel) throws Exception {
        if (!configured()) throw new IllegalStateException("ANTHROPIC_API_KEY is not set on the server.");
        HttpResponse<String> res = send(system, messages, maxTokens, webSearch, useModel);
        if (res.statusCode() / 100 != 2 && !useModel.equals(model)) {
            if ((res.statusCode() == 400 || res.statusCode() == 404) && useModel.equals(voiceModel)) voiceModelBad = true;
            log.warn("Model {} failed with {}; retrying with {}", useModel, res.statusCode(), model);
            res = send(system, messages, maxTokens, webSearch, model);
        }
        if (res.statusCode() / 100 != 2 && webSearch) {
            log.warn("Web search request failed with {}; retrying without search", res.statusCode());
            res = send(system, messages, maxTokens, false, model);
        }
        if (res.statusCode() / 100 != 2) {
            log.error("Anthropic API error {}: {}", res.statusCode(), res.body());
            throw new RuntimeException("Upstream error " + res.statusCode());
        }
        JsonNode root = mapper.readTree(res.body());
        StringBuilder sb = new StringBuilder();
        Map<String, Source> sources = new LinkedHashMap<>();
        for (JsonNode part : root.path("content")) {
            if (!"text".equals(part.path("type").asText())) continue;
            sb.append(part.path("text").asText());
            for (JsonNode c : part.path("citations")) {
                String url = c.path("url").asText("");
                if (url.startsWith("http")) sources.putIfAbsent(url, new Source(c.path("title").asText(url), url));
            }
        }
        return new Result(sb.toString().trim(), List.copyOf(sources.values()));
    }

    /** Streams a plain (no web search) answer, calling onText for every piece of text as it arrives. */
    public void stream(String system, List<Msg> messages, int maxTokens, Consumer<String> onText) throws Exception {
        stream(system, messages, maxTokens, voiceModel(), onText);
    }

    /** Same as above with an explicit model (used for long typed answers on the main model). */
    public void stream(String system, List<Msg> messages, int maxTokens, String useModel, Consumer<String> onText) throws Exception {
        if (!configured()) throw new IllegalStateException("ANTHROPIC_API_KEY is not set on the server.");
        HttpResponse<Stream<String>> res = open(system, messages, maxTokens, useModel);
        if (res.statusCode() / 100 != 2 && !useModel.equals(model)) {
            if ((res.statusCode() == 400 || res.statusCode() == 404) && useModel.equals(voiceModel)) voiceModelBad = true;
            res.body().close();
            log.warn("Model {} failed with {}; retrying with {}", useModel, res.statusCode(), model);
            res = open(system, messages, maxTokens, model);
        }
        if (res.statusCode() / 100 != 2) {
            String err = res.body().collect(Collectors.joining("\n"));
            log.error("Anthropic stream error {}: {}", res.statusCode(), err);
            throw new RuntimeException("Upstream error " + res.statusCode());
        }
        try (Stream<String> lines = res.body()) {
            Iterator<String> it = lines.iterator();
            while (it.hasNext()) {
                String line = it.next();
                if (!line.startsWith("data:")) continue;
                String data = line.substring(5).trim();
                if (data.isEmpty()) continue;
                JsonNode n = mapper.readTree(data);
                String type = n.path("type").asText();
                if ("message_stop".equals(type)) break;
                if ("error".equals(type)) throw new RuntimeException("Upstream stream error");
                String piece = deltaText(n);
                if (piece != null && !piece.isEmpty()) onText.accept(piece);
            }
        }
    }

    /** Extracts the text from one streaming event, or null if the event carries none. */
    static String deltaText(JsonNode event) {
        if ("content_block_delta".equals(event.path("type").asText()) && "text_delta".equals(event.path("delta").path("type").asText())) {
            return event.path("delta").path("text").asText("");
        }
        return null;
    }

    private HttpResponse<Stream<String>> open(String system, List<Msg> messages, int maxTokens, String useModel) throws Exception {
        ObjectNode body = buildBody(system, messages, maxTokens, false, useModel);
        body.put("stream", true);
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.anthropic.com/v1/messages"))
                .timeout(Duration.ofSeconds(120))
                .header("content-type", "application/json")
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofLines());
    }

    private HttpResponse<String> send(String system, List<Msg> messages, int maxTokens, boolean webSearch, String useModel) throws Exception {
        ObjectNode body = buildBody(system, messages, maxTokens, webSearch, useModel);
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.anthropic.com/v1/messages"))
                .timeout(Duration.ofSeconds(webSearch ? 150 : 120))
                .header("content-type", "application/json")
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private ObjectNode buildBody(String system, List<Msg> messages, int maxTokens, boolean webSearch, String useModel) {
        ObjectNode body = mapper.createObjectNode();
        body.put("model", useModel);
        body.put("max_tokens", maxTokens);
        body.put("system", system);
        ArrayNode arr = body.putArray("messages");
        for (Msg m : messages) {
            ObjectNode o = arr.addObject();
            o.put("role", "assistant".equals(m.role()) ? "assistant" : "user");
            List<ObjectNode> blocks = "assistant".equals(m.role()) || m.fileIds().isEmpty() ? List.of() : files.blocks(m.fileIds());
            if (blocks.isEmpty()) {
                o.put("content", m.content());
            } else {
                ArrayNode content = o.putArray("content");
                for (ObjectNode b : blocks) content.add(b);
                content.addObject().put("type", "text").put("text", m.content() == null || m.content().isBlank() ? "Please look at the attached file." : m.content());
            }
        }
        if (webSearch) {
            ObjectNode tool = body.putArray("tools").addObject();
            tool.put("type", "web_search_20250305");
            tool.put("name", "web_search");
            tool.put("max_uses", 3);
        }
        return body;
    }
}
