@param de.paladinsinn.torg.codex.web.admin.EditorialViews.Input input

<div class="mb-3 editorial-markdown">
    <label class="form-label" for="${input.id()}">${input.label()}</label>
    <textarea class="form-control font-monospace" id="${input.id()}" name="${input.name()}" rows="14"
              data-markdown-editor aria-describedby="${input.id()}-help">
${input.value()}</textarea>
    <div class="form-text" id="${input.id()}-help">
        Markdown source. Codex conditions, references, game tokens and embedded HTML stay exactly as written.
    </div>
</div>
