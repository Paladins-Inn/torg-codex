package de.paladinsinn.torg.codex.application.service;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog;
import de.paladinsinn.torg.codex.application.port.in.EditorialPreview;
import de.paladinsinn.torg.codex.domain.access.CatalogAccessPolicy;
import de.paladinsinn.torg.codex.domain.access.OwnedProducts;
import de.paladinsinn.torg.codex.domain.markup.ConditionalBlockProcessor;
import de.paladinsinn.torg.codex.domain.markup.TorgMarkupService;
import de.paladinsinn.torg.codex.domain.model.Spell;
import lombok.RequiredArgsConstructor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Renders an authorized draft for a simulated reader with the same entry gating and the same sanitized markup
 * pipeline as the reader (ADR-010, ADR-026). In US1 the simulated reader owns only the free tier. The simulated
 * ownership is never an identity, never stored and never used to read further records.
 */
@RequiredArgsConstructor
public final class EditorialDraftPreview implements EditorialPreview {
    private final EditorialCatalogService catalog;
    private final TorgMarkupService markup;
    private final CatalogAccessPolicy policy = new CatalogAccessPolicy();
    private final ConditionalBlockProcessor conditions = new ConditionalBlockProcessor();

    @Override
    public Rendering preview(String area, UUID record, EditorialCatalog.Change change) {
        Spell draft = catalog.prepare(area, record, change).proposed();
        OwnedProducts simulated = OwnedProducts.anonymous();
        List<String> products = List.copyOf(simulated.codexIds());
        return switch (policy.decide(draft, simulated)) {
            case GRANTED -> new Rendering(Visibility.READABLE, products, sections(draft, simulated.codexIds()));
            case TEASER -> new Rendering(Visibility.TEASER, products, List.of());
            case UNASSIGNED -> new Rendering(Visibility.HIDDEN, products, List.of());
        };
    }

    private List<Section> sections(Spell draft, Set<String> owned) {
        List<Section> sections = new ArrayList<>();
        plain(sections, "Axiom", draft.axiom(), owned);
        if (draft.requiredSkills() != null && !draft.requiredSkills().isEmpty()) {
            plain(sections, "Required skills", new TreeMap<>(draft.requiredSkills()).entrySet().stream()
                    .map(skill -> skill.getKey() + " " + skill.getValue()).collect(Collectors.joining(", ")), owned);
        }
        plain(sections, "Casting time", draft.castingTime(), owned);
        if (draft.dn() != null) {
            plain(sections, "Difficulty", draft.dn().text() != null ? draft.dn().text() : draft.dn().level(), owned);
        }
        plain(sections, "Range", draft.range(), owned);
        plain(sections, "Duration", draft.duration(), owned);
        String html = markup.render(draft.text(), owned);
        if (!html.isBlank()) {
            sections.add(new Section("Text", html, null));
        }
        return sections;
    }

    private void plain(List<Section> sections, String label, String value, Set<String> owned) {
        String visible = value == null ? "" : conditions.process(value, owned).strip();
        if (!visible.isEmpty()) {
            sections.add(new Section(label, null, visible));
        }
    }
}
