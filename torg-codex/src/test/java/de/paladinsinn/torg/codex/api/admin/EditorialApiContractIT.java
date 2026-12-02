package de.paladinsinn.torg.codex.api.admin;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.SimpleRequest;
import com.atlassian.oai.validator.model.SimpleResponse;
import de.paladinsinn.torg.codex.web.admin.EditorialTestSupport;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.json.JsonWriter;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.AFTER_TEST_CLASS;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.BEFORE_TEST_CLASS;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Validates the admin API operations against the editorial OpenAPI contract. T016: authorized search before
 * paging, full source with strong revision ETags, field descriptors, {@code If-Match} semantics and
 * non-rendering, non-persisting draft validation. T026: creation with {@code Location} and ETag,
 * operation-specific descriptors, paged assignment choices and browser/API agreement on uniqueness, invalid
 * assignments and authority outcomes. T032: typed relationship descriptors and lookups that offer only eligible
 * targets, UUID membership deltas with the same checks on direct updates, and multi-record moves that change
 * nothing unless every touched record is current and in scope.
 */
@Sql(scripts = {"/sql/editorial-suite-api.sql", "/sql/editorial-fixture-keys.sql",
        "/sql/editorial-catalog-seed.sql", "/sql/editorial-resource-seed.sql"}, executionPhase = BEFORE_TEST_CLASS)
@Sql(scripts = {"/sql/editorial-suite-api.sql", "/sql/editorial-fixture-keys.sql",
        "/sql/editorial-created-cleanup.sql", "/sql/editorial-resource-cleanup.sql",
        "/sql/editorial-catalog-cleanup.sql"}, executionPhase = AFTER_TEST_CLASS)
@lombok.RequiredArgsConstructor(onConstructor_ = @Autowired)
class EditorialApiContractIT extends EditorialTestSupport {
    static final Path SPECIFICATION = Path.of("..", "specs", "010-admin-catalog-editor", "contracts",
            "admin-catalog.openapi.yaml").toAbsolutePath().normalize();
    private static final String SUITE = "api";
    private static final String A = SUITE + "-a";
    private static final String B = SUITE + "-b";
    private static final String SPELLS = "/api/admin/catalog/spells";
    private static OpenApiInteractionValidator validator;

    private final WebApplicationContext context;
    private MockMvc mvc;

    @BeforeAll
    static void contract() throws Exception {
        assertThat(new OpenAPIV3Parser().readLocation(SPECIFICATION.toUri().toString(), null, null).getMessages())
                .isEmpty();
        validator = OpenApiInteractionValidator.createForInlineApiSpecification(Files.readString(SPECIFICATION)).build();
    }

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static UUID spell(int slot) {
        return fixtureId(SUITE, slot);
    }

    private static String chief() {
        return accessToken("api-chief", List.of(CHIEF), null);
    }

    private static String scoped(String subject, List<String> codexIds) {
        var roles = codexIds.stream().map(EditorialTestSupport::editorRole).toList();
        var permissions = codexIds.stream()
                .map(id -> permission(resourceId(SUITE, id.equals(A) ? 1 : 2), READ, WRITE)).toList();
        return accessToken(subject, roles, permissions);
    }

    private static String aOnly() {
        return scoped("api-a-only", List.of(A));
    }

    private static String aAndB() {
        return scoped("api-a-b", List.of(A, B));
    }

    @Test
    void searchAuthorizesBeforePagingAndReturnsNoSource() throws Exception {
        var page = exchange("GET", SPELLS, Map.of("q", "Editorial spell", "limit", "2"), chief(), null, null);
        assertThat(page.getStatus()).isEqualTo(200);
        assertThat(page.getContentType()).isEqualTo(MEDIA_TYPE);
        assertThat(names(page)).containsExactly("Editorial spell 3", "Editorial spell 4");
        assertThat(((Number) json(page).get("nextOffset")).intValue()).isEqualTo(2);
        assertThat(page.getContentAsString()).doesNotContain("Plain draft").doesNotContain("<IF:");

        var scoped = exchange("GET", SPELLS, Map.of("q", "editorial spell", "limit", "1"), aOnly(), null, null);
        assertThat(scoped.getStatus()).isEqualTo(200);
        assertThat(names(scoped)).containsExactly("Editorial spell 4");
        assertThat(json(scoped)).doesNotContainKey("nextOffset");

        var both = exchange("GET", SPELLS, Map.of("q", "editorial spell"), aAndB(), null, null);
        assertThat(names(both)).containsExactly("Editorial spell 4", "Editorial spell 5", "Editorial spell 6",
                "Editorial spell 7");
    }

