package de.paladinsinn.torg.codex.application.port.out;

import java.util.Optional;
import java.util.UUID;

/** Call only with issuer and subject from an already verified editorial credential. */
public interface EditorialIdentityPort {
    /**
     * Creates the local mapping when absent. A closed mapping stays empty until purged.
     *
     * <p>A new mapping gets a unique display name: the {@code preferred_username} when present, otherwise
     * {@code "<subject> (<issuer>)"}; a name already in use gets {@code " (<issuer>)"} appended. Existing
     * display names are never overwritten here, so later changes made in the admin interface persist.
     *
     * @param verifiedIssuer the verified token issuer
     * @param verifiedSubject the verified token subject
     * @param preferredUsername the verified {@code preferred_username} claim, or {@code null}
     * @return the local editor UUID, or empty for a closed account
     */
    Optional<UUID> resolveActive(String verifiedIssuer, String verifiedSubject, String preferredUsername);

    /**
     * Returns the display name of a local editor.
     *
     * @param editor the local editor UUID
     * @return the display name, or empty when the editor is unknown
     */
    Optional<String> displayName(UUID editor);
}
