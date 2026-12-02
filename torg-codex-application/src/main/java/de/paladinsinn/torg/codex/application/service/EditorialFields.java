package de.paladinsinn.torg.codex.application.service;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog.Change;
import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog.Field;
import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog.Issue;
import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog.Kind;
import de.paladinsinn.torg.codex.domain.model.ClearanceLevel;
import de.paladinsinn.torg.codex.domain.model.DifficultyNumber;
import de.paladinsinn.torg.codex.domain.model.Spell;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Allowlisted editorial field descriptors of a category and the conversion between domain records and typed
 * editorial values. Omitted values keep the saved state; equal or blank-equivalent submissions are no change.
 * Names and publication assignments stay read-only until renames (T029) and assignments (US2) are enabled.
 */
public final class EditorialFields {
    static final String NAME = "name";
    static final String PUBLICATIONS = "publications";
    static final String CLEARANCE = "clearanceLevel";
    static final String AXIOM = "axiom";
    static final String SKILLS = "requiredSkills";
    static final String SKILL = "skill";
    static final String VALUE = "value";
    static final String CASTING_TIME = "castingTime";
    static final String DN = "dn";
    static final String LEVEL = "level";
    static final String TEXT = "text";
    static final String RANGE = "range";
    static final String DURATION = "duration";

    private static final List<Field> SPELL = List.of(
            field(NAME, "Name", Kind.TEXT, true, false),
            new Field(PUBLICATIONS, "Publications", Kind.REFERENCE, true, false, true, List.of(), List.of(), "publications"),
            new Field(CLEARANCE, "Clearance level", Kind.ENUM, false, true, false,
                    Arrays.stream(ClearanceLevel.values()).map(ClearanceLevel::getFullName).toList(), List.of(), null),
            field(AXIOM, "Axiom", Kind.TEXT, false, true),
            new Field(SKILLS, "Required skills", Kind.RECORD, false, true, true, List.of(),
                    List.of(field(SKILL, "Skill", Kind.TEXT, true, true), field(VALUE, "Value", Kind.INTEGER, true, true)),
                    null),
            field(CASTING_TIME, "Casting time", Kind.TEXT, false, true),
            new Field(DN, "Difficulty", Kind.RECORD, false, true, false, List.of(),
                    List.of(field(LEVEL, "Level", Kind.TEXT, false, true), field(TEXT, "Text", Kind.TEXT, false, true)),
                    null),
            field(RANGE, "Range", Kind.TEXT, false, true),
            field(DURATION, "Duration", Kind.TEXT, false, true),
            field(TEXT, "Text", Kind.MARKDOWN, false, true));

    private EditorialFields() {
    }

    private static Field field(String key, String label, Kind kind, boolean required, boolean mutable) {
        return new Field(key, label, kind, required, mutable, false, List.of(), List.of(), null);
    }

    static List<Field> spell() {
        return SPELL;
    }

