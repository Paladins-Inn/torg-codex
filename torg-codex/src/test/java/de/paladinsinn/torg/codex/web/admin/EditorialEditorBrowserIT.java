package de.paladinsinn.torg.codex.web.admin;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.paladinsinn.torg.codex.data.repository.SpellRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.AFTER_TEST_CLASS;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.BEFORE_TEST_CLASS;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Real headless Chrome/Chromium authoring round trip (T018): EasyMDE toolbar formatting from local assets, a
 * server-rendered free-tier "Simulated reader" preview that leaves the draft untouched, error retention,
 * explicit save and reopen, discard, the native form fallback and parity with the anonymous reader view.
 */
@Sql(scripts = {"/sql/editorial-suite-browser.sql", "/sql/editorial-fixture-keys.sql",
        "/sql/editorial-catalog-seed.sql", "/sql/editorial-resource-seed.sql"}, executionPhase = BEFORE_TEST_CLASS)
@Sql(scripts = {"/sql/editorial-suite-browser.sql", "/sql/editorial-fixture-keys.sql",
        "/sql/editorial-resource-cleanup.sql", "/sql/editorial-catalog-cleanup.sql"}, executionPhase = AFTER_TEST_CLASS)
@lombok.RequiredArgsConstructor(onConstructor_ = @Autowired)
class EditorialEditorBrowserIT extends EditorialTestSupport {
    private static final String SUITE = "browser";
    private static final String B = SUITE + "-b";
    private static final String SOURCE = "Draft. <IF:" + B + ">Owned passage.</IF><IF:!" + B + ">Alternative.</IF>";
    private static final Set<String> FORWARDED = Set.of("content-type", "accept", "hx-request", "hx-target",
            "hx-trigger", "hx-current-url");
    private static final String EDITOR = "document.getElementById('field-text').editorialEditor";

    private final WebApplicationContext context;
    private final SpellRepository spells;
    private final TransactionTemplate transactions;
    private MockMvc mvc;
    private HttpServer server;
    private MockHttpSession session;
    private String base;

    @BeforeEach
    void setup() throws IOException {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::proxy);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        grantBrowserPermissions(resourceId(SUITE, 1), resourceId(SUITE, 2));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static UUID spell(int slot) {
        return fixtureId(SUITE, slot);
    }

