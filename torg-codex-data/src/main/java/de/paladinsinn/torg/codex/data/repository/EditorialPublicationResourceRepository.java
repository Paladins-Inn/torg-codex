package de.paladinsinn.torg.codex.data.repository;

import de.paladinsinn.torg.codex.data.model.EditorialPublicationResource;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface EditorialPublicationResourceRepository extends JpaRepository<EditorialPublicationResource, UUID> {
    interface Mapping {
        String getCodexId();
        String getResourceId();
    }

    @Query("""
            select r.publication.codexId as codexId, r.resourceId as resourceId
            from EditorialPublicationResource r where r.publication.codexId in :ids
            """)
    List<Mapping> registered(Set<String> ids);
}
