package com.technova;

import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Profile("mongo")
public class MongoConversationStore implements ConversationStore {
    private final MongoConversationRepo repo;

    public MongoConversationStore(MongoConversationRepo repo) { this.repo = repo; }

    @Override
    public List<Summary> list(String clientId) {
        return repo.findByClientIdOrderByUpdatedAtDesc(clientId, PageRequest.of(0, 40)).stream()
                .map(d -> new Summary(d.id, d.title, d.mode, d.updatedAt.toString())).toList();
    }

    @Override
    public Optional<Conv> get(String clientId, String id) {
        return repo.findByIdAndClientId(id, clientId)
                .map(d -> new Conv(d.id, d.title, d.mode, d.updatedAt.toString(), d.messages));
    }

    @Override
    public String save(String clientId, String id, String title, String mode, List<Map<String, Object>> messages) {
        ConversationDoc d = id == null ? null : repo.findByIdAndClientId(id, clientId).orElse(null);
        if (d == null) {
            d = new ConversationDoc();
            d.id = UUID.randomUUID().toString();
            d.clientId = clientId;
        }
        d.title = title;
        d.mode = mode;
        d.updatedAt = Instant.now();
        d.messages = messages;
        return repo.save(d).id;
    }

    @Override
    public void delete(String clientId, String id) { repo.deleteByIdAndClientId(id, clientId); }

    @Override
    public String kind() { return "mongodb"; }
}
