package de.paladinsinn.torg.codex.data.adapter.out.persistence;

import de.paladinsinn.torg.codex.application.port.out.EditorialReferenceLookup;
import de.paladinsinn.torg.codex.domain.catalog.CatalogArea;
import de.paladinsinn.torg.codex.domain.catalog.CatalogSlugs;
import de.paladinsinn.torg.codex.domain.markup.EntityType;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Resolves the targets of newly authored Codex markup with the reader's canonical slug rules, reading only
 * identities and names.
 */
@Repository
@RequiredArgsConstructor
public class JpaEditorialReferenceAdapter implements EditorialReferenceLookup {
    private final EntityManager entities;

    @Override
    @Transactional(readOnly = true)
    public Set<String> knownPublications(Set<String> codexIds) {
        if (codexIds.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(entities.createQuery("SELECT p.codexId FROM Publication p WHERE p.codexId IN :ids", String.class)
                .setParameter("ids", codexIds).getResultList());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> resolvableReferences(EntityType type, Set<String> identifiers) {
        if (identifiers.isEmpty()) {
            return Set.of();
        }
        String entity = switch (CatalogArea.fromEntityType(type)) {
            case PERK_GROUP -> "PerkGroup";
            case SPELL_LIST -> "SpellList";
            case MIRACLE_LIST -> "MiracleList";
            case POWER_LIST -> "PowerList";
            default -> type.name().charAt(0) + type.name().substring(1).toLowerCase(java.util.Locale.ROOT);
        };
        String base = type == EntityType.COSM ? "e.slug" : "e.name";
        List<Object[]> rows = entities.createQuery("SELECT e.id, " + base + " FROM " + entity + " e", Object[].class)
                .getResultList();
        Set<String> known = new HashSet<>(CatalogSlugs.resolveCanonicalSlugs(rows, row -> (UUID) row[0],
                row -> (String) row[1]).values());
        rows.forEach(row -> known.add(row[0].toString()));
        return identifiers.stream().filter(known::contains).collect(Collectors.toUnmodifiableSet());
    }
}
