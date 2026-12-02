package de.paladinsinn.torg.codex.application.port.in;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Driving port of the editorial catalog shared by the admin browser and the admin API (ADR-025).
 *
 * <p>Every operation authorizes the stored record before it evaluates proposed changes; missing and
 * out-of-scope records are indistinguishable. Values are typed by the category's {@link Field} descriptors and
 * contain complete, uncensored source. Failures are reported as {@link EditorialCatalogException}.
 */
public interface EditorialCatalog {

    /** Maximum and default page sizes of editorial searches. */
    int MAX_PAGE_SIZE = 100;
    int DEFAULT_PAGE_SIZE = 25;

    /**
     * An authorized search hit without source.
     * @param area canonical catalog area path segment
     * @param id stable record identity
     * @param name display name
     */
    record Summary(String area, UUID id, String name) { }

    /**
     * @param items authorized summaries sorted by name and UUID
     * @param nextOffset offset of the next page, or {@code null} at the end
     */
    record Page(List<Summary> items, Integer nextOffset) {
        public Page {
            items = List.copyOf(items);
        }
    }

    /** Value kinds of field descriptors. */
    enum Kind { TEXT, MARKDOWN, INTEGER, DECIMAL, BOOLEAN, ENUM, RECORD, REFERENCE }

    /**
     * Describes one editable or informational field of a category.
     * @param key value key in {@link Record#values()} and {@link Change#values()}
     * @param label human-readable label
     * @param kind value kind
     * @param required whether a value is required
     * @param mutable whether the caller may submit a change
     * @param repeated whether the value is a list
     * @param choices allowed values of an enum field, otherwise empty
     * @param children nested fields of a record field, otherwise empty
     * @param targetArea area of referenced records, or {@code null}
     */
    record Field(String key, String label, Kind kind, boolean required, boolean mutable, boolean repeated,
                 List<String> choices, List<Field> children, String targetArea) {
        public Field {
            choices = List.copyOf(choices);
            children = List.copyOf(children);
        }
    }

    /**
     * An authorized record with complete source.
     * @param summary identity and name
     * @param revision opaque aggregate revision used for optimistic concurrency
     * @param values typed values keyed by field key
     */
    record Record(Summary summary, long revision, Map<String, Object> values) { }

    /**
     * Membership delta of a collection relationship.
     * @param add member identities to add
     * @param remove member identities to remove
     */
    record RelationDelta(Set<UUID> add, Set<UUID> remove) {
        public RelationDelta {
            add = add == null ? Set.of() : Set.copyOf(add);
            remove = remove == null ? Set.of() : Set.copyOf(remove);
        }
    }

    /**
     * A proposed change; omitted values stay unchanged.
     * @param values changed values keyed by field key; {@code null} values clear optional fields
     * @param relationships collection deltas keyed by field key
     */
    record Change(Map<String, Object> values, Map<String, RelationDelta> relationships) {
        public Change {
            values = values == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(values));
            relationships = relationships == null ? Map.of() : Map.copyOf(relationships);
        }
    }

    /**
     * A field diagnostic that never contains protected source.
     * @param field affected field key
     * @param code machine-readable reason
     * @param message safe human-readable explanation
     */
    record Issue(String field, String code, String message) { }

    Page search(String area, String query, int offset, int limit);

    /** Field descriptors for updating {@code record}, or for creation when {@code record} is {@code null}. */
    List<Field> fields(String area, UUID record);

    Record read(String area, UUID id);

    /** Saves the change if {@code expectedRevision} is still current; returns the committed record. */
    Record update(String area, UUID id, long expectedRevision, Change change);

    /** Validates a draft with the same scope and field rules as saving, without persisting or rendering it. */
    void validate(String area, UUID record, Change change);
}
