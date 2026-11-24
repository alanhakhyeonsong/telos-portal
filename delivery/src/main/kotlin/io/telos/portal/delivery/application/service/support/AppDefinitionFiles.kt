package io.telos.portal.delivery.application.service.support

import io.telos.portal.delivery.domain.model.AppConnectionSpec
import io.telos.portal.delivery.domain.model.WorkloadType

/**
 * 새 앱의 테넌트 저장소 파일 (테넌트 저장소 apps/sample-app 과 같은 모양, design.md §3.5.1).
 * values-image.yaml 은 CI 게시 단계만 쓰므로 만들지 않는다(첫 빌드 전에는 Application 이 이미지 값 없음으로 실패한다).
 * 값은 모두 검증된 식별자라 YAML 따옴표가 필요 없다
 */
object AppDefinitionFiles {
    fun of(
        spec: AppConnectionSpec,
        chartVersion: String,
    ): Map<String, String> {
        val dir = "apps/${spec.app}"
        val appYaml =
            buildString {
                appendLine("# 앱 메타데이터 (design.md §3.5.1, ADR 0014). 플랫폼 ApplicationSet 이 읽는다. Telos 포털 저장소 연결로 만들었다")
                appendLine("chart:")
                appendLine("  version: $chartVersion")
                appendLine("autoDeploy: ${spec.autoDeploy}")
                appendLine("environments:")
                spec.environments.forEach { appendLine("  - clusterId: $it") }
                appendLine("owners:")
                appendLine("  - ${spec.tenant}")
                appendLine("source:")
                appendLine("  repo: ${spec.source.sshUrl()}")
            }
        val values =
            buildString {
                appendLine("# ${spec.app} 공통 설정 (사람이 고친다). 키 목록은 telos-app 차트 values.yaml 과 README")
                appendLine("workload:")
                appendLine("  type: ${spec.workload.chartValue}")
                appendLine("containerPort: ${spec.containerPort}")
                if (spec.workload == WorkloadType.SERVICE) {
                    appendLine("route:")
                    appendLine("  enabled: true")
                }
            }
        val envs =
            spec.environments.associate { env ->
                "$dir/envs/$env/values.yaml" to "# $env 환경 설정 (사람이 고친다)\n{}\n"
            }
        return mapOf("$dir/app.yaml" to appYaml, "$dir/values.yaml" to values) + envs
    }
}
