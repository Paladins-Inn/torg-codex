package de.paladinsinn.torg.codex.application.service;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog;
import de.paladinsinn.torg.codex.application.port.in.EditorialCatalogException;
import de.paladinsinn.torg.codex.application.port.out.EditorialActorPort;
import de.paladinsinn.torg.codex.application.port.out.EditorialCatalogWritePort;
import de.paladinsinn.torg.codex.application.port.out.EditorialPermissionsPort;
import de.paladinsinn.torg.codex.application.port.out.EditorialPublicationRegistry;
import de.paladinsinn.torg.codex.application.port.out.EditorialReferenceLookup;
import de.paladinsinn.torg.codex.domain.access.EditorialScope;
import de.paladinsinn.torg.codex.domain.catalog.CatalogArea;
import de.paladinsinn.torg.codex.domain.markup.EntityType;
import de.paladinsinn.torg.codex.domain.model.CatalogEntry;
import de.paladinsinn.torg.codex.domain.model.Cosm;
import de.paladinsinn.torg.codex.domain.model.Publication;
import lombok.RequiredArgsConstructor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Framework-independent editorial use cases of all 17 categories, shared by the admin browser and API (ADR-025).
 *
 * <p>Source is read only through {@link EditorialSources}, so the stored record is authorized before any proposed
 * change is evaluated. Creations and updates require write grants for both the stored and the proposed state,
 * after the field, reference and markup rules accepted the draft. Only editors-in-chief create publications,
 * articles and tags or change storefront identifiers; publication Codex IDs are immutable. Saves go through the
 * transactional {@link EditorialCatalogWritePort}; committed publications are then registered as protected
 * resources, which grants nobody access by itself. Collection memberships change through UUID deltas, on the
 * collection or on the member (FR-019), that {@link EditorialRelationships} validates for the edited record and
 * every affected record; they are saved in the same transaction as the edited record.
 */
@RequiredArgsConstructor
public final class EditorialCatalogService implements EditorialCatalog {
    private static final Set<CatalogArea> CHIEF_ONLY = EnumSet.of(CatalogArea.PUBLICATION, CatalogArea.ARTICLE,
            CatalogArea.TAG);
    private static final Set<CatalogArea> BY_ID = EnumSet.of(CatalogArea.ITEM, CatalogArea.TAG);
    private final EditorialSources sources;
    private final EditorialPermissionsPort permissions;
    private final EditorialActorPort actors;
    private final EditorialCatalogWritePort writer;
    private final EditorialReferenceLookup references;
    private final EditorialPublicationRegistry registry;
    private final EditorialRelationships relationships;

    /**
     * An authorized and validated draft.
     * @param area category
     * @param saved the stored record, or {@code null} for a creation
     * @param proposed the proposed record
     * @param relations the authorized relationship changes
     */
    record Draft(CatalogArea area, CatalogEntry saved, CatalogEntry proposed,
                 EditorialCatalogWritePort.Relations relations) {
    }

    @Override
    public Page search(String area, String query, int offset, int limit) {
        CatalogArea category = area(area);
        page(offset, limit);
        var page = source(category).search(query, offset, limit);
        return new Page(page.items().stream().map(hit -> new Summary(category.slug(), hit.id(), hit.name())).toList(),
                page.nextOffset());
    }

    @Override
    public List<Field> fields(String area, UUID record) {
        CatalogArea category = area(area);
        if (record != null) {
            source(category, record);
            return EditorialFields.fields(category, false, permissions.current(EditorialPermissionsPort.Operation.READ).chief());
        }
        var grants = permissions.current(EditorialPermissionsPort.Operation.WRITE);
        requireCreation(category, grants);
        return EditorialFields.fields(category, true, grants.chief());
    }

    @Override
    public Record read(String area, UUID id) {
        CatalogArea category = area(area);
        // Read the revision first: a concurrent save then yields a newer source with an older revision, which
        // makes a later update fail as stale instead of silently overwriting.
        long revision = writer.revision(category, id).orElseThrow(EditorialCatalogException::notFound);
        CatalogEntry entry = source(category, id);
        return record(entry, entry, revision);
    }

    @Override
    public Record create(String area, Change change) {
        Draft draft = prepare(area, null, change);
        UUID actor = actor();
        UUID id;
        try {
            id = writer.create(draft.area(), draft.proposed(), draft.relations(), actor);
        } catch (EditorialCatalogWritePort.ConflictException conflict) {
            throw EditorialCatalogException.conflict(List.of(new Issue(conflict.field(), "duplicate",
                    "This identifier is already used by another record.")));
        } catch (EditorialCatalogWritePort.RelatedConflictException related) {
            throw relatedConflict();
        } catch (EditorialCatalogWritePort.RejectedWriteException rejected) {
            throw rejected();
        }
        CatalogEntry created = EditorialFields.withId(draft.proposed(), id);
        register(created);
        return record(created, stored(draft.area(), created), 0L);
    }

