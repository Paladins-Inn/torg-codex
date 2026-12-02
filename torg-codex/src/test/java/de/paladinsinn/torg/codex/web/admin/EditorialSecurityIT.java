package de.paladinsinn.torg.codex.web.admin;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import de.paladinsinn.torg.codex.TestcontainersConfiguration;
import de.paladinsinn.torg.codex.application.port.out.EditorialPermissionsPort;
import de.paladinsinn.torg.codex.application.port.out.EditorialIdentityPort;
import de.paladinsinn.torg.codex.application.port.out.EditorialPublicationResources;
import de.paladinsinn.torg.codex.data.repository.editorial.EditorialIdentityRepository;
import de.paladinsinn.torg.codex.data.repository.PublicationRepository;
import de.paladinsinn.torg.codex.data.model.Publication;
import org.springframework.transaction.annotation.Transactional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WireMockTest
@Import({TestcontainersConfiguration.class, EditorialSecurityIT.Probe.class, AdminNotificationsFixture.class})
@SpringBootTest(properties = {
        "spring.liquibase.change-log=classpath:liquibase/catalog-schema-only.yaml",
        "spring.security.oauth2.client.registration.editorial.provider=keycloak",
        "spring.security.oauth2.client.registration.editorial.authorization-grant-type=authorization_code",
        "spring.security.oauth2.client.registration.editorial.client-id=browser",
        "spring.security.oauth2.client.registration.editorial.client-secret=fixture",
        "spring.security.oauth2.client.registration.editorial.redirect-uri={baseUrl}/admin/login/oauth2/code/editorial",
        "spring.security.oauth2.client.registration.editorial.scope[0]=openid",
        "spring.security.oauth2.client.registration.editorial-protection.provider=keycloak",
        "spring.security.oauth2.client.registration.editorial-protection.client-id=editor-api",
        "spring.security.oauth2.client.registration.editorial-protection.client-secret=fixture",
        "spring.security.oauth2.client.registration.editorial-protection.authorization-grant-type=client_credentials",
        "spring.security.oauth2.resourceserver.jwt.audiences=editor-api"})
@lombok.RequiredArgsConstructor(onConstructor_ = @Autowired)
class EditorialSecurityIT {
    static String issuer;
    static RSAKey key;
    private final WebApplicationContext context;
    MockMvc mvc;
    static final String API = "/api/admin/security-probe";
    static final String START = "/admin/oauth2/authorization/editorial";
    final String subject = java.util.UUID.randomUUID().toString();

    @org.springframework.boot.test.context.TestComponent
    @org.springframework.web.bind.annotation.RestController
    record Probe(EditorialPermissionsPort permissions) {
        @org.springframework.web.bind.annotation.GetMapping({"/admin/security-grants", "/api/admin/security-grants"})
        String grants() {
            return String.join(",", permissions.current(EditorialPermissionsPort.Operation.READ).publicationIds());
        }
    }

    private final EditorialIdentityPort identities;
    private final EditorialIdentityRepository accounts;
    private final PublicationRepository publications;
    private final EditorialPublicationResources mappings;
    private final AdminNotificationsFixture notificationFixture;
    private final org.springframework.transaction.support.TransactionTemplate transactions;

