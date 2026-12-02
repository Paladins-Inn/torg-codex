package de.paladinsinn.torg.codex.web.admin;

import de.paladinsinn.torg.codex.application.port.in.EditorialCatalog;
import de.paladinsinn.torg.codex.application.port.in.EditorialCatalogException;
import de.paladinsinn.torg.codex.application.port.in.EditorialPreview;
import de.paladinsinn.torg.codex.domain.catalog.CatalogArea;
import de.paladinsinn.torg.codex.web.notification.CsrfViewModel;
import de.paladinsinn.torg.codex.web.notification.WebNotificationSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.View;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Admin browser surface of the editorial catalog (ADR-020, ADR-025, ADR-026): search, edit form with full
 * source, explicit save and a CSRF-protected, server-rendered "Simulated reader" preview. Every request goes
 * through the shared {@link EditorialCatalog} rules; drafts are only echoed back while the editor is still
 * authorized for the record, and a missing or out-of-scope record shows no draft.
 */
@Controller
@RequiredArgsConstructor
public class EditorialCatalogController {
    private static final String BASE = "/admin/catalog/";
    private static final String MODEL = "page";
    private static final String NOT_FOUND = "admin/pages/catalogNotFound";
    private static final Pattern REVISION = Pattern.compile("0|[1-9][0-9]{0,18}");
    private final EditorialCatalog catalog;
    private final EditorialPreview previews;
    private final WebNotificationSupport notifications;

    @GetMapping({"/admin", "/admin/"})
    public String home() {
        return "redirect:" + BASE + CatalogArea.SPELL.slug();
    }

    @GetMapping(BASE + "{area}")
    public String list(@PathVariable String area, @RequestParam(name = "q", required = false) String query,
                       @RequestParam(defaultValue = "0") int offset, Model model, HttpServletRequest request,
                       HttpServletResponse response) {
        try {
            var page = catalog.search(area, query, Math.max(offset, 0), EditorialCatalog.DEFAULT_PAGE_SIZE);
            String q = query == null ? "" : query;
            String next = page.nextOffset() == null ? null : BASE + area + "?q="
                    + UriUtils.encodeQueryParam(q, StandardCharsets.UTF_8) + "&offset=" + page.nextOffset();
            model.addAttribute(MODEL, new EditorialViews.ListPage(chrome(label(area), request), area, label(area), q,
                    page.items().stream().map(hit -> new EditorialViews.Hit(hit.id(), hit.name(), BASE + area + "/" + hit.id()))
                            .toList(), next));
            return "admin/pages/catalogList";
        } catch (EditorialCatalogException failure) {
            return notFound(model, request, response);
        }
    }

    @GetMapping(BASE + "{area}/{id}")
    public String edit(@PathVariable String area, @PathVariable UUID id,
                       @RequestParam(name = "saved", required = false) String saved, Model model,
                       HttpServletRequest request, HttpServletResponse response) {
        try {
            var record = catalog.read(area, id);
            List<EditorialViews.Message> messages = saved == null ? List.of()
                    : List.of(new EditorialViews.Message("success", "Saved.", List.of()));
            model.addAttribute(MODEL, page(record, String.valueOf(record.revision()), null, messages, saved != null,
                    null, request));
            return "admin/pages/catalogEdit";
        } catch (EditorialCatalogException failure) {
            return notFound(model, request, response);
        }
    }

    @PostMapping(BASE + "{area}/{id}")
    public String save(@PathVariable String area, @PathVariable UUID id,
                       @RequestParam MultiValueMap<String, String> form, Model model,
                       HttpServletRequest request, HttpServletResponse response) {
        String revision = form.getFirst(EditorialForms.REVISION);
        try {
            if (revision == null || !REVISION.matcher(revision).matches()) {
                throw EditorialCatalogException.stale();
            }
            var change = EditorialForms.change(form, catalog.fields(area, null));
            catalog.update(area, id, Long.parseLong(revision), change);
            // Post/Redirect/Get with 303 so a reload never resubmits the save.
            request.setAttribute(View.RESPONSE_STATUS_ATTRIBUTE, HttpStatus.SEE_OTHER);
            return "redirect:" + BASE + area + "/" + id + "?saved=1";
        } catch (EditorialCatalogException failure) {
            return retry(area, id, form, failure, new Exchange(model, request, response));
        }
    }

