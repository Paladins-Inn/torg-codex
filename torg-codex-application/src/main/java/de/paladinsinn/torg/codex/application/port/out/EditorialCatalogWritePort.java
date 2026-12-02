package de.paladinsinn.torg.codex.application.port.out;

import de.paladinsinn.torg.codex.domain.catalog.CatalogArea;
import de.paladinsinn.torg.codex.domain.model.CatalogEntry;

import java.util.OptionalLong;
import java.util.UUID;

/**
 * Driven port for explicit editorial saves. One call is one transaction: compare-and-advance of the record
 * revision (or the insert of a new record), the field changes, the stable slug seed and the metadata-only audit
 * entry commit together or not at all.
 */
public interface EditorialCatalogWritePort {

    /** The current revision, or empty when the record does not exist. Callers authorize before disclosing it. */
    OptionalLong revision(CatalogArea area, UUID id);

    /**
     * Replaces the editable state of an existing record, keeping its identity and relations.
     *
     * @param area the record's catalog area
     * @param proposed the complete, already authorized and validated proposed state
     * @param expectedRevision revision the change was based on
     * @param actor local editor UUID for the audit entry
     * @return the new revision
     * @throws StaleRevisionException when {@code expectedRevision} is no longer current
     * @throws MissingRecordException when the record no longer exists
     * @throws RejectedWriteException when the store rejects the values; nothing was written
     */
    long update(CatalogArea area, CatalogEntry proposed, long expectedRevision, UUID actor);

    /**
     * Inserts a new record with a generated UUID and revision {@code 0}, reserving a collision-free slug seed.
     * The identity of {@code proposed} is ignored.
     *
     * @param area the record's catalog area
     * @param proposed the complete, already authorized and validated new state
     * @param actor local editor UUID for the audit entry
     * @return the generated UUID
     * @throws ConflictException when a unique identifier is already taken
     * @throws RejectedWriteException when the store rejects the values; nothing was written
     */
    UUID create(CatalogArea area, CatalogEntry proposed, UUID actor);

    /** A unique identifier of the change is already used by another record; nothing was written. */
    final class ConflictException extends RuntimeException {
        private final String field;

        public ConflictException(String field) {
            super("Editorial uniqueness conflict", null, false, false);
            this.field = field;
        }

        public String field() {
            return field;
        }
    }

    /** The expected revision is no longer current. */
    final class StaleRevisionException extends RuntimeException {
        public StaleRevisionException() {
            super("Stale editorial revision", null, false, false);
        }
    }

    /** The record no longer exists. */
    final class MissingRecordException extends RuntimeException {
        public MissingRecordException() {
            super("Missing editorial record", null, false, false);
        }
    }

    /** The store rejected the values; the transaction was rolled back. */
    final class RejectedWriteException extends RuntimeException {
        public RejectedWriteException() {
            super("Rejected editorial write", null, false, false);
        }
    }
}
