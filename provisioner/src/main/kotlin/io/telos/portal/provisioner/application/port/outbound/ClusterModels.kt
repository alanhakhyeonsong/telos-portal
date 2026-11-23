package io.telos.portal.provisioner.application.port.outbound

data class ResourceRef(
    val apiVersion: String,
    val kind: String,
    val name: String,
    val namespace: String? = null,
)

enum class ApplyOutcome { CREATED, UPDATED, UNCHANGED }
