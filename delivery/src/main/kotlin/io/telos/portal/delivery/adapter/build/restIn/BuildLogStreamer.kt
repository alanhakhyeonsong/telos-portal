package io.telos.portal.delivery.adapter.build.restIn

import io.telos.portal.delivery.DeliveryEnabled
import io.telos.portal.delivery.application.port.inbound.app.AppKey
import io.telos.portal.delivery.application.port.inbound.build.BuildInPort
import io.telos.portal.delivery.application.port.inbound.build.LogChunkResult
import io.telos.portal.delivery.domain.exception.DomainException
import io.telos.portal.delivery.domain.exception.ToolsBusyException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/**
 * 빌드 로그 SSE (design.md §3.11.3 빌드 로그: 크기·시간 상한). 가상 스레드 하나가 CI 엔진 로그를 이어 읽어 보낸다.
 * - 동시 스트림 상한 MAX_STREAMS(D6: 동시 로그 스트림 20). 넘으면 503 TOOLS_BUSY
 * - 스트림 하나는 MAX_BYTES, MAX_DURATION 까지. 닿으면 end 이벤트(reason, next)로 끝내고 화면은 Last-Event-ID 로 이어 받는다
 * - 이벤트: log(id = 다음 위치, data = {text}), end(data = {reason, next}). 로그는 저장하지 않는다
 */
@Component
@DeliveryEnabled
class BuildLogStreamer(
    private val clock: Clock = Clock.systemUTC(),
) : DisposableBean {
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private val permits = Semaphore(MAX_STREAMS)

    fun stream(
        port: BuildInPort,
        app: AppKey,
        number: Long,
        start: Long,
    ): SseEmitter {
        if (!permits.tryAcquire()) throw ToolsBusyException()
        // 첫 조각은 요청 스레드에서 읽는다: 빌드가 없거나 도구가 실패하면 SSE 를 열기 전에 problem+json 으로 답한다
        val first =
            try {
                port.log(app, number, start)
            } catch (e: DomainException) {
                permits.release()
                throw e
            }
        val emitter = SseEmitter(MAX_DURATION.plusSeconds(EMITTER_GRACE_SECONDS).toMillis())
        executor.execute {
            try {
                pump(port, app, number, first, emitter)
            } finally {
                permits.release()
            }
        }
        return emitter
    }

    private fun pump(
        port: BuildInPort,
        app: AppKey,
        number: Long,
        first: LogChunkResult,
        emitter: SseEmitter,
    ) {
        val deadline = clock.instant().plus(MAX_DURATION)
        var chunk = first
        var sent = 0L
        try {
            while (true) {
                if (chunk.text.isNotEmpty()) {
                    emitter.send(
                        SseEmitter
                            .event()
                            .name(
                                "log",
                            ).id(chunk.next.toString())
                            .data(LogEventResponse(chunk.text), MediaType.APPLICATION_JSON),
                    )
                    sent += chunk.text.length
                }
                val reason =
                    when {
                        !chunk.more -> "COMPLETED"
                        sent >= MAX_BYTES -> "BYTE_LIMIT"
                        clock.instant().isAfter(deadline) -> "TIME_LIMIT"
                        else -> null
                    }
                if (reason != null) {
                    emitter.send(SseEmitter.event().name("end").data(LogEndResponse(reason, chunk.next), MediaType.APPLICATION_JSON))
                    emitter.complete()
                    return
                }
                Thread.sleep(POLL_INTERVAL)
                chunk = port.log(app, number, chunk.next)
            }
        } catch (_: IOException) {
            // 화면이 연결을 끊었다
            emitter.complete()
        } catch (e: DomainException) {
            log.warn("빌드 로그 스트림 중단 app={} build={} code={}", app, number, e.code)
            emitter.completeWithError(e)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            emitter.complete()
        }
    }

    override fun destroy() = executor.shutdownNow().let { }

    private companion object {
        val log = LoggerFactory.getLogger(BuildLogStreamer::class.java)
        const val MAX_STREAMS = 20
        const val MAX_BYTES = 4L * 1024 * 1024
        val MAX_DURATION: Duration = Duration.ofMinutes(15)
        val POLL_INTERVAL: Duration = Duration.ofSeconds(1)
        const val EMITTER_GRACE_SECONDS = 30L
    }
}
