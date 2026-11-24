package io.telos.portal.delivery.application.service.support

/** 커밋 메시지·PR 본문에 넣는 값 정리 */
object CommitText {
    private const val MAX_NAME = 64

    /** 허용 문자만 남긴다 (줄바꿈·제어 문자 주입 방지) */
    private val UNSAFE = Regex("[^A-Za-z0-9._@-]")

    fun safeName(name: String): String = UNSAFE.replace(name, "_").take(MAX_NAME)
}
