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
     * @param areas navigation to every editable category
     */
    public record ListPage(Chrome chrome, String area, String areaLabel, String query, List<Hit> hits, String nextPath,
                           List<Option> areas) {
        public String createPath() {
            return "/admin/catalog/" + area + "/new";
        }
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
     * A repeated row of a record field such as a required skill, one cell per column.
     * @param cells cell values in column order
     */
    public record Row(List<String> cells) {
    }

    /**
     * A column of repeated rows.
     * @param key nested value key, used in the form parameter name
     * @param label label
     * @param numeric whether the column holds whole numbers
     */
    public record Column(String key, String label, boolean numeric) {
    }

    /**
     * A selectable option, such as an assignable publication or a category.
     * @param value submitted value or link target
     * @param label label
     * @param checked whether selected
     */
    public record Option(String value, String label, boolean checked) {
    }

    /**
     * One form control.
     * @param kind {@code readonly}, {@code text}, {@code integer}, {@code boolean}, {@code enum}, {@code markdown},
     *             {@code list}, {@code options}, {@code rows} or {@code relationship}
     * @param name form parameter name; relationship deltas use {@code <name>.add} and {@code <name>.remove}
     * @param id element id
     * @param label label
     * @param value current or retained value; a help note for relationships
     * @param choices enum choices
     * @param rows repeated rows
     * @param columns columns of repeated rows
     * @param values repeated values of a list
     * @param options selectable options; the eligible additions of a relationship
     * @param members current relationship members the editor may change, checked when marked for removal
     */
    @lombok.Builder
    public record Input(String kind, String name, String id, String label, String value, List<String> choices,
                        List<Row> rows, List<Column> columns, List<String> values, List<Option> options,
                        List<Option> members) {
        public Input {
            value = value == null ? "" : value;
            choices = choices == null ? List.of() : List.copyOf(choices);
            rows = rows == null ? List.of() : List.copyOf(rows);
            columns = columns == null ? List.of() : List.copyOf(columns);
            values = values == null ? List.of() : List.copyOf(values);
            options = options == null ? List.of() : List.copyOf(options);
            members = members == null ? List.of() : List.copyOf(members);
        }
    }

    /**
     * Eligible additions of a relationship field.
     * @param options the first page of eligible records
     * @param more whether further eligible records exist
     */
    public record Choices(List<Option> options, boolean more) {
        public Choices {
            options = List.copyOf(options);
        }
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
     * The edit page of a record, or the creation page when {@code id} is {@code null}.
     * @param chrome page chrome
     * @param area area path segment
     * @param areaLabel area display name
     * @param id record UUID, or {@code null} on creation
     * @param name record name, or the new-entry title
     * @param revision revision the form is based on, or {@code null} on creation
     * @param inputs form controls
     * @param messages alerts
     * @param saved whether the last save succeeded
     * @param preview preview to show, or {@code null}
     */
    public record EditPage(Chrome chrome, String area, String areaLabel, UUID id, String name, String revision,
                           List<Input> inputs, List<Message> messages, boolean saved, Preview preview) {
        /** Form target: the record, or the category on creation. */
        public String path() {
            return id == null ? "/admin/catalog/" + area : "/admin/catalog/" + area + "/" + id;
        }

        /** Target of the native and htmx preview. */
        public String previewPath() {
            return path() + "/preview";
        }

        /** Where discarding leads: the saved record, or a fresh creation form. */
        public String discardPath() {
            return id == null ? "/admin/catalog/" + area + "/new" : path();
        }

        public boolean creating() {
            return id == null;
        }
    }
}
