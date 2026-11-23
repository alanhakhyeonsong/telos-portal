package io.telos.portal.authz.application.port.inbound.authorize

import io.telos.portal.authz.domain.model.Decision

interface AuthorizeInPort {
    fun authorize(request: AuthorizationRequest): Decision
}
