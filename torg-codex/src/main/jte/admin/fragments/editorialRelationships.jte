@param de.paladinsinn.torg.codex.web.admin.EditorialViews.Input input

<fieldset class="mb-3 editorial-relationship" id="${input.id()}" aria-describedby="${input.id()}-help">
    <legend class="form-label fs-6">${input.label()}</legend>
    <div class="mb-2">
        <span class="form-text d-block">Current members</span>
        @if(input.members().isEmpty())
            <p class="form-text mb-0" id="${input.id()}-none">None that you can edit.</p>
        @else
            <ul class="list-unstyled mb-0" id="${input.id()}-members">
                @for(var member : input.members())
                    <li class="d-flex flex-wrap align-items-center gap-2 mb-1">
                        <span class="badge text-bg-light border">${member.label()}</span>
                        <span class="form-check mb-0">
                            <input class="form-check-input" type="checkbox" name="${input.name()}.remove"
                                   value="${member.value()}" id="${input.id()}-remove-${member.value()}"
                                   checked="${member.checked()}">
                            <label class="form-check-label" for="${input.id()}-remove-${member.value()}">Remove</label>
                        </span>
                    </li>
                @endfor
            </ul>
        @endif
    </div>
    <div>
        <span class="form-text d-block">Add</span>
        @if(input.options().isEmpty())
            <p class="form-text mb-0" id="${input.id()}-unavailable">No further record can be added with your editorial
                permissions.</p>
        @else
            <div class="border rounded p-2 editorial-relationship-choices" id="${input.id()}-choices">
                @for(var option : input.options())
                    <div class="form-check">
                        <input class="form-check-input" type="checkbox" name="${input.name()}.add" value="${option.value()}"
                               id="${input.id()}-add-${option.value()}" checked="${option.checked()}">
                        <label class="form-check-label" for="${input.id()}-add-${option.value()}">${option.label()}</label>
                    </div>
                @endfor
            </div>
        @endif
    </div>
    <div class="form-text" id="${input.id()}-help">
        Members outside your editorial scope are not shown and stay unchanged. Removing a member does not delete it.
        ${input.value()}
    </div>
</fieldset>
