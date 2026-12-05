package com.technova;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Document(collection = "conversations")
public class ConversationDoc {
    @Id public String id;
    @Indexed public String clientId;
    public String title;
    public String mode;
    public Instant updatedAt;
    public List<Map<String, Object>> messages;
}
