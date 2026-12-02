/*
 * Torg Codex editorial Markdown editor (ADR-026).
 * Enhances the native source textarea with a locally served EasyMDE toolbar for headings, emphasis, lists and
 * ordinary links. The textarea stays the form field: without this script the native form keeps working.
 * EasyMDE's client-side preview, autosave, spell-check dictionaries and remote icon fonts are disabled; the only
 * preview is the server-rendered "Simulated reader" fragment, and stale preview responses are dropped.
 */
(function () {
    'use strict';

    if (typeof window.EasyMDE !== 'function') {
        return;
    }

    var generation = 0;
    var dirty = false;

    function toolbar() {
        var E = window.EasyMDE;
        return [
            { name: 'heading', action: E.toggleHeading2, className: 'bi bi-type-h2', title: 'Heading' },
            { name: 'bold', action: E.toggleBold, className: 'bi bi-type-bold', title: 'Bold' },
            { name: 'italic', action: E.toggleItalic, className: 'bi bi-type-italic', title: 'Italic' },
            '|',
            { name: 'unordered-list', action: E.toggleUnorderedList, className: 'bi bi-list-ul', title: 'Bulleted list' },
            { name: 'ordered-list', action: E.toggleOrderedList, className: 'bi bi-list-ol', title: 'Numbered list' },
            '|',
            { name: 'link', action: E.drawLink, className: 'bi bi-link-45deg', title: 'Link' }
        ];
    }

    function changed() {
        dirty = true;
        generation += 1;
        var preview = document.getElementById('editorial-preview');
        if (preview && preview.querySelector('.editorial-preview-card')) {
            preview.classList.add('editorial-preview-stale');
        }
    }

    document.querySelectorAll('textarea[data-markdown-editor]').forEach(function (textarea) {
        var editor = new window.EasyMDE({
            element: textarea,
            forceSync: true,
            autoDownloadFontAwesome: false,
            spellChecker: false,
            nativeSpellcheck: true,
            status: false,
            toolbar: toolbar(),
            toolbarTips: true,
            previewRender: function () {
                return '';
            },
            shortcuts: {
                togglePreview: null,
                toggleSideBySide: null,
                toggleFullScreen: null,
                drawImage: null,
                drawTable: null
            },
            uploadImage: false,
            minHeight: '300px'
        });
        textarea.editorialEditor = editor;
        editor.codemirror.on('change', changed);
    });

    document.querySelectorAll('form[data-editorial-form]').forEach(function (form) {
        form.addEventListener('input', changed);
        form.addEventListener('change', changed);
        form.addEventListener('submit', function () {
            dirty = false;
        });
    });

    document.querySelectorAll('[data-editorial-discard]').forEach(function (link) {
        link.addEventListener('click', function (event) {
            if (dirty && !window.confirm('Discard your unsaved changes?')) {
                event.preventDefault();
            }
        });
    });

    document.addEventListener('htmx:configRequest', function (event) {
        event.detail.headers['X-Editorial-Generation'] = String(generation);
    });

    document.addEventListener('htmx:beforeSwap', function (event) {
        var sent = event.detail.requestConfig && event.detail.requestConfig.headers
            ? event.detail.requestConfig.headers['X-Editorial-Generation'] : null;
        if (event.detail.target && event.detail.target.id === 'editorial-preview' && sent !== String(generation)) {
            event.detail.shouldSwap = false;
        }
    });

    document.addEventListener('htmx:afterSwap', function (event) {
        if (event.detail.target && event.detail.target.id === 'editorial-preview') {
            event.detail.target.classList.remove('editorial-preview-stale');
        }
    });

    document.addEventListener('htmx:responseError', function (event) {
        var target = event.detail.target;
        if (target && target.id === 'editorial-preview') {
            target.classList.remove('editorial-preview-stale');
            target.textContent = 'The preview is unavailable. Reload the entry to continue editing.';
        }
    });
}());

/*
 * Server-side relationship search (FR-019). htmx loads result pages from the shared choice rules; nothing is loaded
 * in bulk. Selections survive a new search because checked results move into the field's selection area before the
 * results are replaced, and results already selected there are dropped. Enter in a search box searches instead of
 * saving. Without JavaScript the Search and More buttons re-render the page with the draft instead.
 */
(function () {
    'use strict';

    function dedupe(fieldset) {
        var selected = fieldset.querySelector('[data-relationship-selected]');
        var results = fieldset.querySelector('[data-relationship-results]');
        if (!selected || !results) {
            return;
        }
        selected.querySelectorAll('input[value]').forEach(function (chosen) {
            if (!chosen.value) {
                return;
            }
            results.querySelectorAll('input').forEach(function (offered) {
                var row = offered.closest('.form-check');
                if (offered.value === chosen.value && row) {
                    row.remove();
                }
            });
        });
    }

    document.addEventListener('keydown', function (event) {
        var input = event.target;
        if (event.key === 'Enter' && input.matches && input.matches('[data-relationship-search]')) {
            event.preventDefault();
            if (window.htmx) {
                window.htmx.trigger(input, 'relationship-search');
            }
        }
    });

    document.addEventListener('htmx:beforeSwap', function (event) {
        var target = event.detail.target;
        if (!target || !target.matches || !target.matches('[data-relationship-results]')) {
            return;
        }
        var fieldset = target.closest('[data-relationship]');
        var selected = fieldset ? fieldset.querySelector('[data-relationship-selected]') : null;
        if (!selected || !event.detail.shouldSwap) {
            return;
        }
        target.querySelectorAll('input:checked').forEach(function (input) {
            var row = input.closest('.form-check');
            if (row) {
                selected.appendChild(row);
            }
        });
    });

    document.addEventListener('htmx:load', function (event) {
        var fieldset = event.target && event.target.closest ? event.target.closest('[data-relationship]') : null;
        if (fieldset) {
            dedupe(fieldset);
        }
    });

    document.addEventListener('htmx:responseError', function (event) {
        var target = event.detail.target;
        var fieldset = target && target.closest ? target.closest('[data-relationship]') : null;
        var results = fieldset ? fieldset.querySelector('[data-relationship-results]') : null;
        if (results) {
            results.textContent = 'The search is unavailable. Reload the entry to continue editing.';
        }
    });
}());