    @BeforeAll
    static void configure(WireMockRuntimeInfo wm) throws Exception {
        issuer = wm.getHttpBaseUrl() + "/realm";
        key = new RSAKeyGenerator(2048).keyID("test").generate();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry props) {
        props.add("spring.security.oauth2.client.provider.keycloak.issuer-uri", () -> issuer);
        props.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> issuer);
    }

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlEqualTo("/jwks"))
                .willReturn(okJson("{\"keys\":[" + key.toPublicJWK() + "]}")));
    }

    @Test
    void unauthenticatedSurfacesRemainDistinct() throws Exception {
        mvc.perform(get(API)).andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("Location"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(get("/admin/notifications/stream")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/login")).andExpect(status().isOk());
    }

    @Test
    void verifiesTokenUseAudienceExpiryAndExactRoles() throws Exception {
        for (String invalid : List.of(token("ID", "editor-api", "ROLE_CHIEF_EDITOR", 300, null),
                token("Bearer", "reader", "ROLE_CHIEF_EDITOR", 300, null),
                token("Bearer", "editor-api", "ROLE_CHIEF_EDITOR", -1, null))) {
            mvc.perform(get(API).header("Authorization", "Bearer " + invalid)).andExpect(status().isUnauthorized());
        }
        for (String role : List.of("ROLE_EDITOR_CHIEF", "ROLE_fixture-a", "chief_editor")) {
            mvc.perform(get(API).header("Authorization", "Bearer " + token("Bearer", "editor-api", role, 300, null)))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(API).header("Authorization", "Bearer " + token("Bearer", "editor-api", "ROLE_CHIEF_EDITOR", 300, null)))
                .andExpect(status().isNotFound()).andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());
    }

    @Test
    void oidcCallbackEstablishesOnlyAdminStateAndLogoutRequiresCsrf() throws Exception {
        var session = browserLogin("ROLE_CHIEF_EDITOR", 300);
        session.setAttribute("reader-sentinel","reader");
        mvc.perform(get(API).session(session)).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/security-probe").session(session)).andExpect(status().isNotFound());
        mvc.perform(post("/admin/logout").session(session)).andExpect(status().isForbidden());
        assertThat(session.getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
        mvc.perform(post("/admin/logout").session(session)
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isNoContent());
        assertThat(session.getAttribute("reader-sentinel")).isEqualTo("reader");
        mvc.perform(get("/admin/security-probe").session(session)).andExpect(status().is3xxRedirection());
    }

    @Test
    void notificationsUseTheAuthenticatedAdminSession() throws Exception {
        notificationFixture.assertAuthorizedNotifications(mvc, browserLogin("ROLE_CHIEF_EDITOR", 300));
    }

    @Test
    @Transactional
    void scopedOperationUsesResourceAndScopeOnBothSurfaces() throws Exception {
        var publication = new Publication();
        publication.setId(java.util.UUID.randomUUID());
        publication.setCodexId("security-a");
        publication.setName("Security A");
        publication.setPrimaryProductId(830007);
        publications.saveAndFlush(publication);
        mappings.register(publication.getId(), "registered-a");
        String role = "ROLE_EDITOR_security-a";
        var plain = token("Bearer","editor-api",role,300,null);
        mvc.perform(get(API).header("Authorization","Bearer " + plain)).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate",org.hamcrest.Matchers.containsString("ticket=\"fixture-ticket\"")));
        verify(postRequestedFor(urlEqualTo("/realm/authz/protection/permission")).withRequestBody(
                equalToJson("[{\"resource_id\":\"registered-a\",\"resource_scopes\":[\"publication:read\"]}]")));
        var session = browserLogin(role,300);
        mvc.perform(get("/admin/security-grants").session(session)).andExpect(content().string("security-a"));
        verify(1,postRequestedFor(urlEqualTo("/token")).withRequestBody(containing("permission=registered-a%23publication%3Aread")));
        var rpt = token("Bearer","editor-api",role,300,null, Map.of("permissions", List.of(
                Map.of("rsid","other-id","scopes",List.of("publication:read")),
                Map.of("rsid","registered-a","scopes",List.of("publication:write")))));
        mvc.perform(get("/api/admin/security-grants").header("Authorization","Bearer " + rpt))
                .andExpect(status().isOk()).andExpect(content().string(""));
        var readRpt = token("Bearer","editor-api",role,300,null, Map.of("permissions", List.of(
                Map.of("rsid","registered-a","scopes",List.of("publication:read")))));
        mvc.perform(get("/api/admin/security-grants").header("Authorization","Bearer " + readRpt))
                .andExpect(status().isOk()).andExpect(content().string("security-a"));
        stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/token")).atPriority(1)
                .willReturn(aResponse().withStatus(503)));
        mvc.perform(get("/admin/security-grants").session(session)).andExpect(status().isForbidden());
        mvc.perform(get(API).header("Authorization","Bearer " + plain)).andExpect(status().isServiceUnavailable());
    }

    @Test
    void closingAnAccountDeniesExistingCredentials() throws Exception {
        var session = browserLogin("ROLE_CHIEF_EDITOR",300);
        var id = identities.resolveActive(issuer, subject, null).orElseThrow();
        var closedAt = Instant.now();
        transactions.executeWithoutResult(tx -> accounts.close(id, closedAt, closedAt.plus(java.time.Duration.ofDays(1095))));
        mvc.perform(get("/admin/notifications/stream").session(session)).andExpect(status().isForbidden());
        mvc.perform(get(API).header("Authorization","Bearer " + token("Bearer","editor-api","ROLE_CHIEF_EDITOR",300,null)))
                .andExpect(status().isForbidden());
    }

    @Test void liveSessionActivityCannotRenewRoleSnapshot() throws Exception {
        var session = browserLogin("ROLE_CHIEF_EDITOR",4);
        mvc.perform(get("/admin/security-probe").session(session)).andExpect(status().isNotFound());
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(8)).until(() ->
                mvc.perform(get("/admin/security-probe").session(session)).andReturn().getResponse().getStatus() == 302);
        assertThat(session.getAttribute("EDITORIAL_SECURITY_CONTEXT")).isNull();
    }

    MockHttpSession browserLogin(String role, long lifetime) throws Exception {
        var start = mvc.perform(get(START)).andExpect(status().is3xxRedirection()).andReturn();
        var session = (MockHttpSession) start.getRequest().getSession(false);
        var query = UriComponentsBuilder.fromUriString(start.getResponse().getRedirectedUrl()).build().getQueryParams();
        var access = token("Bearer", "editor-api", role, 600, null);
        var id = token("ID", "browser", role, lifetime, query.getFirst("nonce"));
        stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/token"))
                .withRequestBody(containing("grant_type=authorization_code"))
                .willReturn(okJson("{\"access_token\":\"" + access + "\",\"token_type\":\"Bearer\",\"expires_in\":600,\"id_token\":\"" + id + "\"}")));
        mvc.perform(get("/admin/login/oauth2/code/editorial").session(session).param("code", "fixture-code")
                .param("state", org.springframework.web.util.UriUtils.decode(query.getFirst("state"), java.nio.charset.StandardCharsets.UTF_8)))
                .andExpect(status().is3xxRedirection());
        return session;
    }

    String token(String use, String audience, String role, long seconds, String nonce) throws Exception {
        return token(use,audience,role,seconds,nonce,null);
    }

    String token(String use, String audience, String role, long seconds, String nonce, Map<String,?> authorization) throws Exception {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(issuer).subject(subject).audience(audience)
                .issueTime(Date.from(now.minusSeconds(30))).expirationTime(Date.from(now.plusSeconds(seconds)))
                .claim("typ", use).claim("resource_access", Map.of("editor-api", Map.of("roles", List.of(role))));
        if (nonce != null) claims.claim("nonce", nonce);
        if (authorization != null) claims.claim("authorization",authorization);
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }
}
