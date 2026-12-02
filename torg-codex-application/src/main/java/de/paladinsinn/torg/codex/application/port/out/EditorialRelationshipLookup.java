package de.paladinsinn.torg.codex.application.port.out;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Driven port reading the stored state of collection relationships for editorial validation (US3). It returns
 * identities only, never record content, and includes records outside the caller's scope: callers authorize every
 * record through the editorial sources before disclosing or changing it.
 */
public interface EditorialRelationshipLookup {

    /** UUIDs of all perks whose stored group normalizes to {@code groupSlug}. */
    Set<UUID> groupMembers(String groupSlug);

    /** UUIDs of the perk groups whose slug base equals the normalized stored group value of a perk. */
    Set<UUID> groups(String groupValue);

    /** Stored group values of the given perks, keyed by perk UUID; perks without a group are absent. */
    Map<UUID, String> perkGroups(Set<UUID> perks);

    /** Perks referenced by stored unlocking-perk values (canonical reader slugs), keyed by value. */
    Map<String, UUID> unlockingPerks(Set<String> values);
}
