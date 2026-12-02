package de.paladinsinn.torg.codex.application.service;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog.Issue;
import de.paladinsinn.torg.codex.application.port.out.EditorialReferenceLookup;
import de.paladinsinn.torg.codex.domain.markup.ConditionalBlockProcessor;
import de.paladinsinn.torg.codex.domain.markup.EntityReferenceProcessor;
import de.paladinsinn.torg.codex.domain.markup.EntityReferenceProcessor.Reference;
import de.paladinsinn.torg.codex.domain.markup.EntityType;
import lombok.RequiredArgsConstructor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Shared markup check of drafts and saves. Only changed fields are checked, and within them only new or changed
 * constructs: malformed or unbalanced publication conditions, conditions naming unknown publications and Codex
 * references to unresolved targets are rejected, while untouched legacy constructs are preserved as they are.
 * Diagnostics never echo source.
 */
@RequiredArgsConstructor
public final class EditorialMarkupValidator {
    private static final Pattern CONDITION = Pattern.compile("<IF:!?([a-z0-9-]+)>");
    private final EditorialReferenceLookup lookup;

    /**
     * @param saved text fields of the stored record keyed by field key
     * @param proposed text fields of the proposed record keyed by field key
     * @return the diagnostics; empty when the changed markup is acceptable
     */
    public List<Issue> validate(Map<String, String> saved, Map<String, String> proposed) {
        List<Issue> issues = new ArrayList<>();
        for (var field : proposed.entrySet()) {
            String before = saved.get(field.getKey());
            String after = field.getValue();
            if (!Objects.equals(before, after)) {
                conditions(field.getKey(), before, after, issues);
                references(field.getKey(), before, after, issues);
            }
        }
        return issues;
    }

    private void conditions(String field, String before, String after, List<Issue> issues) {
        List<String> constructs = ConditionalBlockProcessor.constructs(after);
        if (ConditionalBlockProcessor.dependencies(after).isEmpty()) {
            if (!constructs.equals(ConditionalBlockProcessor.constructs(before))) {
                issues.add(new Issue(field, "malformed-condition",
                        "A publication condition is malformed, unclosed or nested."));
            }
            return;
        }
        Set<String> added = publications(constructs);
        added.removeAll(publications(ConditionalBlockProcessor.constructs(before)));
        if (!added.isEmpty() && !lookup.knownPublications(Set.copyOf(added)).containsAll(added)) {
            issues.add(new Issue(field, "unknown-publication", "A condition names a publication that does not exist."));
        }
    }

    private void references(String field, String before, String after, List<Issue> issues) {
        Set<Reference> added = new HashSet<>(EntityReferenceProcessor.references(after));
        added.removeAll(EntityReferenceProcessor.references(before));
        Map<EntityType, Set<String>> byType = added.stream().collect(Collectors.groupingBy(Reference::type,
                Collectors.mapping(Reference::identifier, Collectors.toSet())));
        for (var entry : byType.entrySet()) {
            if (!lookup.resolvableReferences(entry.getKey(), entry.getValue()).containsAll(entry.getValue())) {
                issues.add(new Issue(field, "unresolved-reference", "A Codex reference points to no existing entry."));
                return;
            }
        }
    }

    private static Set<String> publications(List<String> constructs) {
        Set<String> ids = new HashSet<>();
        for (String construct : constructs) {
            Matcher matcher = CONDITION.matcher(construct);
            if (matcher.matches()) {
                ids.add(matcher.group(1));
            }
        }
        return ids;
    }
}
