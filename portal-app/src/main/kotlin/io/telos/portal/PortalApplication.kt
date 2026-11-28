package io.telos.portal

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableScheduling

/** 배포(실행) 모듈 (이름은 자리표시). 도메인 모듈을 조립한다. 스케줄링은 정책 재적재·감사 파티션 정리(5-5 P3)가 쓴다 */
@SpringBootApplication
@EnableScheduling
class PortalApplication

fun main(args: Array<String>) {
    // 첫 TLS 연결 전에 사설 CA 를 더한다 (Management 배포, TELOS_EXTRA_CA_FILE)
    ExtraTrust.install()
    runApplication<PortalApplication>(*args)
}
