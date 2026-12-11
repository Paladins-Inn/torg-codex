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

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TorgMarkupServiceTest {

    private final ConditionalBlockProcessor conditionalProcessor = new ConditionalBlockProcessor();
    private final EntityReferenceProcessor entityProcessor = new EntityReferenceProcessor();
    private final RawHtmlProcessor rawHtmlProcessor = new RawHtmlProcessor();
    private final GameTokenProcessor gameTokenProcessor = new GameTokenProcessor();
    private final MarkdownProcessor markdownProcessor = new MarkdownProcessor();

    private final de.paladinsinn.torg.codex.domain.markup.TorgMarkupService
        service = new de.paladinsinn.torg.codex.domain.markup.TorgMarkupService(
            conditionalProcessor,
            entityProcessor,
            rawHtmlProcessor,
            new EntityBlockProcessor(
                    (area, slug) -> "threat".equals(area) && "ape".equals(slug)
                            ? java.util.Optional.of(BlockContentResolver.BlockContent.withFields(
                                    "Ape", "/threats/ape",
                                    java.util.List.of(new BlockContentResolver.Field("Toughness", "9", false))))
                            : java.util.Optional.empty(),
                    conditionalProcessor,
                    entityProcessor,
                    rawHtmlProcessor,
                    gameTokenProcessor,
                    markdownProcessor),
            gameTokenProcessor,
            markdownProcessor
);

    @Test
    void fullPipeline_withEntityBlockCard() {
        String result = service.render("See its stats: [BLOCK:threat:ape]", Set.of());
        assertTrue(result.contains("entity-block entity-block-threat"));
        assertTrue(result.contains("<a href=\"/threats/ape\">Ape</a>"));
        assertTrue(result.contains("Toughness"));
        assertTrue(result.contains("9"));
    }

    @Test
    void fullPipeline_unresolvedEntityBlockIsVisiblyMarkedUnknown() {
        String result = service.render("[BLOCK:threat:nonexistent]", Set.of());
        assertTrue(result.contains("entity-block-unknown"));
        assertTrue(result.contains("nonexistent"));
    }

    @Test
    void fullPipeline_withConditionalAndTokens() {
        String input = """
                <IF:sourcebook-aysle>**Aysle** content with [shock] damage</IF>\
                <IF:!sourcebook-aysle>Basic content</IF>""";

        String result = service.render(input, Set.of("sourcebook-aysle"));
        assertTrue(result.contains("<strong>Aysle</strong>"));
        assertTrue(result.contains("game-token-shock"));
        assertFalse(result.contains("Basic content"));
        String basic = service.render(input, Set.of());
        assertTrue(basic.contains("Basic content"));
        assertFalse(basic.contains("Aysle"));
        assertFalse(basic.contains("game-token-shock"));
    }

    @Test
    void fullPipeline_withEntityRefAndHtml() {
        String input = "Uses the <perk:negation> Perk. [HTML:<br>]See also [possibilities].";
        String result = service.render(input, Set.of());
        assertTrue(result.contains("<a href=\"/perks/negation\""));
        assertTrue(result.matches("(?s).*<br\\s*/?>.*"));
        assertTrue(result.contains("game-token-possibilities"));
    }

    @Test
    void fullPipeline_realWorldExcerpt() {
        String input = """
                <IF:sourcebook-tharkold>**Tharkold:** You may spend a Tharkold Possibility to re-roll [BD] of damage.</IF>""";
        String result = service.render(input, Set.of("sourcebook-tharkold"));
        assertTrue(result.contains("<strong>Tharkold:</strong>"));
        assertTrue(result.contains("game-token-bd"));
    }

    @Test
    void nullInput_returnsEmpty() {
        assertEquals("", service.render(null, Set.of()));
    }

    @Test
    void blankInput_returnsEmpty() {
        assertEquals("", service.render("   ", Set.of()));
    }

    @Test
    void plainMarkdown_noCustomMarkup() {
        String result = service.render("## Title\n\n**Bold** text", Set.of());
        assertTrue(result.contains("<h2>Title</h2>"));
        assertTrue(result.contains("<strong>Bold</strong>"));
    }

    @Test
    void preservesListsAndSafeLinksButDropsUntrustedElementsAndAttributes() {
        String result = service.render("""
                ## Heading

                • [Guide](https://example.org/guide)
                • <perk:negation> [shock]

                [HTML:<em onclick="ignored">Allowed</em>]

                <script>discardThisText</script>
                """, Set.of());
        assertAll(
                () -> assertTrue(result.contains("<h2>Heading</h2>")),
                () -> assertTrue(result.contains("<ul>") && result.contains("<li>")),
                () -> assertTrue(result.contains("href=\"https://example.org/guide\"")),
                () -> assertTrue(result.contains("entity-ref-perk")),
                () -> assertTrue(result.contains("game-token-shock")),
                () -> assertTrue(result.contains("<em>Allowed</em>")),
                () -> assertFalse(result.contains("onclick") || result.contains("<script")
                        || result.contains("discardThisText")));
    }

    @Test
    void keepsLocalCatalogImagesButDropsExternalOnes() {
        String result = service.render("""
                [HTML:<img class="inline-image-small" src="/static/icons/tokens/aysle.webp">]
                [HTML:<img class="icon" src="/static/icons/move_fly.svg">]
                [HTML:<img class="icon" src="https://tracker.example/pixel.png">]
                """, Set.of());
        assertAll(
                () -> assertTrue(result.contains("<img class=\"inline-image-small\" src=\"/static/icons/tokens/aysle.webp\"")),
                () -> assertTrue(result.contains("<img class=\"icon\" src=\"/static/icons/move_fly.svg\"")),
                () -> assertFalse(result.contains("tracker.example")));
    }
}
