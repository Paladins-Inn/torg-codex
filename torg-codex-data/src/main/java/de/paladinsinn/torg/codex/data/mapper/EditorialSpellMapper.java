package de.paladinsinn.torg.codex.data.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

/**
 * Applies an authorized editorial spell state to its managed JPA entity. Identity, name, publication
 * assignments and the editorial revision are never taken from the proposal; relations stay attached.
 */
@Mapper(componentModel = "spring", uses = ValueObjectMapper.class)
public interface EditorialSpellMapper {

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "name", ignore = true)
    @Mapping(target = "products", ignore = true)
    @Mapping(target = "censor", ignore = true)
    void update(de.paladinsinn.torg.codex.domain.model.Spell source,
                @MappingTarget de.paladinsinn.torg.codex.data.model.Spell target);
}