    @Test
    void authorsFormatsPreviewsSavesAndReopensWithFreeTierParity() throws Exception {
        String chrome = CdpBrowser.findChrome();
        Assumptions.assumeTrue(chrome != null, "Headless Chrome/Chromium is required");
        session = browserLogin(mvc, "browser-chief", List.of(CHIEF));
        String edit = "/admin/catalog/spells/" + spell(3);

        try (var browser = CdpBrowser.launch(chrome, base + "/admin/catalog/spells?q=Editorial%20spell%203")) {
            browser.await("document.querySelector('#editorial-results a[data-record=\"" + spell(3) + "\"]')");
            browser.eval("document.querySelector('#editorial-results a[data-record=\"" + spell(3) + "\"]').click()");
            awaitEditor(browser);
            assertThat(browser.eval("location.pathname")).isEqualTo(edit);
            assertLocalAssetsOnly(browser);
            assertThat(browser.eval("['heading','bold','italic','unordered-list','ordered-list','link']"
                    + ".every(n => document.querySelector('.editor-toolbar button.' + n))")).isEqualTo("true");
            assertThat(browser.eval("['preview','side-by-side','fullscreen','guide','image','upload-image']"
                    + ".some(n => document.querySelector('.editor-toolbar .' + n))")).isEqualTo("false");
            assertThat(browser.eval(EDITOR + ".value()")).isEqualTo(SOURCE);

            browser.eval("(() => { const cm = " + EDITOR + ".codemirror; cm.setSelection({line:0,ch:0},{line:0,ch:6});"
                    + " document.querySelector('.editor-toolbar button.bold').click();"
                    + " cm.replaceRange('\\n\\nNew heading', {line: cm.lastLine()}); cm.setCursor({line: cm.lastLine(), ch: 2});"
                    + " document.querySelector('.editor-toolbar button.heading').click();"
                    + " cm.replaceRange('\\n\\nItem', {line: cm.lastLine()}); cm.setCursor({line: cm.lastLine(), ch: 1});"
                    + " document.querySelector('.editor-toolbar button.unordered-list').click(); return 'ok'; })()");
            String formatted = "**Draft.** <IF:" + B + ">Owned passage.</IF><IF:!" + B + ">Alternative.</IF>"
                    + "\n\n## New heading\n\n* Item";
            assertThat(browser.eval(EDITOR + ".value()")).isEqualTo(formatted);
            browser.eval("(() => { const f = document.getElementById('field-castingTime'); f.value = 'Edited casting';"
                    + " f.dispatchEvent(new Event('input', {bubbles: true})); return 'ok'; })()");

            browser.eval("document.getElementById('editorial-preview-button').click()");
            browser.await("document.querySelector('#editorial-preview .editorial-preview-prose strong')");
            String preview = browser.eval("document.getElementById('editorial-preview').innerHTML");
            assertThat(preview).contains("Simulated reader").contains("<strong>Draft.</strong>")
                    .contains("<h2>New heading</h2>").contains("<li>Item</li>").contains("Alternative.")
                    .doesNotContain("Owned passage").doesNotContain("&lt;IF");
            assertThat(browser.eval(EDITOR + ".value()")).isEqualTo(formatted);
            assertThat(browser.eval("document.getElementById('field-castingTime').value")).isEqualTo("Edited casting");
            assertThat(browser.eval("location.pathname")).isEqualTo(edit);
            assertThat(browser.eval("localStorage.length")).isEqualTo("0");
            assertThat(text(3)).isEqualTo(SOURCE);

            browser.eval(EDITOR + ".value(" + EDITOR + ".value() + ' <IF:" + B + ">broken')");
            browser.eval("document.getElementById('editorial-save').click()");
            browser.await("document.querySelector('#editorial-messages .alert-danger') && " + EDITOR);
            assertThat(browser.eval(EDITOR + ".value()")).isEqualTo(formatted + " <IF:" + B + ">broken");
            assertThat(browser.eval("document.getElementById('field-castingTime').value")).isEqualTo("Edited casting");
            assertThat(text(3)).isEqualTo(SOURCE);

            browser.eval(EDITOR + ".value(" + quoted(formatted) + ")");
            browser.eval("document.getElementById('editorial-save').click()");
            browser.await("document.getElementById('editorial-saved') && " + EDITOR);
            assertThat(text(3)).isEqualTo(formatted);
            assertThat(spells.findById(spell(3)).orElseThrow().getCastingTime()).isEqualTo("Edited casting");

            browser.navigate(base + edit);
            awaitEditor(browser);
            assertThat(browser.eval(EDITOR + ".value()")).isEqualTo(formatted);
            browser.eval("document.getElementById('editorial-preview-button').click()");
            browser.await("document.querySelector('#editorial-preview .editorial-preview-prose strong')");
            String simulated = browser.eval("document.querySelector('#editorial-preview .editorial-preview-prose').innerHTML");

            browser.navigate(base + "/spells/" + spell(3));
            browser.await("document.readyState === 'complete' && document.querySelector('.codex-prose')");
            String reader = browser.eval("[...document.querySelectorAll('.codex-prose')].map(e => e.innerHTML)"
                    + ".find(h => h.includes('Alternative.'))");
            assertThat(simulated).isEqualTo(reader).contains("Alternative.").doesNotContain("Owned passage")
                    .isNotEqualTo(formatted);

            browser.navigate(base + edit);
            awaitEditor(browser);
            browser.eval(EDITOR + ".value(" + EDITOR + ".value() + ' Discarded words')");
            browser.eval("window.confirm = () => true");
            browser.eval("document.getElementById('editorial-discard').click()");
            browser.await("document.readyState === 'complete' && " + EDITOR + " && !" + EDITOR
                    + ".value().includes('Discarded')");
            assertThat(text(3)).isEqualTo(formatted);

            browser.command("Emulation.setScriptExecutionDisabled", "{\"value\":true}");
            browser.navigate(base + edit + "?fallback");
            browser.await("document.readyState === 'complete' && location.search === '?fallback'"
                    + " && document.getElementById('field-text')");
            assertThat(browser.eval("document.querySelector('.EasyMDEContainer') === null")).isEqualTo("true");
            assertThat(browser.eval("document.getElementById('field-text').value")).isEqualTo(formatted);
            browser.eval("document.getElementById('field-text').value += '\\n\\nNative save.'");
            browser.eval("document.getElementById('editorial-preview-button').click()");
            browser.await("document.readyState === 'complete' && document.querySelector('#editorial-preview .editorial-preview-prose')"
                    + " && document.querySelector('#editorial-preview').innerHTML.includes('Native save.')");
            assertThat(browser.eval("document.getElementById('field-text').value")).endsWith("Native save.");
            assertThat(text(3)).isEqualTo(formatted);
            browser.eval("document.getElementById('editorial-save').click()");
            browser.await("document.readyState === 'complete' && document.getElementById('editorial-saved')");
            assertThat(text(3)).isEqualTo(formatted + "\n\nNative save.");
        }
    }

