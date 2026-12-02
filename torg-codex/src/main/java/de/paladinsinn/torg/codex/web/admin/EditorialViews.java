package de.paladinsinn.torg.codex.web.admin;

import de.paladinsinn.torg.codex.web.notification.CsrfViewModel;
import de.paladinsinn.torg.codex.web.notification.ToastRegionViewModel;

import java.util.List;
import java.util.UUID;

/** Presentation models of the editorial admin pages; they carry no reader DTOs or rendered reader output. */
public final class EditorialViews {
    private EditorialViews() {
    }

    /**
     * Shared page chrome.
     * @param title page title
     * @param csrf anti-forgery token metadata
     * @param toasts admin toast region
     */
    public record Chrome(String title, CsrfViewModel csrf, ToastRegionViewModel toasts) {
    }

    /**
     * A search hit.
     * @param id record UUID
     * @param name display name
     * @param path edit page path
     */
    public record Hit(UUID id, String name, String path) {
    }

    /**
     * Catalog search page.
     * @param chrome page chrome
     * @param area area path segment
     * @param areaLabel area display name
     * @param query current search text
     * @param hits authorized hits
     * @param nextPath path of the next page, or {@code null}
     */
    public record ListPage(Chrome chrome, String area, String areaLabel, String query, List<Hit> hits, String nextPath) {
    }

    /**
     * A user-facing message without protected source.
     * @param level Bootstrap alert level
     * @param text message
     * @param details safe field diagnostics
     */
    public record Message(String level, String text, List<String> details) {
    }

    /**
     * A repeated row of a record field such as a required skill.
     * @param skill row name
     * @param value row value
     */
    public record Row(String skill, String value) {
    }

    /**
     * One form control.
     * @param kind {@code readonly}, {@code text}, {@code enum}, {@code markdown} or {@code rows}
     * @param name form parameter name
     * @param id element id
     * @param label label
     * @param value current or retained value
     * @param choices enum choices
     * @param rows repeated rows
     */
    public record Input(String kind, String name, String id, String label, String value, List<String> choices,
                        List<Row> rows) {
    }

    /**
     * Rendered simulated-reader preview.
     * @param visibility {@code READABLE}, {@code TEASER}, {@code HIDDEN} or {@code UNAVAILABLE}
     * @param products simulated reader products
     * @param sections rendered sections
     * @param problems reasons why no preview could be rendered
     */
    public record Preview(String visibility, List<String> products, List<Section> sections, List<String> problems) {
    }

    /**
     * Preview section.
     * @param label label
     * @param html sanitized server-rendered HTML, or {@code null}
     * @param text plain value, or {@code null}
     */
    public record Section(String label, String html, String text) {
    }

    /**
     * The edit page.
     * @param chrome page chrome
     * @param area area path segment
     * @param areaLabel area display name
     * @param id record UUID
     * @param name record name
     * @param revision revision the form is based on
     * @param inputs form controls
     * @param messages alerts
     * @param saved whether the last save succeeded
     * @param preview preview to show, or {@code null}
     */
    public record EditPage(Chrome chrome, String area, String areaLabel, UUID id, String name, String revision,
                           List<Input> inputs, List<Message> messages, boolean saved, Preview preview) {
        public String path() {
            return "/admin/catalog/" + area + "/" + id;
        }
    }
}
