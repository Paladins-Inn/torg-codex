package de.paladinsinn.torg.codex.application.service;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog;
import de.paladinsinn.torg.codex.application.port.in.EditorialCatalogException;
import de.paladinsinn.torg.codex.application.port.in.RestrictedCatalogQuery;
import de.paladinsinn.torg.codex.application.port.out.EditorialActorPort;
import de.paladinsinn.torg.codex.application.port.out.EditorialCatalogWritePort;
import de.paladinsinn.torg.codex.application.port.out.EditorialPermissionsPort;
import de.paladinsinn.torg.codex.domain.catalog.CatalogArea;
import de.paladinsinn.torg.codex.domain.model.Spell;
import lombok.RequiredArgsConstructor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Framework-independent editorial use cases shared by the admin browser and API (ADR-025).
 *
 * <p>Source is read only through the restricted query's editorial capability, so the stored record is authorized
 * before any proposed change is evaluated. Updates and drafts then require write grants for both the stored and
 * the proposed state, after the field and markup rules accepted the draft. Saves go through the transactional
 * {@link EditorialCatalogWritePort}; a stale revision never overwrites a newer one.
 */
@RequiredArgsConstructor
public final class EditorialCatalogService implements EditorialCatalog {
    private static final CatalogArea SPELLS = CatalogArea.SPELL;
    private final RestrictedCatalogQuery<Spell> spells;
    private final EditorialPermissionsPort permissions;
    private final EditorialActorPort actors;
    private final EditorialCatalogWritePort writer;
    private final EditorialMarkupValidator markup;

    /**
     * An authorized and validated draft.
     * @param saved the stored record
     * @param proposed the proposed record
     */
    record Draft(Spell saved, Spell proposed) {
    }

    @Override
    public Page search(String area, String query, int offset, int limit) {
        supported(area);
        if (offset < 0 || limit < 1 || limit > MAX_PAGE_SIZE) {
            throw EditorialCatalogException.invalid(List.of(new Issue(offset < 0 ? "offset" : "limit", "range",
                    "The page is outside the allowed range.")));
        }
        var page = spells.editorialSearch(query, offset, limit);
        return new Page(page.items().stream().map(hit -> new Summary(SPELLS.slug(), hit.id(), hit.name())).toList(),
                page.nextOffset());
    }

    @Override
    public List<Field> fields(String area, UUID record) {
        supported(area);
        if (record != null) {
            source(record);
        }
        return EditorialFields.spell();
    }

    @Override
    public Record read(String area, UUID id) {
        supported(area);
        // Read the revision first: a concurrent save then yields a newer source with an older revision, which
        // makes a later update fail as stale instead of silently overwriting.
        long revision = writer.revision(SPELLS, id).orElseThrow(EditorialCatalogException::notFound);
        return record(source(id), revision);
    }

    @Override
    public Record update(String area, UUID id, long expectedRevision, Change change) {
        Draft draft = prepare(area, id, change);
        UUID actor = actors.currentEditor()
                .orElseThrow(() -> EditorialCatalogException.denied("No active editorial identity."));
        try {
            return record(draft.proposed(), writer.update(SPELLS, draft.proposed(), expectedRevision, actor));
        } catch (EditorialCatalogWritePort.StaleRevisionException stale) {
            throw EditorialCatalogException.stale();
        } catch (EditorialCatalogWritePort.MissingRecordException missing) {
            throw EditorialCatalogException.notFound();
        } catch (EditorialCatalogWritePort.RejectedWriteException rejected) {
            throw new EditorialCatalogException(EditorialCatalogException.Reason.INVALID,
                    "The catalog store rejected a value; check the length and format of the changed fields.", List.of());
        }
    }

    @Override
    public void validate(String area, UUID record, Change change) {
        supported(area);
        if (record == null) {
            throw EditorialCatalogException.invalid(List.of(new Issue("record", "unsupported",
                    "Creating records is not available for this category yet.")));
        }
        prepare(area, record, change);
    }

    /** Authorizes the stored record, merges and validates the change and authorizes the proposed state. */
    Draft prepare(String area, UUID id, Change change) {
        supported(area);
        Spell saved = source(id);
        List<Issue> issues = new ArrayList<>();
        Spell proposed = EditorialFields.merge(saved, change, issues);
        if (!issues.isEmpty()) {
            throw EditorialCatalogException.invalid(issues);
        }
        var grants = permissions.current(EditorialPermissionsPort.Operation.WRITE);
        if (!grants.allows(saved)) {
            throw EditorialCatalogException.notFound();
        }
        issues.addAll(markup.validate(EditorialFields.texts(saved), EditorialFields.texts(proposed)));
        if (!issues.isEmpty()) {
            throw EditorialCatalogException.invalid(issues);
        }
        if (!grants.allows(proposed)) {
            throw EditorialCatalogException.denied("The change refers to publications outside your editorial scope.");
        }
        return new Draft(saved, proposed);
    }

    private Spell source(UUID id) {
        return spells.editorialDetail(id).orElseThrow(EditorialCatalogException::notFound).source();
    }

    private static Record record(Spell spell, long revision) {
        return new Record(new Summary(SPELLS.slug(), spell.id(), spell.name()), revision, EditorialFields.values(spell));
    }

    private static void supported(String area) {
        if (!SPELLS.slug().equals(area)) {
            throw EditorialCatalogException.notFound();
        }
    }
}
