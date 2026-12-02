package de.paladinsinn.torg.codex.web.admin;

import de.paladinsinn.torg.codex.application.port.out.EditorialIdentityPort;
import de.paladinsinn.torg.codex.data.repository.SpellRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.AFTER_TEST_CLASS;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.BEFORE_TEST_CLASS;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Transactional editorial writes through the browser surface (T017): saved and proposed scope, markup
 * validation of changed constructs only, revision conflicts, loss of grants and metadata-only audit that is
 * visible solely through the restricted reviewer view.
 */
@Sql(scripts = {"/sql/editorial-suite-catalog.sql", "/sql/editorial-fixture-keys.sql",
        "/sql/editorial-catalog-seed.sql", "/sql/editorial-resource-seed.sql"}, executionPhase = BEFORE_TEST_CLASS)
@Sql(scripts = {"/sql/editorial-suite-catalog.sql", "/sql/editorial-fixture-keys.sql",
        "/sql/editorial-resource-cleanup.sql", "/sql/editorial-catalog-cleanup.sql"}, executionPhase = AFTER_TEST_CLASS)
@lombok.RequiredArgsConstructor(onConstructor_ = @Autowired)
class EditorialCatalogIT extends EditorialTestSupport {
    private static final String SUITE = "catalog";
    private static final String A = SUITE + "-a";
    private static final String B = SUITE + "-b";
    private static final Pattern REVISION = Pattern.compile("name=\"revision\" value=\"([^\"]+)\"");

    private final WebApplicationContext context;
    private final SpellRepository spells;
    private final EditorialIdentityPort identities;
    private final DataSource dataSource;
    private final TransactionTemplate transactions;
    private MockMvc mvc;

