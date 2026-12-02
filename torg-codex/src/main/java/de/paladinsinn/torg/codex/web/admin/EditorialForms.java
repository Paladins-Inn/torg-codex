package de.paladinsinn.torg.codex.web.admin;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog;
import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog.Field;
import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog.Kind;
import de.paladinsinn.torg.codex.application.port.in.EditorialPreview;
import org.springframework.util.MultiValueMap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Converts between typed editorial values and the native admin form. Only submitted controls become change
 * values, so omitted fields keep their saved state; repeated fields and rows carry a hidden marker so that an
 * emptied list is submitted as such. Submitted values of read-only fields are forwarded too, so the shared rules
 * reject them exactly as on the API. Browser line breaks are normalized to the stored form.
 */
final class EditorialForms {
    static final String VALUES = "values.";
    static final String REVISION = "revision";
    private static final String TRUE = "true";

    private EditorialForms() {
    }

    /** Builds the change from the submitted controls of the operation's fields. */
    static EditorialCatalog.Change change(MultiValueMap<String, String> form, List<Field> fields) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Field field : fields) {
            String name = VALUES + field.key();
            if (field.kind() == Kind.RECORD && field.repeated()) {
                if (form.containsKey(name)) {
                    values.put(field.key(), rows(form, name, field.children()));
                }
            } else if (field.kind() == Kind.RECORD) {
                Map<String, Object> record = new LinkedHashMap<>();
                field.children().stream().filter(child -> form.containsKey(name + "." + child.key()))
                        .forEach(child -> record.put(child.key(), text(form.getFirst(name + "." + child.key()))));
                if (!record.isEmpty()) {
                    values.put(field.key(), record);
                }
            } else if (form.containsKey(name)) {
                List<String> submitted = form.get(name);
                if (field.repeated()) {
                    values.put(field.key(), submitted.stream().map(EditorialForms::text).filter(Objects::nonNull).toList());
                } else if (field.kind() == Kind.BOOLEAN) {
                    values.put(field.key(), TRUE.equals(submitted.getLast()));
                } else {
                    values.put(field.key(), text(submitted.getFirst()));
                }
            }
        }
        return new EditorialCatalog.Change(values, Map.of());
    }

    private static List<Map<String, Object>> rows(MultiValueMap<String, String> form, String name, List<Field> columns) {
        int size = columns.stream().mapToInt(column -> form.getOrDefault(name + "." + column.key(), List.of()).size())
                .max().orElse(0);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            Map<String, Object> row = new LinkedHashMap<>();
            boolean blank = true;
            for (Field column : columns) {
                List<String> cells = form.getOrDefault(name + "." + column.key(), List.of());
                String cell = i < cells.size() ? text(cells.get(i)) : null;
                blank &= cell == null;
                row.put(column.key(), cell != null && column.kind() == Kind.INTEGER ? integer(cell) : cell);
            }
            if (!blank) {
                rows.add(row);
            }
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

    /**
     * Form controls showing the saved values overlaid with the submitted draft, if any.
     *
     * @param fields field descriptors of the operation
     * @param saved saved typed values; empty on creation
     * @param draft submitted form, or {@code null}
     * @param assignable assignable publications as options (Codex ID and title)
     * @return the controls
     */
    static List<EditorialViews.Input> inputs(List<Field> fields, Map<String, Object> saved,
                                             MultiValueMap<String, String> draft, List<EditorialViews.Option> assignable) {
        List<EditorialViews.Input> inputs = new ArrayList<>();
        for (Field field : fields) {
            String name = VALUES + field.key();
            String id = "field-" + field.key();
            Object value = saved.get(field.key());
            var input = EditorialViews.Input.builder().name(name).id(id).label(field.label());
            if (!field.mutable()) {
                inputs.add(input.kind("readonly").value(display(value)).build());
            } else if (field.kind() == Kind.RECORD && field.repeated()) {
                inputs.add(input.kind("rows").columns(field.children().stream().map(column -> new EditorialViews.Column(
                                column.key(), column.label(), column.kind() == Kind.INTEGER)).toList())
                        .rows(draft != null && draft.containsKey(name) ? draftRows(draft, name, field.children())
                                : savedRows(value, field.children())).build());
            } else if (field.kind() == Kind.RECORD) {
                Map<?, ?> record = value instanceof Map<?, ?> map ? map : Map.of();
                for (Field child : field.children()) {
                    String childName = name + "." + child.key();
                    inputs.add(EditorialViews.Input.builder().kind("text").name(childName).id(id + "-" + child.key())
                            .label(field.label() + " " + child.label().toLowerCase(Locale.ROOT))
                            .value(retained(draft, childName, record.get(child.key()))).build());
                }
            } else if (field.repeated()) {
                List<String> current = draft != null && draft.containsKey(name)
                        ? draft.get(name).stream().filter(item -> item != null && !item.isBlank()).toList()
                        : value instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of();
                if (field.kind() == Kind.REFERENCE && "publications".equals(field.targetArea())) {
                    inputs.add(input.kind("options").options(options(assignable, current)).build());
                } else {
                    inputs.add(input.kind("list").values(current).build());
                }
            } else {
                inputs.add(input.kind(kind(field)).value(retained(draft, name, value)).choices(field.choices()).build());
            }
        }
        return inputs;
    }

    private static String kind(Field field) {
        return switch (field.kind()) {
            case MARKDOWN -> "markdown";
            case ENUM -> "enum";
            case INTEGER -> "integer";
            case BOOLEAN -> "boolean";
            default -> "text";
        };
    }

    private static List<EditorialViews.Option> options(List<EditorialViews.Option> assignable, List<String> current) {
        Set<String> selected = new LinkedHashSet<>(current);
        List<EditorialViews.Option> options = new ArrayList<>();
        for (var option : assignable) {
            options.add(new EditorialViews.Option(option.value(), option.label(), selected.remove(option.value())));
        }
        selected.forEach(kept -> options.add(new EditorialViews.Option(kept, kept, true)));
        return options;
    }

    private static String retained(MultiValueMap<String, String> draft, String name, Object saved) {
        if (draft != null && draft.containsKey(name)) {
            // Checkboxes submit a hidden fallback before the checked value; the last value wins.
            List<String> submitted = draft.get(name);
            return submitted.isEmpty() ? "" : Objects.requireNonNullElse(submitted.getLast(), "").replace("\r\n", "\n");
        }
        return saved == null ? "" : String.valueOf(saved);
    }

    private static String display(Object value) {
        if (value instanceof List<?> list) {
            return String.join(", ", list.stream().map(String::valueOf).toList());
        }
        return value == null ? "" : String.valueOf(value);
    }

    private static List<EditorialViews.Row> savedRows(Object value, List<Field> columns) {
        List<EditorialViews.Row> rows = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> row) {
                    rows.add(new EditorialViews.Row(columns.stream()
                            .map(column -> row.get(column.key()) == null ? "" : String.valueOf(row.get(column.key())))
                            .toList()));
                }
            }
        }
        return rows;
    }

    private static List<EditorialViews.Row> draftRows(MultiValueMap<String, String> draft, String name,
                                                      List<Field> columns) {
        int size = columns.stream().mapToInt(column -> draft.getOrDefault(name + "." + column.key(), List.of()).size())
                .max().orElse(0);
        List<EditorialViews.Row> rows = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            List<String> cells = new ArrayList<>();
            for (Field column : columns) {
                List<String> submitted = draft.getOrDefault(name + "." + column.key(), List.of());
                cells.add(i < submitted.size() ? Objects.requireNonNullElse(submitted.get(i), "") : "");
            }
            if (cells.stream().anyMatch(cell -> !cell.isBlank())) {
                rows.add(new EditorialViews.Row(cells));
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