    @Test
    void outOfScopeEditorsAndNonEditorsReceiveNoPreview() throws Exception {
        var aOnly = browserLogin(mvc, "browser-a-only", List.of(editorRole(SUITE + "-a")));
        String draft = "Unauthorized draft words";
        var denied = mvc.perform(post("/admin/catalog/spells/" + spell(6) + "/preview").session(aOnly).with(csrf())
                .header("HX-Request", "true").param("revision", "0").param("values.text", draft)).andReturn().getResponse();
        assertThat(denied.getStatus()).isEqualTo(404);
        assertThat(denied.getContentAsString()).doesNotContain("Simulated reader").doesNotContain(draft)
                .doesNotContain("Owned passage");

        var anonymous = mvc.perform(post("/admin/catalog/spells/" + spell(3) + "/preview").with(csrf())
                .header("HX-Request", "true").param("values.text", draft)).andReturn().getResponse();
        assertThat(anonymous.getStatus()).isBetween(300, 403);
        assertThat(anonymous.getContentAsString()).doesNotContain("Simulated reader").doesNotContain(draft);
        assertThat(text(6)).isEqualTo(SOURCE);
    }

    private static void awaitEditor(CdpBrowser browser) {
        browser.await("document.readyState === 'complete' && document.querySelector('.EasyMDEContainer') && " + EDITOR);
    }

    private static void assertLocalAssetsOnly(CdpBrowser browser) {
        assertThat(browser.eval("[...document.querySelectorAll('script[src],link[href]')]"
                + ".every(e => (e.getAttribute('src') || e.getAttribute('href')).startsWith('/'))")).isEqualTo("true");
        assertThat(browser.eval("performance.getEntriesByType('resource').every(r => r.name.startsWith(location.origin))"))
                .isEqualTo("true");
    }

    private static String quoted(String value) {
        return "'" + value.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n") + "'";
    }

    private String text(int slot) {
        return transactions.execute(tx -> spells.findById(spell(slot)).orElseThrow().getRawText());
    }

    private void proxy(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getRawPath();
            if (path.endsWith("/notifications/stream")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            String query = exchange.getRequestURI().getRawQuery();
            var builder = request(HttpMethod.valueOf(exchange.getRequestMethod()),
                    java.net.URI.create(query == null ? path : path + "?" + query));
            exchange.getRequestHeaders().forEach((name, values) -> {
                if (FORWARDED.contains(name.toLowerCase(java.util.Locale.ROOT))) {
                    values.forEach(value -> builder.header(name, value));
                }
            });
            byte[] body = exchange.getRequestBody().readAllBytes();
            if (body.length > 0) {
                builder.content(body);
            }
            MockHttpServletResponse response;
            synchronized (this) {
                if (session != null) {
                    builder.session(session);
                }
                response = mvc.perform(builder).andReturn().getResponse();
            }
            byte[] content = response.getContentAsByteArray();
            for (String name : response.getHeaderNames()) {
                if (!"Content-Length".equalsIgnoreCase(name)) {
                    exchange.getResponseHeaders().put(name, response.getHeaders(name));
                }
            }
            exchange.sendResponseHeaders(response.getStatus(), content.length == 0 ? -1 : content.length);
            if (content.length > 0) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(content);
                }
            }
        } catch (Exception ex) {
            byte[] message = ex.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, message.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(message);
            }
        } finally {
            exchange.close();
        }
    }
}
