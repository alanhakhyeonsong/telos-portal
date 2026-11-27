package io.telos.portal.observe.adapter.common.support

import io.telos.portal.common.http.ToolApiException
import io.telos.portal.observe.domain.exception.ToolApiFailedException
import io.telos.portal.observe.domain.exception.ToolsBusyException
import org.slf4j.LoggerFactory
import java.io.IOException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * 관측 백엔드 하나의 호출 상한 (계획 portal-observe-mgmt-delivery C-11). 동시 호출 수를 넘으면 잠깐 기다린 뒤 TOOLS_BUSY,
 * 실패는 그 호출(패널)만 TOOL_API_FAILED 로 바꾼다. 원문 메시지는 싣지 않는다(상태만). 타임아웃은 클라이언트(10초)가 한다
 */
class BackendCalls(
    permits: Int = DEFAULT_PERMITS,
) {
    private val semaphore = Semaphore(permits)

    fun <T> call(block: () -> T): T {
        if (!semaphore.tryAcquire(WAIT_MILLIS, TimeUnit.MILLISECONDS)) throw ToolsBusyException()
        try {
            return block()
        } catch (e: ToolApiException) {
            throw ToolApiFailedException(e.status)
        } catch (_: IOException) {
            throw ToolApiFailedException(null)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            // 응답 해석 실패(200 인데 JSON 이 아님, 숫자·base64 형식 오류). 예외 메시지에 응답 조각이 들 수 있어 클래스 이름만 남긴다
            log.warn("관측 백엔드 응답 해석 실패 error={}", e.javaClass.name)
            throw ToolApiFailedException(null)
        } finally {
            semaphore.release()
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(BackendCalls::class.java)
        const val DEFAULT_PERMITS = 8
        const val WAIT_MILLIS = 2000L
    }
}
