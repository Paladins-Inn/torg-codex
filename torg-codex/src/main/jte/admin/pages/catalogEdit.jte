@param de.paladinsinn.torg.codex.web.admin.EditorialViews.EditPage page

@template.admin.layout.page(title = page.chrome().title(), csrf = page.chrome().csrf(), toastRegion = page.chrome().toasts(),
head = @`
    <link rel="stylesheet" href="/webjars/easymde/dist/easymde.min.css">
`, scripts = @`
    <script src="/webjars/easymde/dist/easymde.min.js"></script>
    <script src="/themes/admin/editorial-editor.js"></script>
`, content = @`
    <nav aria-label="breadcrumb">
        <ol class="breadcrumb">
            <li class="breadcrumb-item"><a href="/admin/catalog/${page.area()}">${page.areaLabel()}</a></li>
            <li class="breadcrumb-item active" aria-current="page">${page.name()}</li>
        </ol>
    </nav>
    <h1 class="h3 mb-3">${page.name()}</h1>
    <div id="editorial-messages">
        @for(var message : page.messages())
            <div class="alert alert-${message.level()}" role="${"danger".equals(message.level()) ? "alert" : "status"}"
                 id="${page.saved() ? "editorial-saved" : null}">
                ${message.text()}
                @if(!message.details().isEmpty())
                    <ul class="mb-0">
                        @for(var detail : message.details())
                            <li>${detail}</li>
                        @endfor
                    </ul>
                @endif
                @if("danger".equals(message.level()))
                    <div class="mt-2"><a class="alert-link" href="${page.path()}">Load the saved version</a>
                        (unsaved changes on this page are discarded).</div>
                @endif
            </div>
        @endfor
    </div>
    <div class="row g-4">
        <div class="col-xl-7">
            <form id="editorial-form" method="post" action="${page.path()}" data-editorial-form>
                @if(page.chrome().csrf() != null)
                    <input type="hidden" name="${page.chrome().csrf().parameterName()}" value="${page.chrome().csrf().token()}">
                @endif
                <input type="hidden" name="revision" value="${page.revision()}">
                @for(var input : page.inputs())
                    @if("readonly".equals(input.kind()))
                        <div class="mb-3">
                            <span class="form-label d-block">${input.label()}</span>
                            <div class="form-control-plaintext" id="${input.id()}">${input.value()}</div>
                        </div>
                    @elseif("markdown".equals(input.kind()))
                        @template.admin.fragments.markdownEditor(input = input)
                    @elseif("enum".equals(input.kind()))
                        <div class="mb-3">
                            <label class="form-label" for="${input.id()}">${input.label()}</label>
                            <select class="form-select" id="${input.id()}" name="${input.name()}">
                                <option value="" selected="${input.value().isEmpty()}">—</option>
                                @for(var choice : input.choices())
                                    <option value="${choice}" selected="${choice.equals(input.value())}">${choice}</option>
                                @endfor
                            </select>
                        </div>
                    @elseif("rows".equals(input.kind()))
                        <fieldset class="mb-3">
                            <legend class="form-label fs-6">${input.label()}</legend>
                            <input type="hidden" name="${input.name()}" value="">
                            @for(var row : input.rows())
                                <div class="row g-2 mb-2">
                                    <div class="col-8"><input class="form-control" name="${input.name()}.skill" value="${row.skill()}" aria-label="Skill"></div>
                                    <div class="col-4"><input class="form-control" name="${input.name()}.value" value="${row.value()}" inputmode="numeric" aria-label="Value"></div>
                                </div>
                            @endfor
                            <div class="row g-2 mb-2">
                                <div class="col-8"><input class="form-control" name="${input.name()}.skill" value="" placeholder="Add skill" aria-label="New skill"></div>
                                <div class="col-4"><input class="form-control" name="${input.name()}.value" value="" inputmode="numeric" aria-label="New value"></div>
                            </div>
                        </fieldset>
                    @else
                        <div class="mb-3">
                            <label class="form-label" for="${input.id()}">${input.label()}</label>
                            <input class="form-control" id="${input.id()}" name="${input.name()}" value="${input.value()}">
                        </div>
                    @endif
                @endfor
                <div class="d-flex flex-wrap gap-2">
                    <button id="editorial-save" class="btn btn-primary" type="submit">
                        <i class="bi bi-save me-1"></i>Save
                    </button>
                    <button id="editorial-preview-button" class="btn btn-outline-info" type="submit"
                            formaction="${page.path()}/preview" hx-post="${page.path()}/preview"
                            hx-target="#editorial-preview" hx-swap="innerHTML" hx-sync="closest form:replace">
                        <i class="bi bi-eye me-1"></i>Preview
                    </button>
                    <a id="editorial-discard" class="btn btn-outline-secondary" href="${page.path()}" data-editorial-discard>
                        Discard changes
                    </a>
                </div>
            </form>
        </div>
        <div class="col-xl-5">
            <div id="editorial-preview" aria-live="polite">
                @if(page.preview() != null)
                    @template.admin.fragments.editorialPreview(preview = page.preview())
                @else
                    <p class="text-muted">Use Preview to see the unsaved draft as a simulated reader.</p>
                @endif
            </div>
        </div>
    </div>
`)
