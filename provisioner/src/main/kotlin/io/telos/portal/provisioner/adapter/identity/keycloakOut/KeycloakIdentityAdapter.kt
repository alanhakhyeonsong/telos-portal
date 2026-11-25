package io.telos.portal.provisioner.adapter.identity.keycloakOut

import io.telos.portal.common.keycloak.KeycloakAdminClient
import io.telos.portal.common.keycloak.KeycloakGroup
import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.identity.IdentityOutPort
import io.telos.portal.provisioner.application.port.outbound.identity.TeamGroup
import org.springframework.stereotype.Component

@Component
@ProvisionerEnabled
class KeycloakIdentityAdapter(
    private val client: KeycloakAdminClient,
) : IdentityOutPort {
    override fun findGroup(name: String): TeamGroup? = client.findTopLevelGroup(name)?.let { TeamGroup(it.id, it.name, it.description) }

    override fun createGroup(
        name: String,
        description: String,
    ): TeamGroup = client.createTopLevelGroup(name, description).let { TeamGroup(it.id, it.name, it.description) }

    override fun updateGroupDescription(
        group: TeamGroup,
        description: String,
    ) = client.updateGroupDescription(KeycloakGroup(group.id, group.name, group.description), description)

    override fun addMember(
        group: TeamGroup,
        userId: String,
    ) = client.addUserToGroup(userId, group.id)
}
