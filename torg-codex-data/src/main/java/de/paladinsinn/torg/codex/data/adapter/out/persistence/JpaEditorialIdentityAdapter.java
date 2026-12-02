package de.paladinsinn.torg.codex.data.adapter.out.persistence;

import de.paladinsinn.torg.codex.application.port.out.EditorialIdentityPort;
import de.paladinsinn.torg.codex.data.model.EditorialIdentity;
import de.paladinsinn.torg.codex.data.repository.editorial.EditorialIdentityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@RequiredArgsConstructor
public class JpaEditorialIdentityAdapter implements EditorialIdentityPort {
    private final EditorialIdentityRepository identities;

    private static final int MAX_ATTEMPTS = 3;

    @Override
    public Optional<UUID> resolveActive(String verifiedIssuer, String verifiedSubject, String preferredUsername) {
        if (verifiedIssuer == null || verifiedIssuer.isBlank() || verifiedSubject == null || verifiedSubject.isBlank()) {
            throw new IllegalArgumentException("Verified editorial identity required");
        }
        var identity = identities.findByIssuerAndSubject(verifiedIssuer, verifiedSubject)
                .orElseGet(() -> create(verifiedIssuer, verifiedSubject, preferredUsername));
        return identity.getClosedAt() == null ? Optional.of(identity.getId()) : Optional.empty();
    }

    @Override
    public Optional<String> displayName(UUID editor) {
        return identities.findById(editor).map(EditorialIdentity::getDisplayName);
    }

    private EditorialIdentity create(String issuer, String subject, String preferredUsername) {
        DataIntegrityViolationException conflict = null;
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                return identities.saveAndFlush(new EditorialIdentity(issuer, subject,
                        initialDisplayName(issuer, subject, preferredUsername)));
            } catch (DataIntegrityViolationException ex) {
                // A simultaneous first login may have committed the identity or the same display name first.
                // saveAndFlush's repository transaction has already rolled back.
                var existing = identities.findByIssuerAndSubject(issuer, subject);
                if (existing.isPresent()) {
                    return existing.get();
                }
                conflict = ex;
            }
        }
        throw conflict;
    }

    private String initialDisplayName(String issuer, String subject, String preferredUsername) {
        String qualifier = " (" + issuer + ")";
        if (preferredUsername != null && !preferredUsername.isBlank()) {
            String name = preferredUsername.strip();
            if (!identities.existsByDisplayName(name)) {
                return name;
            }
            if (!identities.existsByDisplayName(name + qualifier)) {
                return name + qualifier;
            }
        }
        String fallback = subject + qualifier;
        // Unique per (issuer, subject) unless an editor chose exactly this name; then number it.
        String candidate = fallback;
        for (int i = 2; identities.existsByDisplayName(candidate); i++) {
            candidate = fallback + " " + i;
        }
        return candidate;
    }
}
