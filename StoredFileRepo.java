package com.technova;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;

public interface StoredFileRepo extends JpaRepository<StoredFile, String> {
    /** Id and size only, so ownership checks never load file bytes. */
    interface IdSize {
        String getId();

        long getSizeBytes();
    }

    @Query("select f.id as id, f.sizeBytes as sizeBytes from StoredFile f where f.clientId = :client and f.id in :ids")
    List<IdSize> sizesOf(@Param("client") String client, @Param("ids") Collection<String> ids);

    long countByClientId(String clientId);

    @Transactional
    long deleteByIdAndClientId(String id, String clientId);
}
