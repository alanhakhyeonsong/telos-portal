package io.telos.portal.authz.adapter.common.web

import io.telos.portal.authz.domain.exception.EnvironmentNotFoundException
import io.telos.portal.authz.domain.model.EnvironmentStages
import io.telos.portal.authz.domain.model.Stages
import io.telos.portal.authz.domain.model.Trn
import org.springframework.stereotype.Component

/**
 * 판정에 쓰는 리소스 이름(TRN)을 만드는 한 곳 (ADR 0031). 도메인 모듈 컨트롤러는 TRN 문자열을 직접 이어 붙이지 않고 여기서 받는다.
 * 환경 자리는 논리 환경이다. 대상 환경 리소스는 경로의 CLUSTER_ID 를 대응표로 바꾸고, 빌드·이미지·저장소 연결·구성원·운영은 Management(mgmt)다.
 * 입력은 각 모듈이 식별자 VO 로 검사한 값이다. Trn.of 가 한 번 더 형식을 확인한다(틀리면 400 INVALID_RESOURCE)
 */
@Component
class ResourceNames(
    private val stages: EnvironmentStages,
) {
    /** CLUSTER_ID → 논리 환경 대응표 (화면이 같은 TRN 을 만들 때 쓴다, GET /api/me) */
    fun environments(): Map<String, String> = stages.entries

    /** 대상 환경의 앱 리소스. 대응표에 없는 환경이면 EnvironmentNotFoundException(404) */
    fun app(
        environment: String,
        team: String,
        app: String,
    ): String = appOrNull(environment, team, app) ?: throw EnvironmentNotFoundException()

    /** 대상 환경의 앱 리소스. 대응표에 없는 환경이면 null (목록에서 보이지 않게 거를 때) */
    fun appOrNull(
        environment: String,
        team: String,
        app: String,
    ): String? = stages.stageOf(environment)?.let { Trn.of(it, team, APP, app).toString() }

    /** Management 의 앱 리소스 (빌드, 이미지, 저장소 연결) */
    fun managementApp(
        team: String,
        app: String,
    ): String = Trn.of(Stages.MANAGEMENT, team, APP, app).toString()

    /** Management 의 팀 IAM 리소스 (구성원) */
    fun managementIam(
        team: String,
        name: String,
    ): String = Trn.of(Stages.MANAGEMENT, team, IAM, name).toString()

    /** 운영 영역 리소스 (팀 자리 *) */
    fun platform(name: String): String = Trn.of(Stages.MANAGEMENT, PLATFORM_TEAM, PLATFORM, name).toString()

    private companion object {
        const val APP = "app"
        const val IAM = "iam"
        const val PLATFORM = "platform"
        const val PLATFORM_TEAM = "*"
    }
}
