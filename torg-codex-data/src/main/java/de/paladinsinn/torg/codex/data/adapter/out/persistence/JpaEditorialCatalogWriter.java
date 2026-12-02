package de.paladinsinn.torg.codex.data.adapter.out.persistence;

import de.paladinsinn.torg.codex.application.port.out.EditorialCatalogWritePort;
import de.paladinsinn.torg.codex.data.mapper.EditorialSpellMapper;
import de.paladinsinn.torg.codex.data.repository.SpellRepository;
import de.paladinsinn.torg.codex.domain.catalog.CatalogArea;
import de.paladinsinn.torg.codex.domain.model.CatalogEntry;
import de.paladinsinn.torg.codex.domain.model.Spell;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * Transactional editorial writer (T020). A save atomically compares and advances the record's editorial
 * revision, applies the proposed fields to the managed entity (keeping UUID and relations) and appends the
 * metadata-only audit entry. Any failure rolls back all three.
 */
@Repository
@RequiredArgsConstructor
public class JpaEditorialCatalogWriter implements EditorialCatalogWritePort {
    private static final String UPDATE_ACTION = "update";
    private static final Map<CatalogArea, String> ENTITIES = entities();
    private final EntityManager entities;
    private final SpellRepository spells;
    private final EditorialSpellMapper spellMapper;
    private final JpaEditorialAuditAdapter audit;

    private static Map<CatalogArea, String> entities() {
        Map<CatalogArea, String> names = new EnumMap<>(CatalogArea.class);
        names.put(CatalogArea.RACE, "Race");
        names.put(CatalogArea.PERK, "Perk");
        names.put(CatalogArea.PERK_GROUP, "PerkGroup");
        names.put(CatalogArea.SPELL, "Spell");
        names.put(CatalogArea.SPELL_LIST, "SpellList");
        names.put(CatalogArea.MIRACLE, "Miracle");
        names.put(CatalogArea.MIRACLE_LIST, "MiracleList");
        names.put(CatalogArea.POWER, "Power");
        names.put(CatalogArea.POWER_LIST, "PowerList");
        names.put(CatalogArea.ITEM, "Item");
        names.put(CatalogArea.VEHICLE, "Vehicle");
        names.put(CatalogArea.COSM, "Cosm");
        names.put(CatalogArea.SHARD, "Shard");
        names.put(CatalogArea.THREAT, "Threat");
        names.put(CatalogArea.ARTICLE, "Article");
        names.put(CatalogArea.TAG, "Tag");
        return Map.copyOf(names);
    }

    @Override
    @Transactional(readOnly = true)
    public OptionalLong revision(CatalogArea area, UUID id) {
        var revisions = entities.createQuery("SELECT e.editorialRevision FROM " + entity(area) + " e WHERE e.id = :id",
                Long.class).setParameter("id", id).getResultList();
        return revisions.isEmpty() ? OptionalLong.empty() : OptionalLong.of(revisions.getFirst());
    }

    @Override
    @Transactional
    public long update(CatalogArea area, CatalogEntry proposed, long expectedRevision, UUID actor) {
        if (area != CatalogArea.SPELL || !(proposed instanceof Spell spell)) {
            throw new UnsupportedOperationException("Editorial writes are not available for " + area);
        }
        int advanced = entities.createQuery("UPDATE Spell e SET e.editorialRevision = e.editorialRevision + 1 "
                        + "WHERE e.id = :id AND e.editorialRevision = :expected")
                .setParameter("id", spell.id()).setParameter("expected", expectedRevision).executeUpdate();
        if (advanced != 1) {
            throw revision(area, spell.id()).isPresent() ? new StaleRevisionException() : new MissingRecordException();
        }
        var entity = spells.findById(spell.id()).orElseThrow(MissingRecordException::new);
        spellMapper.update(spell, entity);
        long revision = expectedRevision + 1;
        try {
            entities.flush();
            audit.append(actor, area.singularTag(), spell.id(), UPDATE_ACTION, revision);
            entities.flush();
        } catch (PersistenceException rejected) {
            throw new RejectedWriteException();
        }
        return revision;
    }

    private static String entity(CatalogArea area) {
        String name = ENTITIES.get(area);
        if (name == null) {
            throw new UnsupportedOperationException("No editorial revision for " + area);
        }
        return name;
    }
}
