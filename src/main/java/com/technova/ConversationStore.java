package com.technova;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Where chat history lives: MongoDB when the "mongo" profile is active, the SQL database otherwise. */
public interface ConversationStore {
    record Summary(String id, String title, String mode, String updatedAt) {}

    record Conv(String id, String title, String mode, String updatedAt, List<Map<String, Object>> messages) {}

    List<Summary> list(String clientId);

    Optional<Conv> get(String clientId, String id);

    /** Creates or updates a conversation and returns its id. */
    String save(String clientId, String id, String title, String mode, List<Map<String, Object>> messages);

    void delete(String clientId, String id);

    String kind();
}
