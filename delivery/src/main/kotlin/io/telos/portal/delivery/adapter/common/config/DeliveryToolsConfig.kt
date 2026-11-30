package io.telos.portal.delivery.adapter.common.config

import io.telos.portal.common.argocd.ArgoCdClient
import io.telos.portal.common.github.AppJwt
import io.telos.portal.common.github.GitHubAppClient
import io.telos.portal.common.harbor.HarborClient
import io.telos.portal.common.jenkins.JenkinsClient
import io.telos.portal.common.keycloak.ClientCredentialsTokens
import io.telos.portal.delivery.DeliveryPollEnabled
import io.telos.portal.delivery.application.service.support.ConnectSettings
import io.telos.portal.delivery.application.service.support.PollSettings
import io.telos.portal.delivery.domain.model.EnvironmentId
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * 주기 조회용 도구 클라이언트와 설정 값 (5-5 P4). 계정은 도구마다 따로다(design.md §3.11.4): Jenkins 조회, Argo CD 조회, GitHub App.
 * 클라이언트는 DeliveryToolClients 하나로 묶는다(프로비저너도 GitHubAppClient 를 빈으로 두므로 타입이 겹치지 않게, CLAUDE.md §3-1)
 */
@Configuration(proxyBeanMethods = false)
@DeliveryPollEnabled
@EnableConfigurationProperties(DeliveryToolsProperties::class)
class DeliveryToolsConfig {
    @Bean
    fun deliveryToolClients(props: DeliveryToolsProperties): DeliveryToolClients {
        require(
            props.ciEngine.clientSecret.isNotBlank() &&
                props.ciEngineRun.clientSecret.isNotBlank() &&
                props.gitopsCd.clientSecret.isNotBlank(),
        ) {
            "포털 조회 계정 자격 증명이 없다 (make portal-dev 가 configtree 로 준다)"
        }
        require(props.containerRegistry.password.isNotBlank()) { "포털 레지스트리 조회 robot 자격 증명이 없다 (make portal-dev 가 configtree 로 준다)" }
        require(props.sourceControl.privateKey.isNotBlank()) { "포털 GitHub App 키가 없다 (make portal-dev 가 configtree 로 준다)" }
        val ci = ClientCredentialsTokens(props.keycloakUrl, props.keycloakRealm, props.ciEngine.clientId, props.ciEngine.clientSecret)
        val ciRun =
            ClientCredentialsTokens(props.keycloakUrl, props.keycloakRealm, props.ciEngineRun.clientId, props.ciEngineRun.clientSecret)
        val cd = ClientCredentialsTokens(props.keycloakUrl, props.keycloakRealm, props.gitopsCd.clientId, props.gitopsCd.clientSecret)
        val action = props.gitopsCdAction
        val cdAction =
            if (action.clientId.isNotBlank() && action.clientSecret.isNotBlank()) {
                ClientCredentialsTokens(props.keycloakUrl, props.keycloakRealm, action.clientId, action.clientSecret)
            } else {
                log.info("Argo CD 액션 계정 자격 증명이 없어 Rollout 액션 API 를 끈다 (503 TOOLS_DISABLED)")
                null
            }
        return DeliveryToolClients(
            jenkins = JenkinsClient(props.jenkinsUrl, ci::token),
            jenkinsRun = JenkinsClient(props.jenkinsUrl, ciRun::token),
            argoCd = ArgoCdClient(props.argocdUrl, cd::token),
            argoCdAction = cdAction?.let { ArgoCdClient(props.argocdUrl, it::token) },
            gitHub = GitHubAppClient(props.githubApiUrl, AppJwt(props.sourceControl.appId, props.sourceControl.privateKey)),
            harbor = HarborClient(props.harborUrl, props.containerRegistry.username, props.containerRegistry.password),
        )
    }

    @Bean
    fun connectSettings(props: DeliveryToolsProperties) = ConnectSettings(props.appChartVersion)

    @Bean
    fun pollSettings(props: DeliveryToolsProperties) =
        PollSettings(EnvironmentId(props.ciEnvironment), props.ciBranch, props.poll.buildWindow)

    private companion object {
        val log = LoggerFactory.getLogger(DeliveryToolsConfig::class.java)
    }
}

/** 배포 기록 조회가 쓰는 도구 클라이언트 묶음 */
class DeliveryToolClients(
    /** 조회 계정 */
    val jenkins: JenkinsClient,
    /** 실행 계정 (실행·중단만) */
    val jenkinsRun: JenkinsClient,
    /** 조회 계정 */
    val argoCd: ArgoCdClient,
    /** Rollout 액션 계정 (resume, promote-full, abort 만). 자격 증명이 없으면 null */
    val argoCdAction: ArgoCdClient?,
    val gitHub: GitHubAppClient,
    /** 조회 robot */
    val harbor: HarborClient,
)
