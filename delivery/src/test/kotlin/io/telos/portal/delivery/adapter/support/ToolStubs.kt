package io.telos.portal.delivery.adapter.support

import io.telos.portal.common.argocd.ArgoCdClient
import io.telos.portal.common.github.AppJwt
import io.telos.portal.common.github.GitHubAppClient
import io.telos.portal.common.harbor.HarborClient
import io.telos.portal.common.jenkins.JenkinsClient
import io.telos.portal.delivery.adapter.common.config.DeliveryToolClients
import io.telos.portal.delivery.adapter.common.config.DeliveryToolsProperties
import java.security.KeyPairGenerator
import java.util.Base64

/** 어댑터 계약 시험용: 세 도구 클라이언트를 WireMock 주소 하나로 만든다 */
object ToolStubs {
    const val LIBRARY = "git@github.com:o/telos-platform.git"

    fun clients(
        baseUrl: String,
        withAction: Boolean = true,
    ): DeliveryToolClients {
        val key =
            KeyPairGenerator
                .getInstance("RSA")
                .apply { initialize(2048) }
                .generateKeyPair()
                .private
        val pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(key.encoded) + "\n-----END PRIVATE KEY-----\n"
        return DeliveryToolClients(
            jenkins = JenkinsClient(baseUrl) { "ci-token" },
            jenkinsRun = JenkinsClient(baseUrl) { "ci-run-token" },
            argoCd = ArgoCdClient(baseUrl) { "cd-token" },
            argoCdAction = if (withAction) ArgoCdClient(baseUrl) { "cd-action-token" } else null,
            gitHub = GitHubAppClient(baseUrl, AppJwt("1", pem)),
            harbor = HarborClient(baseUrl, "robot\$telos-portal-read", "pw"),
        )
    }

    fun props(baseUrl: String) =
        DeliveryToolsProperties(
            jenkinsUrl = baseUrl,
            argocdUrl = baseUrl,
            harborUrl = baseUrl,
            keycloakUrl = baseUrl,
            ciLibraryRemotes = listOf(LIBRARY),
        )
}
