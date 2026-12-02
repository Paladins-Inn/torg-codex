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
 * assignments and authority outcomes.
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
                .containsEntry("mutable", false);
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