    static Map<String, Object> values(Spell spell) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(NAME, spell.name());
        values.put(PUBLICATIONS, List.copyOf(new TreeSet<>(spell.products() == null ? Set.of() : spell.products())));
        values.put(CLEARANCE, spell.clearanceLevel() == null ? null : spell.clearanceLevel().getFullName());
        values.put(AXIOM, spell.axiom());
        List<Map<String, Object>> skills = new ArrayList<>();
        new TreeMap<>(spell.requiredSkills() == null ? Map.<String, Integer>of() : spell.requiredSkills())
                .forEach((skill, value) -> {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put(SKILL, skill);
                    entry.put(VALUE, value);
                    skills.add(entry);
                });
        values.put(SKILLS, skills);
        values.put(CASTING_TIME, spell.castingTime());
        Map<String, Object> dn = null;
        if (spell.dn() != null) {
            dn = new LinkedHashMap<>();
            dn.put(LEVEL, spell.dn().level());
            dn.put(TEXT, spell.dn().text());
        }
        values.put(DN, dn);
        values.put(RANGE, spell.range());
        values.put(DURATION, spell.duration());
        values.put(TEXT, spell.text());
        return values;
    }

    /** Text-valued fields of a spell, including nested ones, as scanned for Codex markup. */
    static Map<String, String> texts(Spell spell) {
        Map<String, String> texts = new LinkedHashMap<>();
        texts.put(NAME, spell.name());
        texts.put(AXIOM, spell.axiom());
        if (spell.requiredSkills() != null) {
            new TreeMap<>(spell.requiredSkills()).keySet().forEach(skill -> texts.put(SKILLS + "." + skill, skill));
        }
        texts.put(CASTING_TIME, spell.castingTime());
        texts.put(DN + "." + LEVEL, spell.dn() == null ? null : spell.dn().level());
        texts.put(DN + "." + TEXT, spell.dn() == null ? null : spell.dn().text());
        texts.put(RANGE, spell.range());
        texts.put(DURATION, spell.duration());
        texts.put(TEXT, spell.text());
        return texts;
    }

    /** Applies a change to the saved spell; problems are added to {@code issues}. */
    static Spell merge(Spell saved, Change change, List<Issue> issues) {
        var savedValues = values(saved);
        change.relationships().keySet().forEach(key -> issues.add(unknown(key)));
        ClearanceLevel clearance = saved.clearanceLevel();
        String axiom = saved.axiom();
        Map<String, Integer> skills = saved.requiredSkills();
        String castingTime = saved.castingTime();
        DifficultyNumber dn = saved.dn();
        String range = saved.range();
        String duration = saved.duration();
        String text = saved.text();
        for (var entry : change.values().entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            switch (key) {
                case NAME, PUBLICATIONS -> {
                    if (!Objects.equals(normalized(value), normalized(savedValues.get(key)))) {
                        issues.add(new Issue(key, "immutable", "This field cannot be changed here."));
                    }
                }
                case CLEARANCE -> {
                    clearance = clearance(value, clearance, issues);
                }
                case AXIOM -> {
                    axiom = text(key, value, axiom, issues);
                }
                case SKILLS -> {
                    skills = skills(value, skills, issues);
                }
                case CASTING_TIME -> {
                    castingTime = text(key, value, castingTime, issues);
                }
                case DN -> {
                    dn = dn(value, dn, issues);
                }
                case RANGE -> {
                    range = text(key, value, range, issues);
                }
                case DURATION -> {
                    duration = text(key, value, duration, issues);
                }
                case TEXT -> {
                    text = text(key, value, text, issues);
                }
                default -> issues.add(unknown(key));
            }
        }
        return new Spell(saved.id(), saved.name(), clearance, saved.products(), axiom, skills, castingTime, dn, range,
                duration, text);
    }

    private static Issue unknown(String key) {
        return new Issue(key, "unknown-field", "This field does not exist for the category.");
    }

    private static Object normalized(Object value) {
        if (value instanceof String text && text.isBlank()) {
            return null;
        }
        if (value instanceof Collection<?> items) {
            return new TreeSet<>(items.stream().map(String::valueOf).toList());
        }
        return value;
    }

    private static String text(String key, Object value, String saved, List<Issue> issues) {
        if (value != null && !(value instanceof String)) {
            issues.add(new Issue(key, "type", "Expected text."));
            return saved;
        }
        String proposed = (String) value;
        return Objects.equals(normalized(proposed), normalized(saved)) ? saved : proposed;
    }

    private static ClearanceLevel clearance(Object value, ClearanceLevel saved, List<Issue> issues) {
        if (value == null || value instanceof String blank && blank.isBlank()) {
            return null;
        }
        for (ClearanceLevel level : ClearanceLevel.values()) {
            if (level.getFullName().equals(value)) {
                return level;
            }
        }
        issues.add(new Issue(CLEARANCE, "choice", "Choose one of the listed clearance levels."));
        return saved;
    }

    private static DifficultyNumber dn(Object value, DifficultyNumber saved, List<Issue> issues) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof Map<?, ?> map) || !Set.of(LEVEL, TEXT).containsAll(map.keySet())) {
            issues.add(new Issue(DN, "type", "Expected a difficulty with level and text."));
            return saved;
        }
        String level = text(DN + "." + LEVEL, map.containsKey(LEVEL) ? map.get(LEVEL) : saved == null ? null : saved.level(),
                saved == null ? null : saved.level(), issues);
        String text = text(DN + "." + TEXT, map.containsKey(TEXT) ? map.get(TEXT) : saved == null ? null : saved.text(),
                saved == null ? null : saved.text(), issues);
        if (saved != null && Objects.equals(level, saved.level()) && Objects.equals(text, saved.text())) {
            return saved;
        }
        return level == null && text == null ? null : new DifficultyNumber(level, text);
    }

    private static Map<String, Integer> skills(Object value, Map<String, Integer> saved, List<Issue> issues) {
        if (value == null) {
            return Map.of();
        }
        if (!(value instanceof List<?> list)) {
            issues.add(new Issue(SKILLS, "type", "Expected a list of skills and values."));
            return saved;
        }
        Map<String, Integer> skills = new LinkedHashMap<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> row) || !Set.of(SKILL, VALUE).equals(row.keySet())
                    || !(row.get(SKILL) instanceof String skill) || skill.isBlank()
                    || !(row.get(VALUE) instanceof Number number) || number.doubleValue() != number.intValue()) {
                issues.add(new Issue(SKILLS, "type", "Each required skill needs a name and a whole-number value."));
                return saved;
            }
            if (skills.put(skill.strip(), number.intValue()) != null) {
                issues.add(new Issue(SKILLS, "duplicate", "A skill is listed more than once."));
                return saved;
            }
        }
        return skills.equals(saved == null ? Map.of() : saved) ? saved : Map.copyOf(skills);
    }
}
