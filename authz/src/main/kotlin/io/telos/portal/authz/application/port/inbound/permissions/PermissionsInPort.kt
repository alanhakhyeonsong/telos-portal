package io.telos.portal.authz.application.port.inbound.permissions

import io.telos.portal.authz.domain.model.PermissionsView
import io.telos.portal.authz.domain.model.Principal

interface PermissionsInPort {
    fun permissions(
        principal: Principal,
        resources: List<String>,
    ): PermissionsView
}