    @PostMapping(BASE + "{area}/{id}/preview")
    public String preview(@PathVariable String area, @PathVariable UUID id,
                          @RequestParam MultiValueMap<String, String> form,
                          @RequestHeader(name = "HX-Request", required = false) String htmx, Model model,
                          HttpServletRequest request, HttpServletResponse response) {
        EditorialViews.Preview preview;
        try {
            var change = EditorialForms.change(form, catalog.fields(area, null));
            preview = EditorialForms.preview(previews.preview(area, id, change));
        } catch (EditorialCatalogException failure) {
            if (failure.reason() == EditorialCatalogException.Reason.NOT_FOUND) {
                return notFound(model, request, response);
            }
            preview = new EditorialViews.Preview("UNAVAILABLE", List.of(), List.of(), problems(failure));
        }
        if (htmx != null) {
            model.addAttribute("preview", preview);
            return "admin/fragments/editorialPreview";
        }
        String revision = form.getFirst(EditorialForms.REVISION);
        try {
            var record = catalog.read(area, id);
            model.addAttribute(MODEL, page(record, revision == null ? String.valueOf(record.revision()) : revision, form,
                    List.of(), false, preview, request));
            return "admin/pages/catalogEdit";
        } catch (EditorialCatalogException failure) {
            return notFound(model, request, response);
        }
    }

    /**
     * The current request's MVC context.
     * @param model view model
     * @param request request
     * @param response response
     */
    private record Exchange(Model model, HttpServletRequest request, HttpServletResponse response) {
    }

    private String retry(String area, UUID id, MultiValueMap<String, String> form, EditorialCatalogException failure,
                         Exchange exchange) {
        if (failure.reason() == EditorialCatalogException.Reason.NOT_FOUND) {
            return notFound(exchange.model(), exchange.request(), exchange.response());
        }
        EditorialCatalog.Record current;
        try {
            current = catalog.read(area, id);
        } catch (EditorialCatalogException lost) {
            return notFound(exchange.model(), exchange.request(), exchange.response());
        }
        exchange.response().setStatus(status(failure).value());
        String revision = form.getFirst(EditorialForms.REVISION);
        var message = new EditorialViews.Message("danger", failure.getMessage(), problems(failure));
        exchange.model().addAttribute(MODEL, page(current, revision == null ? String.valueOf(current.revision()) : revision,
                form, List.of(message), false, null, exchange.request()));
        return "admin/pages/catalogEdit";
    }

    private EditorialViews.EditPage page(EditorialCatalog.Record record, String revision,
                                         MultiValueMap<String, String> draft, List<EditorialViews.Message> messages,
                                         boolean saved, EditorialViews.Preview preview, HttpServletRequest request) {
        String area = record.summary().area();
        var fields = catalog.fields(area, null);
        Map<String, Object> values = record.values();
        return new EditorialViews.EditPage(chrome(record.summary().name(), request), area, label(area), record.summary().id(),
                record.summary().name(), revision, EditorialForms.inputs(fields, values, draft), messages, saved, preview);
    }

    private String notFound(Model model, HttpServletRequest request, HttpServletResponse response) {
        response.setStatus(HttpStatus.NOT_FOUND.value());
        model.addAttribute(MODEL, chrome("Not found", request));
        return NOT_FOUND;
    }

    private EditorialViews.Chrome chrome(String title, HttpServletRequest request) {
        return new EditorialViews.Chrome(title + " · Torg Codex Administration", CsrfViewModel.fromRequest(request),
                notifications.buildAdminToastRegion(request));
    }

    private static List<String> problems(EditorialCatalogException failure) {
        return failure.issues().stream().map(issue -> issue.field() + ": " + issue.message()).toList();
    }

    private static HttpStatus status(EditorialCatalogException failure) {
        return switch (failure.reason()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case DENIED -> HttpStatus.FORBIDDEN;
            case STALE -> HttpStatus.PRECONDITION_FAILED;
            case INVALID -> HttpStatus.UNPROCESSABLE_CONTENT;
            case CONFLICT -> HttpStatus.CONFLICT;
        };
    }

    private static String label(String area) {
        return CatalogArea.fromPathSegment(area).map(CatalogArea::displayName)
                .orElse(area.toUpperCase(Locale.ROOT));
    }
}
