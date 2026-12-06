/*
 * Copyright (c) 2026.  Roland T. Lichti <rlichti@kaiserpfalz-edv.de>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * ERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * You may contact me via email rlichti@kaiserpfalz-edv.de or via mail
 *
 * Kaiserpfalz EDV-Service
 * Roland T. Lichti
 * Darmstädter Str. 12
 * 64625 Bensheim
 * GERMANY
 */

package de.paladinsinn.torg.codex.domain.model;

import de.paladinsinn.torg.codex.domain.markup.EntityType;

import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Framework-independent domain model for a threat (NPC, creature, antagonist).
 *
 * <p>Collection/map ordering (notably {@code specialAbilities}) is preserved by
 * the mapping/persistence adapters.
 *
 * <p>{@code slugSeed} is the persisted base of the stable reader slug; {@code null} derives it from the name.
 */
public record Threat(
    @NotNull UUID id,
    @NotNull String name,
    ClearanceLevel clearanceLevel,
    Set<String> products,
    Set<String> cosms,
    boolean unique,
    String subName,
    String quote,
    String text,
    String charisma,
    String dexterity,
    String mind,
    String spirit,
    String strength,
    Map<String, String> skills,
    String moveWalk,
    String moveFly,
    String moveSwim,
    String tough,
    String shock,
    String wounds,
    List<String> equipment,
    List<String> perks,
    String possibilities,
    Map<String, String> specialAbilities,
    String slugSeed
) implements ProductBoundEntry {

    @Override
    public EntityType entityType() {
        return EntityType.THREAT;
    }

    @Override
    public Set<String> cosmSlugs() {
        return CatalogEntry.normalizeSlugs(cosms);
    }
}
