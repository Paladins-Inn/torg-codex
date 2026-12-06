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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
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

package de.paladinsinn.torg.codex.web.codex;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.AFTER_TEST_CLASS;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.BEFORE_TEST_CLASS;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies publication detail thumbnail markup, fallback attributes, decorative alt text,
 * independence from sign-in/tiles, and exclusion from non-publication detail pages (T024, US3).
 */
@Import(de.paladinsinn.torg.codex.TestcontainersConfiguration.class)
@SpringBootTest
@Sql(scripts = "/sql/publication-content-tiles-seed.sql", executionPhase = BEFORE_TEST_CLASS)
@Sql(scripts = "/sql/publication-content-tiles-cleanup.sql", executionPhase = AFTER_TEST_CLASS)
class PublicationDetailThumbnailTest {

    private static final String PAID_A_PATH = "/publications/pct-paid-a";
    private static final String PAID_B_PATH = "/publications/pct-paid-b";
    private static final String SPELL_PATH = "/spells/pct-free-core-spell";

    private static final RequestPostProcessor PAID_A_OWNER = user("thumb-detail-owner")
            .authorities(List.of(new SimpleGrantedAuthority("ROLE_pct-paid-a")));

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void publicationWithProductIdShowsDecorativeThumbnailAndScriptWhileSignedInAndOut() throws Exception {
        String expectedJpg = "https://www.drivethrurpg.com/images/3444/287803-thumb140.jpg";
        String expectedPng = "https://www.drivethrurpg.com/images/3444/287803-thumb140.png";

        for (RequestPostProcessor auth : new RequestPostProcessor[] {null, PAID_A_OWNER}) {
            var req = auth == null ? get(PAID_A_PATH) : get(PAID_A_PATH).with(auth);
            String html = mockMvc.perform(req)
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            assertThat(html)
                    .contains("<div class=\"publication-thumbnail")
                    .contains("src=\"" + expectedJpg + "\"")
                    .contains("data-fallback-src=\"" + expectedPng + "\"")
                    .contains("alt=\"\"")
                    .contains("<script src=\"/js/publication-thumbnails.js\" defer></script>");

            int thumbIdx = html.indexOf("class=\"publication-thumbnail");
            int headerEnd = html.indexOf("</header>");
            assertThat(thumbIdx).isGreaterThan(0).isLessThan(headerEnd);
            String headerHtml = html.substring(html.indexOf("<header"), headerEnd);
            assertThat(headerHtml).doesNotContain("<a ");
        }
    }

    @Test
    void publicationWithoutProductIdShowsPlaceholderAndNonPublicationDetailShowsNoThumbnail() throws Exception {
        String noImageHtml = mockMvc.perform(get(PAID_B_PATH))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(noImageHtml)
                .contains("<div class=\"publication-thumbnail")
                .doesNotContain("publication-thumbnail-img")
                .contains("<script src=\"/js/publication-thumbnails.js\" defer></script>");

        String spellHtml = mockMvc.perform(get(SPELL_PATH))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(spellHtml)
                .doesNotContain("publication-thumbnail")
                .doesNotContain("/js/publication-thumbnails.js");
    }
}