    @Test
    void detailReturnsCompleteSourceWithStrongRevisionOnlyWhenEveryPublicationIsInScope() throws Exception {
        var detail = exchange("GET", SPELLS + "/" + spell(6), Map.of(), aAndB(), null, null);
        assertThat(detail.getStatus()).isEqualTo(200);
        assertThat(detail.getHeader("ETag")).matches("\"[^\"]+\"");
        assertThat(detail.getHeader("Cache-Control")).contains("no-store");
        assertThat(values(detail)).containsEntry("text",
                "Draft. <IF:" + B + ">Owned passage.</IF><IF:!" + B + ">Alternative.</IF>");
        assertThat(values(detail).get("publications")).asInstanceOf(InstanceOfAssertFactories.LIST)
                .containsExactlyInAnyOrder(A, B);

        var hidden = exchange("GET", SPELLS + "/" + spell(6), Map.of(), aOnly(), null, null);
        var missing = exchange("GET", SPELLS + "/" + UUID.randomUUID(), Map.of(), aOnly(), null, null);
        assertThat(hidden.getStatus()).isEqualTo(404);
        assertThat(hidden.getContentAsString()).isEqualTo(missing.getContentAsString()).doesNotContain("Draft");
        assertThat(exchange("GET", SPELLS + "/" + spell(7), Map.of(), aOnly(), null, null).getStatus()).isEqualTo(404);
        assertThat(exchange("GET", SPELLS + "/" + spell(4), Map.of(), aOnly(), null, null).getStatus()).isEqualTo(200);
        assertThat(exchange("GET", SPELLS + "/" + spell(8), Map.of(), chief(), null, null).getStatus()).isEqualTo(200);
    }

    @Test
    @SuppressWarnings("unchecked")
    void fieldDescriptorsExposeTheEditableSpellShape() throws Exception {
        var fields = exchange("GET", SPELLS + "/fields", Map.of("record", spell(4).toString()), aOnly(), null, null);
        assertThat(fields.getStatus()).isEqualTo(200);
        Map<String, Map<String, Object>> byKey = new LinkedHashMap<>();
        JsonParserFactory.getJsonParser().parseList(fields.getContentAsString())
                .forEach(field -> byKey.put((String) ((Map<?, ?>) field).get("key"), (Map<String, Object>) field));
        assertThat(byKey).containsKeys("name", "publications", "text", "castingTime", "dn", "requiredSkills");
        assertThat(byKey.get("text")).containsEntry("kind", "markdown").containsEntry("mutable", true);
        assertThat(byKey.get("name")).containsEntry("mutable", true);
        assertThat(exchange("GET", SPELLS + "/fields", Map.of("record", spell(6).toString()), aOnly(), null, null)
                .getStatus()).isEqualTo(404);
    }

    @Test
    void updateRequiresTheCurrentStrongRevision() throws Exception {
        String path = SPELLS + "/" + spell(5);
        String change = "{\"values\":{\"castingTime\":\"1 round\"}}";
        var read = exchange("GET", path, Map.of(), aAndB(), null, null);
        String etag = read.getHeader("ETag");

        assertThat(exchange("PATCH", path, Map.of(), aAndB(), change, null).getStatus()).isEqualTo(428);
        assertThat(exchange("PATCH", path, Map.of(), aAndB(), change, "\"999\"").getStatus()).isEqualTo(412);
        assertThat(exchange("PATCH", path, Map.of(), aAndB(), change, "*").getStatus()).isEqualTo(412);
        assertThat(exchange("PATCH", path, Map.of(), aAndB(), change, "W/" + etag).getStatus()).isEqualTo(412);

        var updated = exchange("PATCH", path, Map.of(), aAndB(), change, etag);
        assertThat(updated.getStatus()).isEqualTo(200);
        assertThat(updated.getHeader("ETag")).isNotEqualTo(etag).matches("\"[^\"]+\"");
        assertThat(values(updated)).containsEntry("castingTime", "1 round").containsEntry("text", "Plain draft.");

        var stale = exchange("PATCH", path, Map.of(), aAndB(), "{\"values\":{\"castingTime\":\"2 rounds\"}}", etag);
        assertThat(stale.getStatus()).isEqualTo(412);
        assertThat(values(exchange("GET", path, Map.of(), aAndB(), null, null))).containsEntry("castingTime", "1 round");

        var invalid = exchange("PATCH", path, Map.of(), aAndB(), "{\"values\":{\"unknown\":\"x\",\"publications\":[]}}",
                updated.getHeader("ETag"));
        assertThat(invalid.getStatus()).isEqualTo(422);
        assertThat(invalid.getContentAsString()).contains("\"unknown\"").contains("\"publications\"");
        assertThat(exchange("PATCH", SPELLS + "/" + spell(6), Map.of(), aOnly(), change, etag).getStatus()).isEqualTo(404);
    }

