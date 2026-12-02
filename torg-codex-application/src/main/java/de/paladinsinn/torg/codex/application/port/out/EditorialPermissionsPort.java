package de.paladinsinn.torg.codex.application.port.out;

import de.paladinsinn.torg.codex.domain.access.EditorialScope;

/** Effective grants for one catalog operation; never persist or reuse them across requests. */
public interface EditorialPermissionsPort {
    enum Operation { READ, WRITE }
    EditorialScope.Grants current(Operation operation);
}
