package io.telos.portal.observe.domain.model

import io.telos.portal.observe.domain.exception.InvalidTimeRangeException
import java.time.Duration
import java.time.Instant

/**
 * 조회 기간 (계획 portal-observe-mgmt-delivery C-4). 기본 최근 1시간, 최대 7일, 보관(30일) 밖은 거부한다.
 * step 은 점 수 상한(300점)으로 서버가 정한다. 지표 질의는 시작·끝을 step 경계로 내린 from·to 를 써서 같은 화면의 반복 조회가
 * 같은 질의가 되게 한다(결과 캐시). 로그·트레이스는 최근 줄이 빠지지 않게 내리지 않은 requestedFrom·requestedTo 를 쓴다
 */
@ConsistentCopyVisibility
data class TimeRange private constructor(
    /** 지표용 (step 경계) */
    val from: Instant,
    val to: Instant,
    /** 로그·트레이스용 (요청 그대로, 끝은 지금으로 자른 값) */
    val requestedFrom: Instant,
    val requestedTo: Instant,
    /** 그래프 한 칸 (초). 15초 이상, 점 수는 MAX_POINTS 이하 */
    val stepSeconds: Long,
) {
    val duration: Duration get() = Duration.between(from, to)

    /** rate·increase 범위 (초). 수집 주기(30초)의 두 배 이상이어야 값이 나온다 */
    val rateWindowSeconds: Long get() = maxOf(MIN_RATE_WINDOW_SECONDS, stepSeconds)

    companion object {
        const val MAX_POINTS = 300L
        const val MIN_STEP_SECONDS = 15L
        const val MIN_RATE_WINDOW_SECONDS = 60L
        val DEFAULT: Duration = Duration.ofHours(1)
        val MAX: Duration = Duration.ofDays(7)
        val RETENTION: Duration = Duration.ofDays(30)

        /** 시계가 조금 어긋난 화면의 미래 끝값은 허용한다 */
        private val CLOCK_SKEW: Duration = Duration.ofMinutes(5)

        /** from·to 가 없으면 각각 to-1시간, 지금. 형식 검사는 들어오는 어댑터가 한다 */
        fun of(
            from: Instant?,
            to: Instant?,
            now: Instant,
        ): TimeRange {
            val end = to ?: now
            val start = from ?: end.minus(DEFAULT)
            if (!start.isBefore(end)) throw InvalidTimeRangeException("시작이 끝보다 앞서야 합니다")
            if (Duration.between(start, end) > MAX) throw InvalidTimeRangeException("기간은 7일까지입니다")
            if (start.isBefore(now.minus(RETENTION))) throw InvalidTimeRangeException("30일 이전은 보관하지 않습니다")
            if (end.isAfter(now.plus(CLOCK_SKEW))) throw InvalidTimeRangeException("끝이 미래입니다")
            val clipped = if (end.isAfter(now)) now else end
            if (!start.isBefore(clipped)) throw InvalidTimeRangeException("시작이 미래입니다")
            val step = maxOf(MIN_STEP_SECONDS, ceilDiv(Duration.between(start, clipped).seconds, MAX_POINTS))
            val alignedTo = floor(clipped, step).takeIf { it.isAfter(start) } ?: clipped
            val alignedFrom = floor(start, step).takeIf { it.isBefore(alignedTo) } ?: start
            return TimeRange(alignedFrom, alignedTo, start, clipped, step)
        }

        private fun floor(
            at: Instant,
            step: Long,
        ): Instant = Instant.ofEpochSecond(at.epochSecond - at.epochSecond % step)

        private fun ceilDiv(
            a: Long,
            b: Long,
        ): Long = (a + b - 1) / b
    }
}
