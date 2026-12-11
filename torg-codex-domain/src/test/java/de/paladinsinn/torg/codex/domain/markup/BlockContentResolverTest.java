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

package de.paladinsinn.torg.codex.domain.markup;

import de.paladinsinn.torg.codex.domain.markup.BlockContentResolver.BlockContent;
import de.paladinsinn.torg.codex.domain.markup.BlockContentResolver.Field;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockContentResolverTest {

    @Test
    void canonicalConstructorNormalizesNullFieldsAndRequiredProductLabelsToEmptyLists() {
        BlockContent content = new BlockContent("Title", "/x/y", null, null, false, null);

        assertTrue(content.fields().isEmpty());
        assertTrue(content.requiredProductLabels().isEmpty());
    }

    @Test
    void lockedFactoryProducesALockedEmptyContent() {
        BlockContent content = BlockContent.locked("Secret", "/threats/secret", List.of("Sourcebook Aysle"));

        assertTrue(content.locked());
        assertTrue(content.fields().isEmpty());
        assertEquals(List.of("Sourcebook Aysle"), content.requiredProductLabels());
    }

    @Test
    void withFieldsFactoryProducesAnUnlockedFieldContent() {
        BlockContent content = BlockContent.withFields(
                "Ape", "/threats/ape", List.of(new Field("Toughness", "9", false)));

        assertEquals(1, content.fields().size());
        assertEquals("9", content.fields().getFirst().rawValue());
        assertTrue(content.requiredProductLabels().isEmpty());
    }

    @Test
    void withProseFactoryProducesAnUnlockedProseContent() {
        BlockContent content = BlockContent.withProse("Mask", "/items/mask", "A plain mask.");

        assertEquals("A plain mask.", content.proseRawMarkup());
        assertTrue(content.fields().isEmpty());
    }
}
