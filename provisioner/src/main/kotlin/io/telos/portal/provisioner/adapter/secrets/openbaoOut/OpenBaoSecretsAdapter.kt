package io.telos.portal.provisioner.adapter.secrets.openbaoOut

import io.telos.portal.common.openbao.OpenBaoClient
import io.telos.portal.provisioner.application.port.outbound.SecretsOutPort

class OpenBaoSecretsAdapter(
    private val client: OpenBaoClient,
) : SecretsOutPort {
    override fun read(path: String): Map<String, String>? = client.kvRead(path)

    override fun write(
        path: String,
        data: Map<String, String>,
    ) = client.kvWrite(path, data)
}
