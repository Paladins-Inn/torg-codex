package de.paladinsinn.torg.codex.application.port.in;

import java.util.List;
import java.util.UUID;

/**
 * Browser-only driving port rendering an already authorized draft for a simulated reader (ADR-026).
 * The admin API never uses it.
 */
public interface EditorialPreview {

    /** Visibility of the draft for the simulated reader. */
    enum Visibility {
        /** The simulated reader may open the entry; sections are rendered. */
        READABLE,
        /** The simulated reader would receive the purchase teaser. */
        TEASER,
        /** The entry has no publication assignment and is invisible to readers. */
        HIDDEN
    }

    /**
     * One rendered part of the preview.
     * @param label field label
     * @param html sanitized HTML for Markdown fields, or {@code null} for plain values
     * @param text plain value for non-Markdown fields, or {@code null}
     */
    record Section(String label, String html, String text) { }

    /**
     * @param visibility outcome of the reader access rules for the simulated ownership
     * @param simulatedProducts the simulated reader's products; only the free tier in US1
     * @param sections rendered fields when readable, otherwise empty
     */
    record Rendering(Visibility visibility, List<String> simulatedProducts, List<Section> sections) {
        public Rendering {
            simulatedProducts = List.copyOf(simulatedProducts);
            sections = List.copyOf(sections);
        }
    }

    /** Authorizes the stored record and the proposed draft, validates it, then renders it without saving. */
    Rendering preview(String area, UUID record, EditorialCatalog.Change change);
}