    @Override
    public Record update(String area, UUID id, long expectedRevision, Change change) {
        Draft draft = prepare(area, id, change);
        UUID actor = actor();
        long revision;
        try {
            revision = writer.update(draft.area(), draft.proposed(), expectedRevision, draft.relations(), actor);
        } catch (EditorialCatalogWritePort.StaleRevisionException stale) {
            throw EditorialCatalogException.stale();
        } catch (EditorialCatalogWritePort.MissingRecordException missing) {
            throw EditorialCatalogException.notFound();
        } catch (EditorialCatalogWritePort.ConflictException conflict) {
            throw EditorialCatalogException.conflict(List.of(new Issue(conflict.field(), "duplicate",
                    "This identifier is already used by another record.")));
        } catch (EditorialCatalogWritePort.RelatedConflictException related) {
            throw relatedConflict();
        } catch (EditorialCatalogWritePort.RejectedWriteException rejected) {
            throw rejected();
        }
        register(draft.proposed());
        return record(draft.proposed(), stored(draft.area(), draft.proposed()), revision);
    }

    @Override
    public void validate(String area, UUID record, Change change) {
        prepare(area, record, change);
    }

    @Override
    public Page choices(String area, ChoiceQuery query) {
        CatalogArea category = area(area);
        page(query.offset(), query.limit());
        return switch (query.purpose()) {
            case ASSIGNMENT, DRM_MARKER -> {
                if (EditorialFields.reference(category, EditorialFields.PUBLICATIONS).isEmpty()) {
                    throw invalid("purpose", "unsupported", "This category has no publication assignments.");
                }
                yield publications(query);
            }
            case RELATIONSHIP -> relationship(category, query);
            case CODEX_LINK -> throw invalid("purpose", "unsupported", "Codex link choices are not available yet.");
        };
    }

    /** The authorized and validated proposed record of a draft, for the browser preview. */
    CatalogEntry draft(String area, UUID record, Change change) {
        return prepare(area, record, change).proposed();
    }

    /**
     * Authorizes the stored record (for updates), merges and validates the change and authorizes the proposed
     * state. Missing and out-of-scope records are indistinguishable.
     */
    Draft prepare(String area, UUID id, Change change) {
        CatalogArea category = area(area);
        CatalogEntry saved = id == null ? null : source(category, id);
        var grants = permissions.current(EditorialPermissionsPort.Operation.WRITE);
        if (saved == null) {
            requireCreation(category, grants);
        } else if (!grants.allows(saved)) {
            throw EditorialCatalogException.notFound();
        }
        List<Issue> issues = new ArrayList<>();
        var merge = EditorialFields.merge(category, saved, change, grants.chief(), issues);
        if (merge.denied()) {
            throw EditorialCatalogException.denied("Only editors-in-chief can change storefront identifiers.");
        }
        if (!issues.isEmpty()) {
            throw EditorialCatalogException.invalid(issues);
        }
        references(category, merge.added(), issues);
        issues.addAll(new EditorialMarkupValidator(references).validate(EditorialFields.texts(saved),
                EditorialFields.texts(merge.proposed())));
        var relations = relationships.prepare(category, saved, change.relationships(), grants, issues);
        if (!issues.isEmpty()) {
            throw EditorialCatalogException.invalid(issues);
        }
        if (!grants.allows(merge.proposed())) {
            throw EditorialCatalogException.denied("The change refers to publications outside your editorial scope.");
        }
        return new Draft(category, saved, merge.proposed(), relations);
    }

    private void requireCreation(CatalogArea area, EditorialScope.Grants grants) {
        if (CHIEF_ONLY.contains(area) && !grants.chief()) {
            throw EditorialCatalogException.denied("Only editors-in-chief can create records in this category.");
        }
        if (!grants.chief() && grants.publicationIds().isEmpty()) {
            throw EditorialCatalogException.denied("You have no editorial publication scope.");
        }
    }

    private void references(CatalogArea area, Map<String, Set<Object>> added, List<Issue> issues) {
        for (var entry : added.entrySet()) {
            if (entry.getValue().isEmpty()) {
                continue;
            }
            CatalogArea target = area(EditorialFields.reference(area, entry.getKey()).orElseThrow().targetArea());
            Set<String> keys = new HashSet<>();
            Set<UUID> ids = new HashSet<>();
            entry.getValue().forEach(value -> {
                if (value instanceof UUID uuid) {
                    ids.add(uuid);
                } else {
                    keys.add(String.valueOf(value));
                }
            });
            boolean known = switch (target) {
                case PUBLICATION -> references.knownPublications(keys).containsAll(keys);
                case COSM -> references.resolvableReferences(EntityType.COSM, keys).containsAll(keys);
                default -> references.existing(target, ids).containsAll(ids);
            };
            if (!known) {
                issues.add(new Issue(entry.getKey(), "unknown-reference", "A selected record does not exist."));
            }
        }
    }

