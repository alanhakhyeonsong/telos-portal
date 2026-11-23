package io.telos.portal

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

/** 배포(실행) 모듈 (이름은 자리표시). 업무 모듈을 조립한다. 5-4 는 운영자 Mac 에서 로컬 실행한다 (ADR 0022). */
@SpringBootApplication
class PortalApplication

fun main(args: Array<String>) {
    runApplication<PortalApplication>(*args)
}
