package io.telos.portal.common.kubernetes

import io.fabric8.kubernetes.api.model.authentication.TokenReviewBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.KubernetesClientBuilder
import java.nio.file.Path

/**
 * 호출자 SA 토큰 확인 (TokenReview, authentication.k8s.io/v1). 클러스터 안 프로비저너가 내부 API 호출자(portal-api)를 확인할 때 쓴다
 * (계획 provisioner-in-cluster PI-D4). 토큰 값은 로그·예외에 넣지 않는다
 */
class TokenReviewer(
    private val client: KubernetesClient,
) : AutoCloseable {
    /**
     * audience 로 토큰을 확인한다. API 서버가 인증하고 그 audience 를 돌려줄 때만 사용자 이름을 준다. 아니면 null.
     * API 서버 호출 실패는 KubernetesClientException 이다
     */
    fun authenticatedUser(
        token: String,
        audience: String,
    ): String? {
        val review =
            client
                .tokenReviews()
                .create(
                    TokenReviewBuilder()
                        .withNewSpec()
                        .withToken(token)
                        .withAudiences(audience)
                        .endSpec()
                        .build(),
                )
        val status = review.status ?: return null
        if (status.authenticated != true) return null
        // audience 를 요청했으면 API 서버는 교집합을 돌려준다. 비어 있으면 다른 audience 토큰이다
        if (audience !in status.audiences.orEmpty()) return null
        return status.user?.username
    }

    override fun close() = client.close()

    companion object {
        /** 이 Pod 의 서비스 계정으로. Pod 밖이면 IllegalStateException (InClusterConfig) */
        fun inCluster(
            env: Map<String, String> = System.getenv(),
            serviceAccountDir: Path = InClusterConfig.defaultDir,
        ): TokenReviewer = TokenReviewer(KubernetesClientBuilder().withConfig(InClusterConfig.build(env, serviceAccountDir)).build())
    }
}
