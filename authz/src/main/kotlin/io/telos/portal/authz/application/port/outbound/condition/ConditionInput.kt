package io.telos.portal.authz.application.port.outbound.condition

/** CEL 변수: principal.{username, teams, groups}, resource.{cluster, team, type, name}, action.{product, verb} */
data class ConditionInput(
    val principal: Map<String, Any>,
    val resource: Map<String, String>,
    val action: Map<String, String>,
)