    @Test
    void draftValidationAcceptsWithoutRenderingOrPersistingAndRejectsSafely() throws Exception {
        String path = SPELLS + "/" + spell(4);
        var before = exchange("GET", path, Map.of(), aOnly(), null, null);
        String drafts = SPELLS + "/drafts";

        var valid = exchange("POST", drafts, Map.of(), aOnly(), draft(spell(4), "## Heading\n\n**Bold** <IF:" + A
                + ">Owner text.</IF>"), null);
        assertThat(valid.getStatus()).isEqualTo(200);
        assertThat(valid.getContentAsString()).isEqualTo("{\"valid\":true}");

        String secret = "Confidential draft words";
        var malformed = exchange("POST", drafts, Map.of(), aOnly(), draft(spell(4), secret + " <IF:" + A + ">open"), null);
        assertThat(malformed.getStatus()).isEqualTo(422);
        assertThat(malformed.getContentAsString()).contains("\"text\"").doesNotContain(secret).doesNotContain("<");

        var unknown = exchange("POST", drafts, Map.of(), aOnly(), draft(spell(4), "<IF:api-unknown>x</IF>"), null);
        assertThat(unknown.getStatus()).isEqualTo(422);
        var unresolved = exchange("POST", drafts, Map.of(), aOnly(), draft(spell(4), "See <spell:no-such-spell>."), null);
        assertThat(unresolved.getStatus()).isEqualTo(422);
        var linked = exchange("POST", drafts, Map.of(), aOnly(), draft(spell(4), "See <spell:editorial-spell-7>."), null);
        assertThat(linked.getStatus()).isEqualTo(200);

        var foreign = exchange("POST", drafts, Map.of(), aOnly(), draft(spell(4), "<IF:" + B + ">x</IF>"), null);
        assertThat(foreign.getStatus()).isEqualTo(403);
        assertThat(exchange("POST", drafts, Map.of(), aOnly(), draft(spell(6), "x"), null).getStatus()).isEqualTo(404);

        var scenario = exchange("POST", drafts, Map.of(), aOnly(),
                "{\"record\":\"" + spell(4) + "\",\"change\":{\"values\":{\"text\":\"x\"}},\"scenario\":[\"" + B + "\"]}",
                null);
        assertThat(scenario.getStatus()).isEqualTo(422);

        var after = exchange("GET", path, Map.of(), aOnly(), null, null);
        assertThat(after.getHeader("ETag")).isEqualTo(before.getHeader("ETag"));
        assertThat(after.getContentAsString()).isEqualTo(before.getContentAsString());
    }

    @Test
    void responsesUseOnlyTheNegotiatedVendorMediaType() throws Exception {
        var json = mvc.perform(request(HttpMethod.GET, SPELLS)
                .header("Authorization", "Bearer " + chief()).accept("application/json")).andReturn().getResponse();
        assertThat(json.getStatus()).isEqualTo(406);
        var vendor = exchange("GET", SPELLS, Map.of(), chief(), null, null);
        assertThat(vendor.getContentType()).isEqualTo(MEDIA_TYPE);
    }

    @Test
    void creationReturnsLocationAndStrongRevision() throws Exception {
        var created = exchange("POST", SPELLS, Map.of(), aOnly(),
                "{\"values\":{\"name\":\"api Created spell\",\"publications\":[\"" + A + "\"],\"text\":\"Created.\","
                        + "\"dn\":{\"level\":\"hard\",\"text\":\"Mind\"},\"requiredSkills\":[{\"skill\":\"alteration\","
                        + "\"value\":2}]}}", null);
        assertThat(created.getStatus()).as(created.getContentAsString()).isEqualTo(201);
        assertThat(created.getHeader("ETag")).isEqualTo("\"0\"");
        assertThat(created.getHeader("Cache-Control")).contains("no-store");
        String location = created.getHeader("Location");
        @SuppressWarnings("unchecked")
        String id = (String) ((Map<String, Object>) json(created).get("record")).get("id");
        assertThat(location).isEqualTo(SPELLS + "/" + id);
        var read = exchange("GET", location, Map.of(), aOnly(), null, null);
        assertThat(read.getStatus()).isEqualTo(200);
        assertThat(read.getHeader("ETag")).isEqualTo("\"0\"");
        assertThat(values(read)).containsEntry("name", "api Created spell").containsEntry("text", "Created.")
                .containsEntry("publications", List.of(A));
        assertThat(values(read).get("dn")).isEqualTo(Map.of("level", "hard", "text", "Mind"));

        var updated = exchange("PATCH", location, Map.of(), aOnly(), "{\"values\":{\"name\":\"api Renamed spell\"}}",
                "\"0\"");
        assertThat(updated.getStatus()).isEqualTo(200);
        assertThat(updated.getHeader("ETag")).isEqualTo("\"1\"");
    }

