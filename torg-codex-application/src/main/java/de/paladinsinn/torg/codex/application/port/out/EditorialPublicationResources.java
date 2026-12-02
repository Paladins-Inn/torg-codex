package de.paladinsinn.torg.codex.application.port.out;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Resolves exact stable publication identifiers to registered Keycloak resources. */
public interface EditorialPublicationResources {
    Map<String, String> registered(Set<String> codexIds);

    void register(UUID publicationId, String resourceId);
}
