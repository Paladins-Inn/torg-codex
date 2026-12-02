@param de.paladinsinn.torg.codex.web.admin.EditorialViews.Preview preview

<section class="card border-info editorial-preview-card" aria-labelledby="editorial-preview-title">
    <div class="card-header d-flex align-items-center">
        <i class="bi bi-eye me-2"></i>
        <h2 class="h6 mb-0" id="editorial-preview-title">Simulated reader</h2>
        <span class="badge text-bg-secondary ms-auto">Owns: ${String.join(", ", preview.products())}</span>
    </div>
    <div class="card-body">
        <p class="small text-muted">Unsaved preview of the draft. It changes neither the catalog nor any reader's access.</p>
        @if("UNAVAILABLE".equals(preview.visibility()))
            <div class="alert alert-warning mb-0" role="alert">
                The draft cannot be previewed.
                @if(!preview.problems().isEmpty())
                    <ul class="mb-0">
                        @for(var problem : preview.problems())
                            <li>${problem}</li>
                        @endfor
                    </ul>
                @endif
            </div>
        @elseif("TEASER".equals(preview.visibility()))
            <div class="alert alert-secondary mb-0" role="status">This reader would see the purchase teaser instead of the entry.</div>
        @elseif("HIDDEN".equals(preview.visibility()))
            <div class="alert alert-secondary mb-0" role="status">Without a publication assignment, readers cannot see this entry.</div>
        @else
            <dl class="row mb-0">
                @for(var section : preview.sections())
                    @if(section.html() == null)
                        <dt class="col-sm-3">${section.label()}</dt>
                        <dd class="col-sm-9">${section.text()}</dd>
                    @endif
                @endfor
            </dl>
            @for(var section : preview.sections())
                @if(section.html() != null)
                    <div class="editorial-preview-prose">$unsafe{section.html()}</div>
                @endif
            @endfor
        @endif
    </div>
</section>