    @Test
    @SuppressWarnings("unchecked")
    void fieldDescriptorsDependOnOperationAndAuthority() throws Exception {
        var create = fields("/api/admin/catalog/publications/fields", Map.of(), chief());
        assertThat(create.get("codexId")).containsEntry("mutable", true).containsEntry("required", true);
        assertThat(create.get("primaryProductId")).containsEntry("mutable", true).containsEntry("kind", "integer");
        assertThat(create.get("productIds")).containsEntry("repeated", true);

        var scopedUpdate = fields("/api/admin/catalog/publications/fields",
                Map.of("record", fixtureId(SUITE, 1).toString()), aOnly());
        assertThat(scopedUpdate.get("codexId")).containsEntry("mutable", false);
        assertThat(scopedUpdate.get("primaryProductId")).containsEntry("mutable", false);
        assertThat(scopedUpdate.get("name")).containsEntry("mutable", true);
        var chiefUpdate = fields("/api/admin/catalog/publications/fields",
                Map.of("record", fixtureId(SUITE, 1).toString()), chief());
        assertThat(chiefUpdate.get("codexId")).containsEntry("mutable", false);
        assertThat(chiefUpdate.get("primaryProductId")).containsEntry("mutable", true);
        assertThat(exchange("GET", "/api/admin/catalog/publications/fields", Map.of(), aOnly(), null, null).getStatus())
                .isEqualTo(403);

        var spellCreate = fields(SPELLS + "/fields", Map.of(), aOnly());
        assertThat(spellCreate.get("publications")).containsEntry("mutable", true).containsEntry("required", true)
                .containsEntry("targetArea", "publications").containsEntry("repeated", true);
        var cosmCreate = fields("/api/admin/catalog/cosms/fields", Map.of(), chief());
        assertThat(cosmCreate.get("slug")).containsEntry("mutable", true);
        assertThat((List<Map<String, Object>>) cosmCreate.get("axioms").get("children")).extracting(c -> c.get("key"))
                .containsExactly("axiom", "value");
        var threat = fields("/api/admin/catalog/threats/fields", Map.of(), chief());
        assertThat(threat.get("specialAbilities")).containsEntry("kind", "record").containsEntry("repeated", true);
        assertThat(threat.get("equipment")).containsEntry("kind", "text").containsEntry("repeated", true);
        assertThat(fields("/api/admin/catalog/spell-lists/fields", Map.of(), chief()).get("unlockingPerks"))
                .containsEntry("mutable", true).containsEntry("relationship", true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void relationshipLookupsOfferOnlyEligibleTypedTargets() throws Exception {
        String lists = "/api/admin/catalog/spell-lists";
        var listFields = fields(lists + "/fields", Map.of("record", fixtureId(SUITE, 11).toString()), aOnly());
        assertThat(listFields.get("spells")).containsEntry("kind", "reference").containsEntry("repeated", true)
                .containsEntry("mutable", true).containsEntry("relationship", true).containsEntry("targetArea", "spells");
        assertThat(listFields.get("unlockingPerks")).containsEntry("targetArea", "perks");
        assertThat(listFields.get("name")).containsEntry("relationship", false);
        assertThat(fields("/api/admin/catalog/groups/fields", Map.of(), chief()).get("perks"))
                .containsEntry("relationship", true).containsEntry("targetArea", "perks");
        assertThat(fields("/api/admin/catalog/miracle-lists/fields", Map.of(), chief()).get("miracles"))
                .containsEntry("targetArea", "miracles");
        assertThat(fields("/api/admin/catalog/power-lists/fields", Map.of(), chief()).get("powers"))
                .containsEntry("targetArea", "powers");

        UUID list = createdId(exchange("POST", lists, Map.of(), chief(), "{\"values\":{\"name\":\"api Lookup list\","
                + "\"publications\":[\"" + A + "\"]}," + delta("spells", List.of(spell(4)), List.of()).substring(1), null));
        var record = values(exchange("GET", lists + "/" + list, Map.of(), chief(), null, null));
        assertThat((List<Map<String, Object>>) record.get("spells")).containsExactly(
                Map.of("id", spell(4).toString(), "name", "Editorial spell 4"));

        Map<String, String> spells = Map.of("purpose", "relationship", "field", "spells", "record", list.toString(),
                "q", "Editorial spell");
        var both = exchange("GET", lists + "/choices", spells, aAndB(), null, null);
        assertThat(both.getStatus()).isEqualTo(200);
        assertThat(names(both)).containsExactly("Editorial spell 5", "Editorial spell 6", "Editorial spell 7");
        assertThat((List<Map<String, Object>>) json(both).get("items")).extracting(item -> item.get("area"))
                .containsOnly("spells");
        assertThat(names(exchange("GET", lists + "/choices", spells, aOnly(), null, null))).isEmpty();
        var paged = exchange("GET", lists + "/choices", Map.of("purpose", "relationship", "field", "spells",
                "q", "Editorial spell", "limit", "2", "offset", "1"), chief(), null, null);
        assertThat(names(paged)).containsExactly("Editorial spell 4", "Editorial spell 5");
        assertThat(((Number) json(paged).get("nextOffset")).intValue()).isEqualTo(3);
        assertThat(names(exchange("GET", lists + "/choices", Map.of("purpose", "relationship", "field", "unlockingPerks",
                "record", fixtureId(SUITE, 11).toString(), "q", "Editorial perk"), aOnly(), null, null)))
                .containsExactly("Editorial perk");

        String groups = "/api/admin/catalog/groups";
        String perks = "/api/admin/catalog/perks";
        createdId(exchange("POST", perks, Map.of(), chief(),
                "{\"values\":{\"name\":\"api Lookup perk\",\"publications\":[\"" + A + "\"]}}", null));
        UUID grouped = createdId(exchange("POST", perks, Map.of(), chief(),
                "{\"values\":{\"name\":\"api Lookup member\",\"publications\":[\"" + A + "\"]}}", null));
        UUID elsewhere = createdId(exchange("POST", perks, Map.of(), chief(),
                "{\"values\":{\"name\":\"api Lookup elsewhere\",\"publications\":[\"" + A + "\"]}}", null));
        UUID group = createdId(exchange("POST", groups, Map.of(), chief(), "{\"values\":{\"name\":\"api Lookup group\","
                + "\"publications\":[\"" + A + "\"]}," + delta("perks", List.of(grouped), List.of()).substring(1), null));
        createdId(exchange("POST", groups, Map.of(), chief(), "{\"values\":{\"name\":\"api Lookup B group\","
                + "\"publications\":[\"" + B + "\"]}," + delta("perks", List.of(elsewhere), List.of()).substring(1), null));
        Map<String, String> candidates = Map.of("purpose", "relationship", "field", "perks", "record", group.toString(),
                "q", "api Lookup");
        assertThat(names(exchange("GET", groups + "/choices", candidates, aOnly(), null, null)))
                .containsExactly("api Lookup perk");
        assertThat(names(exchange("GET", groups + "/choices", candidates, aAndB(), null, null)))
                .containsExactly("api Lookup elsewhere", "api Lookup perk");
        assertThat(exchange("GET", lists + "/choices", Map.of("purpose", "relationship", "field", "perks"), chief(),
                null, null).getStatus()).isEqualTo(422);
        assertThat(exchange("GET", lists + "/choices", Map.of("purpose", "relationship", "field", "spells",
                "record", fixtureId(SUITE, 13).toString()), chief(), null, null).getStatus()).isEqualTo(404);
        assertThat(exchange("GET", lists + "/choices", Map.of("purpose", "relationship", "field", "spells",
                "record", list.toString()), aAndB(), null, null).getContentAsString()).doesNotContain("Plain draft")
                .doesNotContain("<IF:");
    }

    @Test
    @SuppressWarnings("unchecked")
    void relationshipDeltasEnforceTheLookupRulesOnDirectUpdates() throws Exception {
        String list = "/api/admin/catalog/spell-lists/" + fixtureId(SUITE, 11);
        var before = exchange("GET", list, Map.of(), aOnly(), null, null);
        String etag = before.getHeader("ETag");

        var outOfScope = exchange("PATCH", list, Map.of(), aOnly(), delta("spells", List.of(spell(6)), List.of()), etag);
        var missing = exchange("PATCH", list, Map.of(), aOnly(), delta("spells", List.of(UUID.randomUUID()), List.of()),
                etag);
        var wrongCategory = exchange("PATCH", list, Map.of(), aOnly(),
                delta("spells", List.of(fixtureId(SUITE, 12)), List.of()), etag);
        for (var rejected : List.of(outOfScope, missing, wrongCategory)) {
            assertThat(rejected.getStatus()).isEqualTo(422);
            assertThat(rejected.getContentAsString()).doesNotContain("Editorial spell 6").doesNotContain("miracle")
                    .doesNotContain("Draft");
        }
        assertThat(json(outOfScope).get("issues")).isEqualTo(json(missing).get("issues"))
                .isEqualTo(json(wrongCategory).get("issues"));
        assertThat(exchange("PATCH", list, Map.of(), aOnly(), delta("spells", List.of(spell(4)), List.of()), etag)
                .getContentAsString()).contains("\"duplicate\"");
        assertThat(exchange("PATCH", list, Map.of(), aAndB(), delta("spells", List.of(), List.of(spell(7))), etag)
                .getContentAsString()).contains("\"not-member\"");
        assertThat(exchange("PATCH", list, Map.of(), aOnly(), delta("members", List.of(spell(7)), List.of()), etag)
                .getStatus()).isEqualTo(422);
        assertThat(exchange("PATCH", list, Map.of(), aOnly(), "{\"values\":{\"spells\":[\"" + spell(7) + "\"]}}", etag)
                .getStatus()).isEqualTo(422);
        assertThat(exchange("PATCH", list, Map.of(), aOnly(), "{\"relationships\":{\"spells\":{\"add\":[\"" + spell(4)
                + "\",\"" + spell(4) + "\"]}}}", etag).getStatus()).isEqualTo(422);
        assertThat(exchange("POST", "/api/admin/catalog/spell-lists/drafts", Map.of(), aOnly(), "{\"record\":\""
                + fixtureId(SUITE, 11) + "\",\"change\":" + delta("spells", List.of(spell(6)), List.of()) + "}", null)
                .getStatus()).isEqualTo(422);
        var after = exchange("GET", list, Map.of(), aOnly(), null, null);
        assertThat(after.getHeader("ETag")).isEqualTo(etag);
        assertThat(after.getContentAsString()).isEqualTo(before.getContentAsString());

        var added = exchange("PATCH", list, Map.of(), aAndB(), delta("spells", List.of(spell(5)), List.of()),
                exchange("GET", list, Map.of(), aAndB(), null, null).getHeader("ETag"));
        assertThat(added.getStatus()).isEqualTo(200);
        assertThat((List<Map<String, Object>>) values(added).get("spells")).extracting(item -> item.get("id"))
                .containsExactly(spell(4).toString(), spell(5).toString());

        var scoped = exchange("GET", list, Map.of(), aOnly(), null, null);
        assertThat((List<Map<String, Object>>) values(scoped).get("spells")).extracting(item -> item.get("id"))
                .containsExactly(spell(4).toString());
        assertThat(scoped.getContentAsString()).doesNotContain(spell(5).toString()).doesNotContain("Editorial spell 5");
        var unrelated = exchange("PATCH", list, Map.of(), aOnly(), "{\"values\":{\"notes\":\"Edited.\"}}",
                scoped.getHeader("ETag"));
        assertThat(unrelated.getStatus()).isEqualTo(200);
        assertThat((List<Map<String, Object>>) values(exchange("GET", list, Map.of(), chief(), null, null)).get("spells"))
                .extracting(item -> item.get("id")).containsExactly(spell(4).toString(), spell(5).toString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aMultiRecordConflictAdvancesNoRevisionAndAppliesNoPartialMembership() throws Exception {
        String groups = "/api/admin/catalog/groups";
        String perks = "/api/admin/catalog/perks";
        UUID target = createdId(exchange("POST", groups, Map.of(), chief(),
                "{\"values\":{\"name\":\"api Target group\",\"publications\":[\"" + A + "\"]}}", null));
        UUID hidden = createdId(exchange("POST", groups, Map.of(), chief(),
                "{\"values\":{\"name\":\"api B group\",\"publications\":[\"" + B + "\"]}}", null));
        UUID moved = createdId(exchange("POST", perks, Map.of(), chief(),
                "{\"values\":{\"name\":\"api Moved perk\",\"publications\":[\"" + A + "\"]}}", null));
        assertThat(exchange("PATCH", groups + "/" + hidden, Map.of(), chief(), delta("perks", List.of(moved), List.of()),
                "\"0\"").getStatus()).isEqualTo(200);
        UUID member = fixtureId(SUITE, 10);
        UUID source = fixtureId(SUITE, 9);
        List<String> paths = List.of(groups + "/" + target, groups + "/" + hidden, groups + "/" + source,
                perks + "/" + moved, perks + "/" + member);
        List<String> etags = etags(paths);

        String move = delta("perks", List.of(member, moved), List.of());
        var partial = exchange("PATCH", paths.getFirst(), Map.of(), aOnly(), move, etags.getFirst());
        assertThat(partial.getStatus()).isEqualTo(422);
        assertThat(partial.getContentAsString()).doesNotContain("api B group");
        assertThat(etags(paths)).isEqualTo(etags);

        var renamed = exchange("PATCH", paths.getFirst(), Map.of(), chief(), "{\"values\":{\"text\":\"Target.\"}}",
                etags.getFirst());
        assertThat(renamed.getStatus()).isEqualTo(200);
        assertThat(exchange("PATCH", paths.getFirst(), Map.of(), chief(), move, etags.getFirst()).getStatus())
                .isEqualTo(412);
        assertThat(etags(paths).subList(1, paths.size())).isEqualTo(etags.subList(1, etags.size()));
        assertThat((List<Map<String, Object>>) values(exchange("GET", paths.get(2), Map.of(), chief(), null, null))
                .get("perks")).extracting(item -> item.get("id")).contains(member.toString());

        var both = exchange("PATCH", paths.getFirst(), Map.of(), aAndB(), move, renamed.getHeader("ETag"));
        assertThat(both.getStatus()).as(both.getContentAsString()).isEqualTo(200);
        assertThat((List<Map<String, Object>>) values(both).get("perks")).extracting(item -> item.get("id"))
                .containsExactlyInAnyOrder(member.toString(), moved.toString());
        List<String> advanced = etags(paths);
        for (int i = 1; i < paths.size(); i++) {
            assertThat(revision(advanced.get(i))).as(paths.get(i)).isEqualTo(revision(etags.get(i)) + 1);
        }
        assertThat((List<Map<String, Object>>) values(exchange("GET", paths.get(1), Map.of(), chief(), null, null))
                .get("perks")).isEmpty();
    }

    private List<String> etags(List<String> paths) throws Exception {
        List<String> etags = new java.util.ArrayList<>();
        for (String path : paths) {
            etags.add(exchange("GET", path, Map.of(), chief(), null, null).getHeader("ETag"));
        }
        return etags;
    }

    private static long revision(String etag) {
        return Long.parseLong(etag.replace("\"", ""));
    }

    @SuppressWarnings("unchecked")
    private static UUID createdId(MockHttpServletResponse created) throws Exception {
        assertThat(created.getStatus()).as(created.getContentAsString()).isEqualTo(201);
        return UUID.fromString((String) ((Map<String, Object>) json(created).get("record")).get("id"));
    }

    private static String delta(String field, List<UUID> add, List<UUID> remove) {
        return "{\"relationships\":{\"" + field + "\":{\"add\":" + JsonWriter.standard().writeToString(
                add.stream().map(UUID::toString).toList()) + ",\"remove\":" + JsonWriter.standard().writeToString(
                remove.stream().map(UUID::toString).toList()) + "}}}";
    }

    @Test
    @SuppressWarnings("unchecked")
    void assignmentChoicesArePagedAndLimitedToTheEditorialScope() throws Exception {
        var scoped = exchange("GET", SPELLS + "/choices", Map.of("purpose", "assignment"), aOnly(), null, null);
        assertThat(scoped.getStatus()).isEqualTo(200);
        var items = (List<Map<String, Object>>) json(scoped).get("items");
        assertThat(items).extracting(item -> item.get("markupKey")).containsExactly(A);
        assertThat(items.getFirst()).containsEntry("area", "publications")
                .containsEntry("id", fixtureId(SUITE, 1).toString()).containsEntry("name", "Editorial 1");

        var first = exchange("GET", SPELLS + "/choices", Map.of("purpose", "assignment", "q", "editorial 1",
                "limit", "1"), aAndB(), null, null);
        assertThat(((List<Map<String, Object>>) json(first).get("items"))).extracting(item -> item.get("markupKey"))
                .containsExactly(A);
        var chiefPage = exchange("GET", SPELLS + "/choices", Map.of("purpose", "assignment", "q", "Editorial",
                "limit", "1"), chief(), null, null);
        assertThat(((Number) json(chiefPage).get("nextOffset")).intValue()).isEqualTo(1);
        var second = exchange("GET", SPELLS + "/choices", Map.of("purpose", "assignment", "q", "Editorial",
                "limit", "1", "offset", "1"), chief(), null, null);
        assertThat(((List<Map<String, Object>>) json(second).get("items"))).extracting(item -> item.get("markupKey"))
                .containsExactly(B);
        assertThat(json(second)).doesNotContainKey("nextOffset");
        assertThat(scoped.getContentAsString()).doesNotContain("Plain draft").doesNotContain("<IF:");
    }

    @Test
    void browserAndApiAgreeOnUniquenessAssignmentsAndAuthority() throws Exception {
        var session = browserLogin(mvc, "api-browser-chief", List.of(CHIEF));
        var scopedSession = browserLogin(mvc, "api-browser-a-only", List.of(editorRole(A)));
        grantBrowserPermissions(resourceId(SUITE, 1));
        String publications = "/api/admin/catalog/publications";

        var created = exchange("POST", publications, Map.of(), chief(),
                "{\"values\":{\"codexId\":\"api-unique\",\"name\":\"api Unique\"}}", null);
        assertThat(created.getStatus()).isEqualTo(201);
        var apiDuplicate = exchange("POST", publications, Map.of(), chief(),
                "{\"values\":{\"codexId\":\"api-unique\",\"name\":\"api Second\"}}", null);
        assertThat(apiDuplicate.getStatus()).isEqualTo(409);
        assertThat(apiDuplicate.getContentAsString()).contains("\"codexId\"");
        assertThat(browserCreate(session, "publications", "values.codexId", "api-unique", "values.name", "api Third")
                .getStatus()).isEqualTo(409);

        var apiUnknown = exchange("POST", SPELLS, Map.of(), chief(),
                "{\"values\":{\"name\":\"api Unknown\",\"publications\":[\"api-missing\"]}}", null);
        assertThat(apiUnknown.getStatus()).isEqualTo(422);
        assertThat(apiUnknown.getContentAsString()).contains("\"publications\"");
        assertThat(browserCreate(session, "spells", "values.name", "api Unknown", "values.publications", "api-missing")
                .getStatus()).isEqualTo(422);

        var apiForeign = exchange("POST", SPELLS, Map.of(), aOnly(),
                "{\"values\":{\"name\":\"api Foreign\",\"publications\":[\"" + A + "\",\"" + B + "\"]}}", null);
        assertThat(apiForeign.getStatus()).isEqualTo(403);
        assertThat(browserCreate(scopedSession, "spells", "values.name", "api Foreign", "values.publications", A,
                "values.publications", B).getStatus()).isEqualTo(403);

        assertThat(exchange("POST", publications, Map.of(), aOnly(),
                "{\"values\":{\"codexId\":\"api-by-editor\",\"name\":\"api By editor\"}}", null).getStatus())
                .isEqualTo(403);
        assertThat(browserCreate(scopedSession, "publications", "values.codexId", "api-by-editor",
                "values.name", "api By editor").getStatus()).isEqualTo(403);

        var apiDraft = exchange("POST", SPELLS + "/drafts", Map.of(), aOnly(),
                "{\"change\":{\"values\":{\"name\":\"api Draft\",\"publications\":[\"" + A + "\"]}}}", null);
        assertThat(apiDraft.getStatus()).isEqualTo(200);
        var searched = exchange("GET", SPELLS, Map.of("q", "api "), chief(), null, null);
        assertThat(names(searched)).doesNotContain("api Unknown", "api Foreign", "api Draft", "api By editor");
        assertThat(exchange("GET", publications, Map.of("q", "api "), chief(), null, null).getContentAsString())
                .contains("api Unique").doesNotContain("api Second").doesNotContain("api Third")
                .doesNotContain("api By editor");
    }

    private Map<String, Map<String, Object>> fields(String path, Map<String, String> query, String token)
            throws Exception {
        var response = exchange("GET", path, query, token, null, null);
        assertThat(response.getStatus()).as("fields %s", path).isEqualTo(200);
        Map<String, Map<String, Object>> byKey = new LinkedHashMap<>();
        JsonParserFactory.getJsonParser().parseList(response.getContentAsString()).forEach(field -> {
            @SuppressWarnings("unchecked")
            var map = (Map<String, Object>) field;
            byKey.put((String) map.get("key"), map);
        });
        return byKey;
    }

    private MockHttpServletResponse browserCreate(org.springframework.mock.web.MockHttpSession session, String area,
                                                  String... params) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/admin/catalog/" + area)
                .session(session).with(org.springframework.security.test.web.servlet.request
                        .SecurityMockMvcRequestPostProcessors.csrf());
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private static String draft(UUID record, String text) {
        return "{\"record\":\"" + record + "\",\"change\":{\"values\":{\"text\":"
                + JsonWriter.standard().writeToString(text) + "}}}";
    }

    private MockHttpServletResponse exchange(String method, String path, Map<String, String> query, String token,
                                             String body, String ifMatch) throws Exception {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method), path)
                .header("Authorization", "Bearer " + token).accept(MEDIA_TYPE);
        var contractRequest = new SimpleRequest.Builder(Request.Method.valueOf(method), path)
                .withHeader("Authorization", "Bearer " + token).withHeader("Accept", MEDIA_TYPE);
        query.forEach((key, value) -> {
            builder.queryParam(key, value);
            contractRequest.withQueryParam(key, value);
        });
        if (body != null) {
            builder.contentType(MEDIA_TYPE).content(body);
            contractRequest.withContentType(MEDIA_TYPE).withBody(body);
        }
        if (ifMatch != null) {
            builder.header("If-Match", ifMatch);
            contractRequest.withHeader("If-Match", ifMatch);
        }
        var response = mvc.perform(builder).andReturn().getResponse();
        var contractResponse = SimpleResponse.Builder.status(response.getStatus());
        if (response.getContentType() != null) {
            contractResponse.withContentType(response.getContentType());
        }
        if (!response.getContentAsString().isEmpty()) {
            contractResponse.withBody(response.getContentAsString());
        }
        response.getHeaderNames().forEach(name -> contractResponse.withHeader(name,
                response.getHeaders(name).toArray(String[]::new)));
        var report = validator.validateResponse(path, Request.Method.valueOf(method), contractResponse.build());
        assertThat(report.getMessages()).as("response of %s %s: %s", method, path, response.getContentAsString()).isEmpty();
        if (response.getStatus() < 400 || response.getStatus() == 404) {
            assertThat(validator.validateRequest(contractRequest.build()).getMessages())
                    .as("request %s %s", method, path).isEmpty();
        }
        return response;
    }

    private static Map<String, Object> json(MockHttpServletResponse response) throws Exception {
        return JsonParserFactory.getJsonParser().parseMap(response.getContentAsString());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> values(MockHttpServletResponse response) throws Exception {
        return (Map<String, Object>) json(response).get("values");
    }

    @SuppressWarnings("unchecked")
    private static List<String> names(MockHttpServletResponse response) throws Exception {
        return ((List<Map<String, Object>>) json(response).get("items")).stream()
                .map(item -> (String) item.get("name")).toList();
    }
}