    @BeforeAll
    static void provisionReviewer(@Autowired DataSource dataSource) throws Exception {
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            statement.execute(new ClassPathResource("operations/postgresql/provision-audit-reviewer.sql")
                    .getContentAsString(StandardCharsets.UTF_8));
        }
    }

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        grantBrowserPermissions(resourceId(SUITE, 1), resourceId(SUITE, 2));
    }

    private static UUID spell(int slot) {
        return fixtureId(SUITE, slot);
    }

    private static String path(int slot) {
        return "/admin/catalog/spells/" + spell(slot);
    }

    private MockHttpSession chief(String subject) throws Exception {
        return browserLogin(mvc, subject, List.of(CHIEF));
    }

    private MockHttpSession scoped(String subject, String... codexIds) throws Exception {
        return browserLogin(mvc, subject, java.util.Arrays.stream(codexIds).map(EditorialTestSupport::editorRole).toList());
    }

    @Test
    void chiefSaveCommitsChangeRevisionAndMetadataOnlyAudit() throws Exception {
        var session = chief("catalog-chief");
        Instant before = Instant.now().minusSeconds(1);
        String revision = revision(open(session, 3));
        var saved = save(session, 3, revision, Map.of("values.text", "## Heading\n\nDraft. <IF:" + B
                + ">Owned passage.</IF><IF:!" + B + ">Alternative.</IF>"));
        assertThat(saved.getStatus()).isEqualTo(303);
        assertThat(saved.getRedirectedUrl()).startsWith(path(3));
        assertThat(text(3)).startsWith("## Heading\n\nDraft. <IF:" + B + ">");
        assertThat(revision(open(session, 3))).isNotEqualTo(revision);

        UUID actor = identities.resolveActive(issuer(), "catalog-chief", null).orElseThrow();
        var audit = reviewerAudit(spell(3));
        assertThat(audit).hasSize(1);
        assertThat(audit.getFirst()).containsEntry("actor_id", actor).containsEntry("target_category", "spell")
                .containsEntry("target_id", spell(3)).containsEntry("action", "update").containsEntry("resulting_revision", 1L)
                .containsOnlyKeys("actor_id", "target_category", "target_id", "occurred_at", "action", "resulting_revision");
        assertThat((Instant) audit.getFirst().get("occurred_at")).isAfter(before);

        assertThat(mvc.perform(get("/admin/audit").session(session)).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/api/admin/audit").header("Authorization", "Bearer "
                + accessToken("catalog-chief", List.of(CHIEF), null))).andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void omittedFieldsArePreservedAndScopedEditorsNeedEveryPublication() throws Exception {
        var both = scoped("catalog-a-b", A, B);
        var saved = save(both, 6, revision(open(both, 6)), Map.of("values.castingTime", "1 action"));
        assertThat(saved.getStatus()).isEqualTo(303);
        assertThat(text(6)).isEqualTo("Draft. <IF:" + B + ">Owned passage.</IF><IF:!" + B + ">Alternative.</IF>");

        var aOnly = scoped("catalog-a-only", A);
        for (int slot : new int[]{5, 6, 7, 3, 8}) {
            assertThat(mvc.perform(get(path(slot)).session(aOnly)).andReturn().getResponse().getStatus())
                    .as("read slot %s", slot).isEqualTo(404);
            var denied = save(aOnly, slot, "0", Map.of("values.text", "Overwritten by A"));
            assertThat(denied.getStatus()).as("save slot %s", slot).isEqualTo(404);
            assertThat(denied.getContentAsString()).doesNotContain("Overwritten by A");
        }
        assertThat(text(5)).isEqualTo("Plain draft.");

        var own = save(aOnly, 4, revision(open(aOnly, 4)), Map.of("values.text", "A-only correction."));
        assertThat(own.getStatus()).isEqualTo(303);
        assertThat(text(4)).isEqualTo("A-only correction.");
    }

    @Test
    void proposedScopeAndChangedMarkupAreValidatedWithoutTouchingTheSavedRecord() throws Exception {
        var aOnly = scoped("catalog-a-only-2", A);
        String revision = revision(open(aOnly, 4));
        int audits = reviewerAudit(spell(4)).size();
        String current = text(4);

        var foreign = save(aOnly, 4, revision, Map.of("values.text", "Mine. <IF:" + B + ">Foreign.</IF>"));
        assertThat(foreign.getStatus()).isEqualTo(403);
        assertThat(foreign.getContentAsString()).contains("Foreign.");
        var malformed = save(aOnly, 4, revision, Map.of("values.text", "Mine. <IF:" + A + ">unclosed"));
        assertThat(malformed.getStatus()).isEqualTo(422);
        assertThat(malformed.getContentAsString()).contains("unclosed");
        var unknown = save(aOnly, 4, revision, Map.of("values.text", "<IF:catalog-unknown>x</IF>"));
        assertThat(unknown.getStatus()).isEqualTo(422);
        var unresolved = save(aOnly, 4, revision, Map.of("values.text", "See <spell:missing-target>."));
        assertThat(unresolved.getStatus()).isEqualTo(422);

        assertThat(text(4)).isEqualTo(current);
        assertThat(reviewerAudit(spell(4))).hasSize(audits);
        assertThat(save(aOnly, 4, revision, Map.of("values.text", current + " See <spell:editorial-spell-5>."))
                .getStatus()).isEqualTo(303);
    }

    @Test
    void untouchedLegacyMarkupIsPreservedForChiefRepairs() throws Exception {
        String legacy = "Legacy <IF:legacy-x>open and <spell:gone-target> link";
        transactions.executeWithoutResult(tx -> spells.findById(spell(8)).orElseThrow().setText(legacy));
        var session = chief("catalog-chief-legacy");
        String revision = revision(open(session, 8));

        var unrelated = save(session, 8, revision, Map.of("values.castingTime", "Instant", "values.text", legacy));
        assertThat(unrelated.getStatus()).isEqualTo(303);
        assertThat(text(8)).isEqualTo(legacy);

        String prose = legacy.replace("Legacy", "Corrected legacy");
        var proseOnly = save(session, 8, revision(open(session, 8)), Map.of("values.text", prose));
        assertThat(proseOnly.getStatus()).isEqualTo(303);
        assertThat(text(8)).isEqualTo(prose);

        var newBroken = save(session, 8, revision(open(session, 8)), Map.of("values.text", prose + " <IF:" + A + ">nested"));
        assertThat(newBroken.getStatus()).isEqualTo(422);
        assertThat(text(8)).isEqualTo(prose);
    }

    @Test
    void twoEditorConflictNeverOverwritesSilently() throws Exception {
        var first = chief("catalog-chief-first");
        var second = chief("catalog-chief-second");
        String revision = revision(open(first, 7));
        assertThat(revision(open(second, 7))).isEqualTo(revision);
        int audits = reviewerAudit(spell(7)).size();

        assertThat(save(first, 7, revision, Map.of("values.duration", "First wins")).getStatus()).isEqualTo(303);
        var stale = save(second, 7, revision, Map.of("values.duration", "Second draft kept"));
        assertThat(stale.getStatus()).isEqualTo(412);
        assertThat(stale.getContentAsString()).contains("Second draft kept");
        assertThat(spells.findById(spell(7)).orElseThrow().getDuration()).isEqualTo("First wins");
        assertThat(reviewerAudit(spell(7))).hasSize(audits + 1);
    }

    @Test
    void submitIsDeniedWhenEffectiveGrantsNoLongerCoverTheRecord() throws Exception {
        var both = scoped("catalog-a-b-lost", A, B);
        String revision = revision(open(both, 5));
        grantBrowserPermissions(resourceId(SUITE, 1));
        var lost = save(both, 5, revision, Map.of("values.text", "Draft after losing B"));
        assertThat(lost.getStatus()).isEqualTo(404);
        assertThat(lost.getContentAsString()).doesNotContain("Draft after losing B").doesNotContain("Plain draft.");
        assertThat(text(5)).isEqualTo("Plain draft.");
    }

    @Test
    void failedWritesRollBackWithoutAudit() throws Exception {
        var session = chief("catalog-chief-rollback");
        String revision = revision(open(session, 3));
        String current = text(3);
        int audits = reviewerAudit(spell(3)).size();
        var rejected = save(session, 3, revision, Map.of("values.text", "Never committed",
                "values.axiom", "x".repeat(40)));
        assertThat(rejected.getStatus()).isEqualTo(422);
        assertThat(text(3)).isEqualTo(current);
        assertThat(reviewerAudit(spell(3))).hasSize(audits);
        assertThat(revision(open(session, 3))).isEqualTo(revision);
    }

    private MockHttpServletResponse open(MockHttpSession session, int slot) throws Exception {
        var response = mvc.perform(get(path(slot)).session(session)).andReturn().getResponse();
        assertThat(response.getStatus()).as("open slot %s", slot).isEqualTo(200);
        return response;
    }

    private MockHttpServletResponse save(MockHttpSession session, int slot, String revision, Map<String, String> values)
            throws Exception {
        MockHttpServletRequestBuilder request = post(path(slot)).session(session).with(csrf()).param("revision", revision);
        values.forEach(request::param);
        return mvc.perform(request).andReturn().getResponse();
    }

    private static String revision(MockHttpServletResponse page) throws Exception {
        var matcher = REVISION.matcher(page.getContentAsString());
        assertThat(matcher.find()).as("revision field").isTrue();
        return matcher.group(1);
    }

    private String text(int slot) {
        return transactions.execute(tx -> spells.findById(spell(slot)).orElseThrow().getRawText());
    }

    private List<Map<String, Object>> reviewerAudit(UUID target) throws SQLException {
        try (var connection = dataSource.getConnection()) {
            try (var statement = connection.createStatement()) {
                statement.execute("set role torg_editorial_audit_reviewer");
            }
            try (var query = connection.prepareStatement(
                    "select * from torg_editorial_audit_review where target_id = ? order by resulting_revision")) {
                query.setObject(1, target);
                var rows = new ArrayList<Map<String, Object>>();
                try (var result = query.executeQuery()) {
                    while (result.next()) {
                        var row = new java.util.LinkedHashMap<String, Object>();
                        for (int i = 1; i <= result.getMetaData().getColumnCount(); i++) {
                            String column = result.getMetaData().getColumnName(i);
                            row.put(column, "occurred_at".equals(column)
                                    ? result.getTimestamp(i).toInstant() : result.getObject(i));
                        }
                        rows.add(row);
                    }
                }
                return rows;
            } finally {
                try (var statement = connection.createStatement()) {
                    statement.execute("reset role");
                }
            }
        }
    }
}
