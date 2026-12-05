package com.technova;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Server-side chat history, scoped to an anonymous per-browser client id (X-Client-Id).
 * This is not authentication: add real sign-in (for example Microsoft Entra ID) before storing sensitive data.
 */
@RestController
@RequestMapping("/api/conversations")
public class ConversationController {
    public record SaveRequest(String id, String title, String mode, List<Map<String, Object>> messages) {}

    private static final Pattern CLIENT = Pattern.compile("^[A-Za-z0-9-]{8,64}$");
    private static final Pattern KEY = Pattern.compile("^[A-Za-z0-9_]{1,40}$");
    private static final Set<String> MODES = Set.of("chat", "think", "build", "create");
    private static final int MAX_MESSAGES = 120, MAX_CHARS = 250_000;

    private final ConversationStore store;

    public ConversationController(ConversationStore store) { this.store = store; }

    @GetMapping
    public ResponseEntity<?> list(@RequestHeader(value = "X-Client-Id", required = false) String client) {
        if (!valid(client)) return ChatController.err(HttpStatus.BAD_REQUEST, "Missing client id.");
        return ResponseEntity.ok(store.list(client));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> get(@RequestHeader(value = "X-Client-Id", required = false) String client, @PathVariable String id) {
        if (!valid(client)) return ChatController.err(HttpStatus.BAD_REQUEST, "Missing client id.");
        return store.get(client, id).<ResponseEntity<?>>map(ResponseEntity::ok).orElseGet(() -> ChatController.err(HttpStatus.NOT_FOUND, "Not found."));
    }

    @PostMapping
    public ResponseEntity<?> save(@RequestHeader(value = "X-Client-Id", required = false) String client, @RequestBody SaveRequest req) {
        if (!valid(client)) return ChatController.err(HttpStatus.BAD_REQUEST, "Missing client id.");
        if (req.messages() == null || req.messages().isEmpty() || req.messages().size() > MAX_MESSAGES)
            return ChatController.err(HttpStatus.BAD_REQUEST, "A conversation needs 1 to " + MAX_MESSAGES + " messages.");
        List<Map<String, Object>> clean = new ArrayList<>();
        for (Map<String, Object> m : req.messages()) {
            Object c = clean(m, 0);
            if (c instanceof Map<?, ?> cm) {
                @SuppressWarnings("unchecked") Map<String, Object> typed = (Map<String, Object>) cm;
                clean.add(typed);
            }
        }
        if (clean.toString().length() > MAX_CHARS) return ChatController.err(HttpStatus.PAYLOAD_TOO_LARGE, "Conversation is too large to save.");
        String title = req.title() == null || req.title().isBlank() ? "New chat" : req.title().trim();
        if (title.length() > 120) title = title.substring(0, 120);
        String mode = req.mode() != null && MODES.contains(req.mode()) ? req.mode() : "chat";
        String id = req.id() != null && req.id().matches("^[A-Za-z0-9-]{8,40}$") ? req.id() : null;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", store.save(client, id, title, mode, clean));
        return ResponseEntity.ok(out);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@RequestHeader(value = "X-Client-Id", required = false) String client, @PathVariable String id) {
        if (!valid(client)) return ChatController.err(HttpStatus.BAD_REQUEST, "Missing client id.");
        store.delete(client, id);
        return ResponseEntity.noContent().build();
    }

    private static boolean valid(String client) { return client != null && CLIENT.matcher(client).matches(); }

    /** Keeps only safe keys (no dots or $ that MongoDB rejects) and primitive values, to a bounded depth. */
    private static Object clean(Object o, int depth) {
        if (depth > 5) return null;
        if (o instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                String k = String.valueOf(e.getKey());
                if (!KEY.matcher(k).matches()) continue;
                Object v = clean(e.getValue(), depth + 1);
                if (v != null) out.put(k, v);
            }
            return out;
        }
        if (o instanceof List<?> l) {
            List<Object> out = new ArrayList<>();
            for (Object x : l) { Object v = clean(x, depth + 1); if (v != null) out.add(v); }
            return out;
        }
        if (o instanceof String || o instanceof Number || o instanceof Boolean) return o;
        return null;
    }
}
