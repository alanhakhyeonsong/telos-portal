package io.telos.portal.observe.domain

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.telos.portal.observe.domain.model.Alert
import io.telos.portal.observe.domain.model.AlertKey
import io.telos.portal.observe.domain.model.AlertStatus
import org.junit.jupiter.api.Test
import java.time.Instant

/** 알림 형식 검사와 허용 목록 (계획 portal-observe-mgmt-delivery B3) */
class AlertTest {
    private val start = Instant.parse("2026-11-27T01:00:00Z")
    private val key = AlertKey.of("0123456789abcdef", start)

    @Test
    fun `fingerprint 는 소문자 16진수 16자, startsAt 이 있어야 한다`() {
        AlertKey.of("0123456789abcdef", start).shouldNotBeNull()
        AlertKey.of("0123456789abcde", start).shouldBeNull()
        AlertKey.of("0123456789abcdef0", start).shouldBeNull()
        AlertKey.of("0123456789ABCDEF", start).shouldBeNull()
        AlertKey.of("0123456789abcdeg", start).shouldBeNull()
        AlertKey.of(null, start).shouldBeNull()
        AlertKey.of("0123456789abcdef", null).shouldBeNull()
    }

    @Test
    fun `허용 목록 라벨과 summary 만 남기고 울리는 중이면 endsAt 은 null`() {
        val labels =
            mapOf(
                "alertname" to "KubePodCrashLooping",
                "severity" to "warning",
                "cluster" to "alpha-kr1",
                "namespace" to "app-team-sample-sample-app",
                "pod" to "sample-app-1",
                "job" to "kube-state-metrics",
                "container" to "app",
                "secret_label" to "x",
            )
        val alert = Alert.of(key, "firing", Instant.parse("0001-01-01T00:00:00Z"), labels, "Pod 재시작 반복").shouldNotBeNull()
        alert.status shouldBe AlertStatus.FIRING
        alert.endsAt.shouldBeNull()
        alert.alertname shouldBe "KubePodCrashLooping"
        alert.namespace shouldBe "app-team-sample-sample-app"
        alert.cluster shouldBe "alpha-kr1"
        alert.summary shouldBe "Pod 재시작 반복"
    }

    @Test
    fun `해소 통지는 RESOLVED 와 endsAt`() {
        val end = start.plusSeconds(600)
        val alert = Alert.of(key, "resolved", end, mapOf("alertname" to "X"), null).shouldNotBeNull()
        alert.status shouldBe AlertStatus.RESOLVED
        alert.endsAt shouldBe end
    }

    @Test
    fun `키·상태·alertname 이 없거나 틀리면 건너뛴다`() {
        Alert.of(null, "firing", null, mapOf("alertname" to "X"), null).shouldBeNull()
        Alert.of(key, "pending", null, mapOf("alertname" to "X"), null).shouldBeNull()
        Alert.of(key, null, null, mapOf("alertname" to "X"), null).shouldBeNull()
        Alert.of(key, "firing", null, mapOf("alertname" to " "), null).shouldBeNull()
        Alert.of(key, "firing", null, emptyMap(), null).shouldBeNull()
    }

    @Test
    fun `긴 값은 칼럼 길이로 자른다`() {
        val alert =
            Alert
                .of(key, "firing", null, mapOf("alertname" to "a".repeat(500), "pod" to "p".repeat(300)), "s".repeat(2000))
                .shouldNotBeNull()
        alert.alertname.length shouldBe Alert.NAME_MAX
        alert.pod!!.length shouldBe Alert.LABEL_MAX
        alert.summary!!.length shouldBe Alert.SUMMARY_MAX
    }
}
