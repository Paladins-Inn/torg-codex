package de.paladinsinn.torg.codex.application.port.out;

import de.paladinsinn.torg.codex.domain.markup.EntityType;

import java.util.Set;

/**
 * Driven port resolving the targets of newly authored Codex markup during editorial validation. It reveals no
 * record content, only which of the given identifiers exist.
 */
public interface EditorialReferenceLookup {

    /** Returns the given publication Codex IDs that belong to known publications. */
    Set<String> knownPublications(Set<String> codexIds);

    /** Returns the given canonical reader slugs or UUID strings that resolve to a record of {@code type}. */
    Set<String> resolvableReferences(EntityType type, Set<String> identifiers);
}
