package com.technova;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Profile("!mongo")
public class SqlConversationStore implements ConversationStore {
    private final ConversationRowRepo repo;
    private final ObjectMapper mapper = new ObjectMapper();

    public SqlConversationStore(ConversationRowRepo repo) { this.repo = repo; }

    @Override
    public List<Summary> list(String clientId) {
        return repo.findByClientIdOrderByUpdatedAtDesc(clientId, PageRequest.of(0, 40)).stream()
                .map(r -> new Summary(r.id, r.title, r.mode, r.updatedAt.toString())).toList();
    }

    @Override
    public Optional<Conv> get(String clientId, String id) {
        return repo.findByIdAndClientId(id, clientId).map(r -> {
            try {
                List<Map<String, Object>> msgs = mapper.readValue(r.messagesJson, new TypeReference<List<Map<String, Object>>>() {});
                return new Conv(r.id, r.title, r.mode, r.updatedAt.toString(), msgs);
            } catch (Exception e) {
                return new Conv(r.id, r.title, r.mode, r.updatedAt.toString(), List.of());
            }
        });
    }

    @Override
    public String save(String clientId, String id, String title, String mode, List<Map<String, Object>> messages) {
        ConversationRow r = id == null ? null : repo.findByIdAndClientId(id, clientId).orElse(null);
        if (r == null) {
            r = new ConversationRow();
            r.id = UUID.randomUUID().toString();
            r.clientId = clientId;
        }
        r.title = title;
        r.mode = mode;
        r.updatedAt = Instant.now();
        try { r.messagesJson = mapper.writeValueAsString(messages); } catch (Exception e) { throw new IllegalArgumentException("Conversation could not be saved."); }
        return repo.save(r).id;
    }

    @Override
    public void delete(String clientId, String id) { repo.deleteByIdAndClientId(id, clientId); }

    @Override
    public String kind() { return "sql"; }
}
