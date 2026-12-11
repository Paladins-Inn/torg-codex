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

package de.paladinsinn.torg.codex.domain.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PriceFormatTest {

    @ParameterizedTest
    @MethodSource("cases")
    void formatsMoneyAndInfluence(Long money, Integer influence, String expected) {
        assertThat(PriceFormat.format(money, influence)).isEqualTo(expected);
    }

    static Stream<Arguments> cases() {
        return Stream.of(
                Arguments.of(300L, 12, "300 (12)"),
                Arguments.of(300L, null, "300"),
                Arguments.of(null, 12, "(12)"),
                Arguments.of(null, null, null),
                Arguments.of(2_000_000_000L, 46, "2000000000 (46)"),
                Arguments.of(0L, -2, "0 (-2)"));
    }

    @Test
    void bothAbsentIsNull() {
        assertThat(PriceFormat.format(null, null)).isNull();
    }
}