    private Page publications(ChoiceQuery query) {
        var grants = permissions.current(EditorialPermissionsPort.Operation.WRITE);
        String filter = query.query() == null ? "" : query.query().strip().toLowerCase(Locale.ROOT);
        List<Publication> allowed = sources.publications().stream()
                .filter(publication -> grants.chief() || grants.publicationIds().contains(publication.codexId()))
                .filter(publication -> publication.name().toLowerCase(Locale.ROOT).contains(filter)
                        || publication.codexId().contains(filter))
                .sorted(Comparator.comparing(Publication::name).thenComparing(Publication::id)).toList();
        return slice(allowed, query, publication -> new Summary(CatalogArea.PUBLICATION.slug(), publication.id(),
                publication.name(), publication.codexId()));
    }

    private Page relationship(CatalogArea area, ChoiceQuery query) {
        var prop = query.field() == null ? java.util.Optional.<EditorialFields.Prop>empty()
                : EditorialFields.reference(area, query.field());
        if (prop.isEmpty()) {
            throw invalid("field", "unknown-field", "Choose a reference field of the category.");
        }
        if (EditorialFields.relationship(area, query.field()).isPresent()) {
            CatalogEntry saved = query.record() == null ? null : source(area, query.record());
            return relationships.choices(prop.get(), saved, query,
                    permissions.current(EditorialPermissionsPort.Operation.WRITE),
                    permissions.current(EditorialPermissionsPort.Operation.READ));
        }
        CatalogArea target = area(prop.get().targetArea());
        if (target == CatalogArea.PUBLICATION) {
            return publications(query);
        }
        var page = source(target).search(query.query(), query.offset(), query.limit());
        List<Summary> items = new ArrayList<>();
        for (var hit : page.items()) {
            String key = BY_ID.contains(target) ? hit.id().toString()
                    : source(target).detail(hit.id()).map(entry -> entry instanceof Cosm cosm ? cosm.slug() : entry.slug())
                    .orElse(null);
            if (key != null) {
                items.add(new Summary(target.slug(), hit.id(), hit.name(), key));
            }
        }
        return new Page(items, page.nextOffset());
    }

    private static <T> Page slice(List<T> sorted, ChoiceQuery query, Function<T, Summary> summary) {
        List<Summary> items = sorted.stream().skip(query.offset()).limit(query.limit()).map(summary).toList();
        Integer next = sorted.size() > query.offset() + query.limit() ? query.offset() + query.limit() : null;
        return new Page(items, next);
    }

    private void register(CatalogEntry entry) {
        if (entry instanceof Publication publication) {
            registry.register(publication.id(), publication.codexId());
        }
    }

    private UUID actor() {
        return actors.currentEditor().orElseThrow(() -> EditorialCatalogException.denied("No active editorial identity."));
    }

    private EditorialSources.Source source(CatalogArea area) {
        return sources.source(area).orElseThrow(EditorialCatalogException::notFound);
    }

    private CatalogEntry source(CatalogArea area, UUID id) {
        return source(area).detail(id).orElseThrow(EditorialCatalogException::notFound);
    }

    /**
     * The record's values, with the relationship values of {@code members}, typically the stored state; related
     * records are marked editable according to the caller's write grants.
     */
    private Record record(CatalogEntry entry, CatalogEntry members, long revision) {
        Map<String, Object> values = new java.util.LinkedHashMap<>(EditorialFields.values(entry));
        if (!EditorialFields.relationships(entry.catalogArea()).isEmpty()) {
            values.putAll(relationships.values(members, permissions.current(EditorialPermissionsPort.Operation.WRITE)));
        }
        return new Record(new Summary(entry.catalogArea().slug(), entry.id(), entry.name()), revision, values);
    }

    /** The committed record as the caller may read it now, falling back to the saved draft. */
    private CatalogEntry stored(CatalogArea area, CatalogEntry saved) {
        return source(area).detail(saved.id()).orElse(saved);
    }

    private static EditorialCatalogException relatedConflict() {
        return EditorialCatalogException.conflict(List.of(new Issue("relationships", "related-changed",
                "A related record was changed since the record was opened. Reload it and reconcile your changes.")));
    }

    private static EditorialCatalogException rejected() {
        return new EditorialCatalogException(EditorialCatalogException.Reason.INVALID,
                "The catalog store rejected a value; check the length and format of the changed fields.", List.of());
    }

    private static EditorialCatalogException invalid(String field, String code, String message) {
        return EditorialCatalogException.invalid(List.of(new Issue(field, code, message)));
    }

    private static void page(int offset, int limit) {
        if (offset < 0 || limit < 1 || limit > MAX_PAGE_SIZE) {
            throw invalid(offset < 0 ? "offset" : "limit", "range", "The page is outside the allowed range.");
        }
    }

    private static CatalogArea area(String area) {
        return Arrays.stream(CatalogArea.values()).filter(candidate -> candidate.slug().equals(area))
                .filter(EditorialFields::supported).findFirst().orElseThrow(EditorialCatalogException::notFound);
    }
}
