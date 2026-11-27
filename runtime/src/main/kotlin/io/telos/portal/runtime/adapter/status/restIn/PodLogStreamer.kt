package io.telos.portal.runtime.adapter.status.restIn

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.runtime.application.port.outbound.cluster.LogStream
import io.telos.portal.runtime.domain.exception.DomainException
import io.telos.portal.runtime.domain.exception.ToolsBusyException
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
 * Pod 로그 SSE (design.md §3.13.5: 줄 수·바이트 상한, 저장하지 않음). 가상 스레드 하나가 로그를 줄 단위로 읽어 묶어 보낸다.
 * 묶음은 BATCH_LINES 줄이 되거나, 더 읽을 것이 없거나, FLUSH_INTERVAL 이 지나면 보낸다.
 * - 동시 스트림 MAX_STREAMS(D6: 20). 넘으면 503 TOOLS_BUSY
 * - 스트림 하나는 MAX_LINES 줄, MAX_BYTES, MAX_DURATION 까지. 닿으면 end 이벤트로 끝낸다
 * - 이벤트: log(data = {lines}), end(data = {reason})
 * 로그 열기는 요청 스레드에서 한다: Pod 가 없거나 클러스터가 실패하면 SSE 를 열기 전에 problem+json 으로 답한다
 */
@Component
@AuthzPolicyEnabled
class PodLogStreamer(
    private val clock: Clock = Clock.systemUTC(),
) : DisposableBean {
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private val permits = Semaphore(MAX_STREAMS)

    fun stream(open: () -> LogStream): SseEmitter {
        if (!permits.tryAcquire()) throw ToolsBusyException()
        val log =
            try {
                open()
            } catch (e: DomainException) {
                permits.release()
                throw e
            }
        val emitter = SseEmitter(MAX_DURATION.plusSeconds(EMITTER_GRACE_SECONDS).toMillis())
        // 화면이 끊거나 시간이 다 되면 로그를 닫아 읽기를 끝낸다
        emitter.onCompletion { log.close() }
        emitter.onTimeout { log.close() }
        executor.execute {
            try {
                pump(log, emitter)
            } finally {
                log.close()
                permits.release()
            }
        }
        return emitter
    }

    private fun pump(
        log: LogStream,
        emitter: SseEmitter,
    ) {
        val deadline = clock.instant().plus(MAX_DURATION)
        val batch = mutableListOf<String>()
        var lines = 0
        var bytes = 0L
        var lastFlush = clock.instant()
        var reason = "COMPLETED"
        try {
            log.input.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    batch += line
                    lines++
                    bytes += line.length + 1
                    val now = clock.instant()
                    // 지금 더 읽을 것이 없으면(follow 중 조용한 Pod, tail 을 다 받은 때) 모은 줄을 바로 보낸다.
                    // 이 조건이 없으면 묶음 크기에 못 미친 줄이 다음 줄이 올 때까지 화면에 나가지 않는다 (2026-11-27 mgmt-kr1 실측)
                    if (batch.size >= BATCH_LINES || !reader.ready() || Duration.between(lastFlush, now) >= FLUSH_INTERVAL) {
                        send(emitter, batch)
                        lastFlush = now
                    }
                    reason =
                        when {
                            lines >= MAX_LINES -> "LINE_LIMIT"
                            bytes >= MAX_BYTES -> "BYTE_LIMIT"
                            now.isAfter(deadline) -> "TIME_LIMIT"
                            else -> continue
                        }
                    break
                }
            }
            send(emitter, batch)
            emitter.send(SseEmitter.event().name("end").data(PodLogEndResponse(reason), MediaType.APPLICATION_JSON))
            emitter.complete()
        } catch (_: IOException) {
            // 화면이 끊었거나 로그가 닫혔다
            emitter.complete()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            logger.warn("Pod 로그 스트림 중단 error={}", e.javaClass.name)
            emitter.completeWithError(e)
        }
    }

    private fun send(
        emitter: SseEmitter,
        batch: MutableList<String>,
    ) {
        if (batch.isEmpty()) return
        emitter.send(SseEmitter.event().name("log").data(PodLogEventResponse(batch.toList()), MediaType.APPLICATION_JSON))
        batch.clear()
    }

    override fun destroy() = executor.shutdownNow().let { }

    private companion object {
        val logger = LoggerFactory.getLogger(PodLogStreamer::class.java)
        const val MAX_STREAMS = 20
        const val MAX_LINES = 20_000
        const val MAX_BYTES = 4L * 1024 * 1024
        const val BATCH_LINES = 200
        val FLUSH_INTERVAL: Duration = Duration.ofMillis(500)
        val MAX_DURATION: Duration = Duration.ofMinutes(10)
        const val EMITTER_GRACE_SECONDS = 30L
    }
}
