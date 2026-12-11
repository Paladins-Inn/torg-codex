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

package de.paladinsinn.torg.codex.application.service;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog.Issue;
import de.paladinsinn.torg.codex.application.service.EditorialCodecs.Codec;
import de.paladinsinn.torg.codex.application.service.EditorialCodecs.PriceValue;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static de.paladinsinn.torg.codex.application.service.EditorialCodecs.INVALID;
import static org.assertj.core.api.Assertions.assertThat;

class EditorialCodecsTest {

    private final Codec codec = EditorialCodecs.price();

    @Test
    void rendersNullAsNull() {
        assertThat(codec.render(null)).isNull();
    }

    @Test
    void rendersBothPartsAsAMap() {
        assertThat(codec.render(new PriceValue(300L, 12))).isEqualTo(Map.of("money", 300L, "influence", 12));
    }

    @Test
    void parsesSubmittedStringsIntoAPriceValue() {
        List<Issue> issues = new ArrayList<>();
        Object parsed = codec.parse("price", Map.of("money", "300", "influence", "12"), issues);

        assertThat(issues).isEmpty();
        assertThat(parsed).isEqualTo(new PriceValue(300L, 12));
    }

    @Test
    void parsesNativeNumbersFromTheJsonApi() {
        List<Issue> issues = new ArrayList<>();
        Object parsed = codec.parse("price", Map.of("money", 300, "influence", 12), issues);

        assertThat(issues).isEmpty();
        assertThat(parsed).isEqualTo(new PriceValue(300L, 12));
    }

    @Test
    void bothPartsBlankParsesToNull() {
        List<Issue> issues = new ArrayList<>();
        Object parsed = codec.parse("price", Map.of("money", "", "influence", ""), issues);

        assertThat(issues).isEmpty();
        assertThat(parsed).isNull();
    }

    @Test
    void nonNumericMoneyIsInvalidAndReportsAnIssueKeyedToTheChild() {
        List<Issue> issues = new ArrayList<>();
        Object parsed = codec.parse("price", Map.of("money", "not-a-number", "influence", "12"), issues);

        assertThat(parsed).isSameAs(INVALID);
        assertThat(issues).extracting(Issue::field).containsExactly("price.money");
    }

    @Test
    void nonNumericInfluenceIsInvalidAndReportsAnIssueKeyedToTheChild() {
        List<Issue> issues = new ArrayList<>();
        Object parsed = codec.parse("price", Map.of("money", "300", "influence", "not-a-number"), issues);

        assertThat(parsed).isSameAs(INVALID);
        assertThat(issues).extracting(Issue::field).containsExactly("price.influence");
    }

    @Test
    void plainDelegatesToPriceFormat() {
        assertThat(codec.plain(new PriceValue(300L, 12))).isEqualTo("300 (12)");
        assertThat(codec.plain(null)).isEmpty();
    }
}
