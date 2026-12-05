package com.technova;

import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface MongoConversationRepo extends MongoRepository<ConversationDoc, String> {
    List<ConversationDoc> findByClientIdOrderByUpdatedAtDesc(String clientId, Pageable page);

    Optional<ConversationDoc> findByIdAndClientId(String id, String clientId);

    long deleteByIdAndClientId(String id, String clientId);
}
