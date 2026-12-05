package com.technova;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface ConversationRowRepo extends JpaRepository<ConversationRow, String> {
    List<ConversationRow> findByClientIdOrderByUpdatedAtDesc(String clientId, Pageable page);

    Optional<ConversationRow> findByIdAndClientId(String id, String clientId);

    @Transactional
    long deleteByIdAndClientId(String id, String clientId);
}
