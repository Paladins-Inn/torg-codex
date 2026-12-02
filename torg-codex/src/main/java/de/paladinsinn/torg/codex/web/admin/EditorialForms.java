package de.paladinsinn.torg.codex.web.admin;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog;
import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog.Field;
import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog.Kind;
import de.paladinsinn.torg.codex.application.port.in.EditorialPreview;
import org.springframework.util.MultiValueMap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts between editorial values and the native admin form. Only submitted controls become change values,
 * so omitted fields keep their saved state; browser line breaks are normalized to the stored form.
 */
final class EditorialForms {
    static final String VALUES = "values.";
    static final String REVISION = "revision";
    private static final String SKILL = "skill";
    private static final String VALUE = "value";

    private EditorialForms() {
    }

    /** Builds the change from submitted controls of mutable fields. */
    static EditorialCatalog.Change change(MultiValueMap<String, String> form, List<Field> fields) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Field field : fields) {
            if (!field.mutable()) {
                continue;
            }
            String name = VALUES + field.key();
            if (field.kind() == Kind.RECORD && field.repeated()) {
                if (form.containsKey(name)) {
                    values.put(field.key(), rows(form, name));
                }
            } else if (field.kind() == Kind.RECORD) {
                Map<String, Object> record = new LinkedHashMap<>();
                field.children().stream().filter(child -> form.containsKey(name + "." + child.key()))
                        .forEach(child -> record.put(child.key(), text(form.getFirst(name + "." + child.key()))));
                if (!record.isEmpty()) {
                    values.put(field.key(), record);
                }
            } else if (form.containsKey(name)) {
                values.put(field.key(), text(form.getFirst(name)));
            }
        }
        return new EditorialCatalog.Change(values, Map.of());
    }

    private static List<Map<String, Object>> rows(MultiValueMap<String, String> form, String name) {
        List<String> skills = form.getOrDefault(name + "." + SKILL, List.of());
        List<String> numbers = form.getOrDefault(name + "." + VALUE, List.of());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < skills.size(); i++) {
            String skill = text(skills.get(i));
            String number = i < numbers.size() ? text(numbers.get(i)) : null;
            if (skill == null && number == null) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put(SKILL, skill);
            row.put(VALUE, number == null ? null : integer(number));
            rows.add(row);
        }
        return rows;
    }

    private static Object integer(String value) {
        try {
            return Integer.valueOf(value.strip());
        } catch (NumberFormatException invalid) {
            return value;
        }
    }

    private static String text(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.replace("\r\n", "\n").replace('\r', '\n');
        return normalized.isBlank() ? null : normalized;
    }

    /** Form controls showing the saved values overlaid with the submitted draft, if any. */
    static List<EditorialViews.Input> inputs(List<Field> fields, Map<String, Object> saved,
                                             MultiValueMap<String, String> draft) {
        List<EditorialViews.Input> inputs = new ArrayList<>();
        for (Field field : fields) {
            String name = VALUES + field.key();
            String id = "field-" + field.key();
            Object value = saved.get(field.key());
            if (!field.mutable()) {
                inputs.add(input("readonly", name, id, field.label(), display(value)));
            } else if (field.kind() == Kind.RECORD && field.repeated()) {
                inputs.add(new EditorialViews.Input("rows", name, id, field.label(), null, List.of(),
                        draft != null && draft.containsKey(name) ? draftRows(draft, name) : savedRows(value)));
            } else if (field.kind() == Kind.RECORD) {
                Map<?, ?> record = value instanceof Map<?, ?> map ? map : Map.of();
                for (Field child : field.children()) {
                    String childName = name + "." + child.key();
                    inputs.add(input("text", childName, id + "-" + child.key(), field.label() + " " + child.label().toLowerCase(
                            java.util.Locale.ROOT), retained(draft, childName, record.get(child.key()))));
                }
            } else {
                String kind = field.kind() == Kind.MARKDOWN ? "markdown" : field.kind() == Kind.ENUM ? "enum" : "text";
                inputs.add(new EditorialViews.Input(kind, name, id, field.label(), retained(draft, name, value),
                        field.choices(), List.of()));
            }
        }
        return inputs;
    }

    private static EditorialViews.Input input(String kind, String name, String id, String label, String value) {
        return new EditorialViews.Input(kind, name, id, label, value, List.of(), List.of());
    }

    private static String retained(MultiValueMap<String, String> draft, String name, Object saved) {
        if (draft != null && draft.containsKey(name)) {
            return Objects.requireNonNullElse(draft.getFirst(name), "").replace("\r\n", "\n");
        }
        return saved == null ? "" : String.valueOf(saved);
    }

    private static String display(Object value) {
        if (value instanceof List<?> list) {
            return String.join(", ", list.stream().map(String::valueOf).toList());
        }
        return value == null ? "" : String.valueOf(value);
    }

    private static List<EditorialViews.Row> savedRows(Object value) {
        List<EditorialViews.Row> rows = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> row) {
                    rows.add(new EditorialViews.Row(String.valueOf(row.get(SKILL)), String.valueOf(row.get(VALUE))));
                }
            }
        }
        return rows;
    }

    private static List<EditorialViews.Row> draftRows(MultiValueMap<String, String> draft, String name) {
        List<String> skills = draft.getOrDefault(name + "." + SKILL, List.of());
        List<String> numbers = draft.getOrDefault(name + "." + VALUE, List.of());
        List<EditorialViews.Row> rows = new ArrayList<>();
        for (int i = 0; i < skills.size(); i++) {
            String number = i < numbers.size() ? numbers.get(i) : "";
            if (!skills.get(i).isBlank() || !number.isBlank()) {
                rows.add(new EditorialViews.Row(skills.get(i), number));
            }
        }
        return rows;
    }

    /** Converts a rendering of the use case into its view, keeping sanitized HTML and plain text apart. */
    static EditorialViews.Preview preview(EditorialPreview.Rendering rendering) {
        return new EditorialViews.Preview(rendering.visibility().name(), rendering.simulatedProducts(),
                rendering.sections().stream().map(section -> new EditorialViews.Section(section.label(), section.html(),
                        section.text())).toList(), List.of());
    }
}
