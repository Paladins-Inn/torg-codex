package de.paladinsinn.torg.codex.application.service;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog;
import de.paladinsinn.torg.codex.application.port.in.EditorialPreview;
import de.paladinsinn.torg.codex.domain.access.CatalogAccessPolicy;
import de.paladinsinn.torg.codex.domain.access.OwnedProducts;
import de.paladinsinn.torg.codex.domain.markup.ConditionalBlockProcessor;
import de.paladinsinn.torg.codex.domain.markup.TorgMarkupService;
import de.paladinsinn.torg.codex.domain.model.CatalogEntry;
import de.paladinsinn.torg.codex.domain.model.ProductBoundEntry;
import lombok.RequiredArgsConstructor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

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
        CatalogEntry draft = catalog.draft(area, record, change);
        OwnedProducts simulated = OwnedProducts.anonymous();
        List<String> products = List.copyOf(simulated.codexIds());
        if (!(draft instanceof ProductBoundEntry bound)) {
            return new Rendering(Visibility.READABLE, products, sections(draft, simulated.codexIds()));
        }
        return switch (policy.decide(bound, simulated)) {
            case GRANTED -> new Rendering(Visibility.READABLE, products, sections(draft, simulated.codexIds()));
            case TEASER -> new Rendering(Visibility.TEASER, products, List.of());
            case UNASSIGNED -> new Rendering(Visibility.HIDDEN, products, List.of());
        };
    }

    private List<Section> sections(CatalogEntry draft, Set<String> owned) {
        List<Section> sections = new ArrayList<>();
        for (var value : EditorialFields.previewValues(draft)) {
            if (value.getKey().kind() == EditorialCatalog.Kind.MARKDOWN) {
                String html = markup.render(value.getValue(), owned);
                if (!html.isBlank()) {
                    sections.add(new Section(value.getKey().label(), html, null));
                }
            } else {
                String visible = conditions.process(value.getValue(), owned).strip();
                if (!visible.isEmpty()) {
                    sections.add(new Section(value.getKey().label(), null, visible));
                }
            }
        }
        return sections;
    }
}
