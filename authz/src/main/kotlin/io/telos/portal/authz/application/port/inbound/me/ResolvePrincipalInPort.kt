package io.telos.portal.authz.application.port.inbound.me

import io.telos.portal.authz.domain.model.Principal

interface ResolvePrincipalInPort {
    fun resolve(claims: IdentityClaims): Principal
}
