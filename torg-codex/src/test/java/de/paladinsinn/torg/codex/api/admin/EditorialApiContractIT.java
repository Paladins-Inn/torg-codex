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
 * Validates the US1 admin API operations against the editorial OpenAPI contract (T016): authorized search
 * before paging, full source with strong revision ETags, field descriptors, {@code If-Match} semantics and
 * non-rendering, non-persisting draft validation.
 */
@Sql(scripts = {"/sql/editorial-suite-api.sql", "/sql/editorial-fixture-keys.sql",
        "/sql/editorial-catalog-seed.sql", "/sql/editorial-resource-seed.sql"}, executionPhase = BEFORE_TEST_CLASS)
@Sql(scripts = {"/sql/editorial-suite-api.sql", "/sql/editorial-fixture-keys.sql",
        "/sql/editorial-resource-cleanup.sql", "/sql/editorial-catalog-cleanup.sql"}, executionPhase = AFTER_TEST_CLASS)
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
        assertThat(byKey.get("name")).containsEntry("mutable", false);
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

        var invalid = exchange("PATCH", path, Map.of(), aAndB(), "{\"values\":{\"unknown\":\"x\",\"name\":\"Renamed\"}}",
                updated.getHeader("ETag"));
        assertThat(invalid.getStatus()).isEqualTo(422);
        assertThat(invalid.getContentAsString()).contains("\"unknown\"").contains("\"name\"");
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
