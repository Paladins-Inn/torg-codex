package de.paladinsinn.torg.codex.api.configuration;

import de.paladinsinn.torg.codex.application.port.in.RestrictedCatalogQuery;
import de.paladinsinn.torg.codex.application.port.out.EditorialActorPort;
import de.paladinsinn.torg.codex.application.port.out.EditorialCatalogWritePort;
import de.paladinsinn.torg.codex.application.port.out.EditorialPermissionsPort;
import de.paladinsinn.torg.codex.application.port.out.EditorialReferenceLookup;
import de.paladinsinn.torg.codex.application.service.EditorialCatalogService;
import de.paladinsinn.torg.codex.application.service.EditorialDraftPreview;
import de.paladinsinn.torg.codex.application.service.EditorialMarkupValidator;
import de.paladinsinn.torg.codex.domain.access.EditorialScope;
import de.paladinsinn.torg.codex.domain.markup.TorgMarkupService;
import de.paladinsinn.torg.codex.domain.model.Spell;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/**
 * Composition root of the editorial use cases shared by the admin browser and API. It binds the restricted
 * spell query, the effective editorial permissions and the transactional write port through interface types
 * only. Without editorial credentials (non-web contexts) every operation fails closed.
 */
@Configuration
public class EditorialCatalogConfiguration {

    @Bean
    EditorialCatalogService editorialCatalog(RestrictedCatalogQuery<Spell> spellCatalogQuery,
                                             ObjectProvider<EditorialPermissionsPort> permissions,
                                             ObjectProvider<EditorialActorPort> actors,
                                             EditorialCatalogWritePort writer, EditorialReferenceLookup references) {
        return new EditorialCatalogService(spellCatalogQuery,
                permissions.getIfAvailable(() -> operation -> EditorialScope.Grants.NONE),
                actors.getIfAvailable(() -> Optional::empty), writer, new EditorialMarkupValidator(references));
    }

    @Bean
    EditorialDraftPreview editorialPreview(EditorialCatalogService editorialCatalog, TorgMarkupService markupService) {
        return new EditorialDraftPreview(editorialCatalog, markupService);
    }
}
