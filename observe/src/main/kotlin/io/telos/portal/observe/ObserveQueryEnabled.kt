package io.telos.portal.observe

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression

/**
 * 관측 조회(지표·로그·트레이스·배포 전후 비교) 빈은 관측 연계가 켜져 있고 백엔드 주소가 있을 때만 켠다.
 * 주소는 telos.portal.observe.{prometheus,loki,tempo}-url 이고 셋을 함께 둔다. 없으면 조회 API 가 503 OBSERVE_DISABLED 다(알림 수신은 따로 켜진다)
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@ConditionalOnExpression("\${telos.portal.observe.enabled:false} and '\${telos.portal.observe.prometheus-url:}' != ''")
annotation class ObserveQueryEnabled
