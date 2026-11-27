package io.telos.portal.observe.domain.model

import io.telos.portal.observe.domain.exception.InvalidTimeRangeException
import java.time.Duration
import java.time.Instant

/**
 * 조회 기간 (계획 portal-observe-mgmt-delivery C-4). 기본 최근 1시간, 최대 7일, 보관(30일) 밖은 거부한다.
 * step 은 점 수 상한(300점)으로 서버가 정한다. 끝을 step 경계로 내려 같은 화면의 반복 조회가 같은 질의가 되게 한다(결과 캐시)
 */
@ConsistentCopyVisibility
data class TimeRange private constructor(
    val from: Instant,
    val to: Instant,
    /** 그래프 한 칸 (초). 15초 이상, 점 수는 MAX_POINTS 이하. 끝을 내리기 전 기간으로 한 번 정한다 */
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
            val step = step(Duration.between(start, clipped))
            val aligned = Instant.ofEpochSecond(clipped.epochSecond - clipped.epochSecond % step)
            return TimeRange(start, if (aligned.isAfter(start)) aligned else clipped, step)
        }

        /** 이미 검증된 두 시각 (배포 전후 비교처럼 서버가 정한 구간) */
        fun between(
            from: Instant,
            to: Instant,
        ): TimeRange {
            require(from.isBefore(to)) { "구간이 비었다" }
            return TimeRange(from, to, step(Duration.between(from, to)))
        }

        private fun step(d: Duration): Long = maxOf(MIN_STEP_SECONDS, ceilDiv(d.seconds, MAX_POINTS))

        private fun ceilDiv(
            a: Long,
            b: Long,
        ): Long = (a + b - 1) / b
    }
}
