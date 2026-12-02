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
import java.util.Set;
import java.util.UUID;

/**
 * Framework-independent domain model for a named collection of miracles.
 *
 * <p>{@code slugSeed} is the persisted base of the stable reader slug; {@code null} derives it from the name.
 */
public record MiracleList(
    @NotNull UUID id,
    @NotNull String name,
    ClearanceLevel clearanceLevel,
    Set<String> products,
    Set<String> cosms,
    Set<String> unlockingPerks,
    List<UUID> miracles,
    String text,
    String notes,
    String disableIf,
    String slugSeed
) implements ProductBoundEntry, ReferencesEntries<MiracleList> {

    @Override
    public EntityType entityType() {
        return EntityType.MIRACLE_LIST;
    }

    @Override
    public EntityType referencedType() {
        return EntityType.MIRACLE;
    }

    @Override
    public List<UUID> referencedEntries() {
        return miracles == null ? List.of() : miracles;
    }

    @Override
    public MiracleList withReferencedEntries(List<UUID> referencedEntries) {
        return new MiracleList(id, name, clearanceLevel, products, cosms, unlockingPerks, referencedEntries, text, notes, disableIf, slugSeed);
    }

    @Override
    public Set<String> cosmSlugs() {
        return CatalogEntry.normalizeSlugs(cosms);
    }
}
