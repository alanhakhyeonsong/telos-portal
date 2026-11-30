package io.telos.portal.common.github

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.delete
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.matching
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.common.http.ToolApiException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

/** GitHub REST 계약 (2026-11-23 실측 응답 모양) */
class GitHubAppClientTest {
    private val server = WireMockServer(options().dynamicPort())
    private val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val now = Instant.parse("2026-11-23T03:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private lateinit var client: GitHubAppClient

    @BeforeEach
    fun start() {
        server.start()
        client = GitHubAppClient(server.baseUrl(), AppJwt("5881260", pkcs1Pem(), clock), clock)
        server.stubFor(
            post("/app/installations/77/access_tokens")
                .withHeader("Authorization", matching("Bearer ey.*"))
                .willReturn(aResponse().withStatus(201).withBody("""{"token":"ghs_x","expires_at":"2026-11-23T04:00:00Z"}""")),
        )
    }

    @AfterEach
    fun stop() = server.stop()

    @Test
    fun `JWT 는 RS256 으로 서명되고 iat 60초 앞, exp 9분 뒤다 (PKCS#1 키)`() {
        val token = AppJwt("5881260", pkcs1Pem(), clock).create()
        val (h, p, s) = token.split(".")
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(keyPair.public as RSAPublicKey)
        verifier.update("$h.$p".toByteArray())
        verifier.verify(Base64.getUrlDecoder().decode(s)) shouldBe true
        String(Base64.getUrlDecoder().decode(p)) shouldBe
            """{"iat":${now.epochSecond - 60},"exp":${now.epochSecond + 540},"iss":"5881260"}"""
    }

    @Test
    fun `PKCS#8 키도 받는다`() {
        val pem =
            "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(keyPair.private.encoded) +
                "\n-----END PRIVATE KEY-----"
        AppJwt.parsePrivateKey(pem).encoded.contentEquals(keyPair.private.encoded) shouldBe true
        AppJwt("1", pem, clock).toString() shouldNotContain "PRIVATE"
    }

    @Test
    fun `설치 저장소는 설치 ID, 미설치는 null`() {
        server.stubFor(
            get("/repos/o/sample/installation").willReturn(aResponse().withBody("""{"id":77,"repository_selection":"selected"}""")),
        )
        server.stubFor(
            get("/repos/o/platform/installation").willReturn(aResponse().withStatus(404).withBody("""{"message":"Not Found"}""")),
        )
        client.findInstallation("o", "sample") shouldBe 77L
        client.findInstallation("o", "platform") shouldBe null
    }

    @Test
    fun `보호 브랜치 판정 (보호됨, 보호 없음, 다른 404)`() {
        server.stubFor(get("/repos/o/p/branches/main/protection").willReturn(aResponse().withBody("""{"url":"x"}""")))
        server.stubFor(
            get("/repos/o/n/branches/main/protection")
                .willReturn(aResponse().withStatus(404).withBody("""{"message":"Branch not protected"}""")),
        )
        server.stubFor(
            get("/repos/o/x/branches/main/protection").willReturn(aResponse().withStatus(404).withBody("""{"message":"Not Found"}""")),
        )
        client.branchProtected(77, "o", "p", "main") shouldBe true
        client.branchProtected(77, "o", "n", "main") shouldBe false
        shouldThrow<ToolApiException> { client.branchProtected(77, "o", "x", "main") }
    }

    @Test
    fun `설치 토큰은 만료 5분 전까지 재사용한다`() {
        server.stubFor(get("/repos/o/r/keys?per_page=100").willReturn(aResponse().withBody("[]")))
        client.listDeployKeys(77, "o", "r")
        client.listDeployKeys(77, "o", "r")
        server.verify(1, postRequestedFor(urlEqualTo("/app/installations/77/access_tokens")))
    }

    @Test
    fun `deploy key 목록과 등록`() {
        server.stubFor(
            get("/repos/o/r/keys?per_page=100")
                .willReturn(
                    aResponse().withBody(
                        """[{"id":1,"title":"telos-local-argocd (read-only)","key":"ssh-ed25519 AAA","read_only":true}]""",
                    ),
                ),
        )
        server.stubFor(
            post("/repos/o/r/keys")
                .withRequestBody(equalToJson("""{"title":"t","key":"ssh-ed25519 BBB","read_only":false}"""))
                .willReturn(aResponse().withStatus(201).withBody("""{"id":2,"title":"t","key":"ssh-ed25519 BBB","read_only":false}""")),
        )
        client.listDeployKeys(77, "o", "r") shouldBe listOf(GitHubDeployKey(1, "telos-local-argocd (read-only)", "ssh-ed25519 AAA", true))
        client.addDeployKey(77, "o", "r", "t", "ssh-ed25519 BBB", false).id shouldBe 2L
    }

    /** JDK 가 만드는 PKCS#8 에서 PKCS#1 부분(OCTET STRING 내용)을 꺼내 GitHub 형식 PEM 을 만든다 */
    private fun pkcs1Pem(): String {
        val pkcs8 = keyPair.private.encoded
        var i = 0

        fun len(): Int {
            val b = pkcs8[i++].toInt() and 0xff
            if (b < 0x80) return b
            var n = 0
            repeat(b and 0x7f) { n = (n shl 8) or (pkcs8[i++].toInt() and 0xff) }
            return n
        }
        i++ // SEQUENCE
        len()
        i++ // INTEGER version
        val skip = len()
        i += skip
        i++ // SEQUENCE algorithm
        val skipAlg = len()
        i += skipAlg
        i++ // OCTET STRING
        val n = len()
        val pkcs1 = pkcs8.copyOfRange(i, i + n)
        return "-----BEGIN RSA PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(pkcs1) + "\n-----END RSA PRIVATE KEY-----\n"
    }

    @Test
    fun `파일 원문은 raw 형식으로 읽고 없으면 null 이다`() {
        server.stubFor(
            get(urlEqualTo("/repos/o/telos-gitops-team-sample/contents/apps/sample-app/envs/alpha/values-image.yaml?ref=98bf2c1"))
                .withHeader("Accept", matching("application/vnd\\.github\\.raw\\+json"))
                .withHeader("Authorization", matching("Bearer ghs_x"))
                .willReturn(aResponse().withBody("trace:\n  sourceSha: abc\n")),
        )
        server.stubFor(
            get(urlEqualTo("/repos/o/telos-gitops-team-sample/contents/apps/nope/values-image.yaml?ref=98bf2c1"))
                .willReturn(aResponse().withStatus(404).withBody("""{"message":"Not Found"}""")),
        )
        client.rawFile(77, "o", "telos-gitops-team-sample", "apps/sample-app/envs/alpha/values-image.yaml", "98bf2c1") shouldBe
            "trace:\n  sourceSha: abc\n"
        client.rawFile(77, "o", "telos-gitops-team-sample", "apps/nope/values-image.yaml", "98bf2c1") shouldBe null
    }

    @Test
    fun `커밋 관계는 compare status 이고 없는 커밋은 null 이다`() {
        server.stubFor(
            get(urlEqualTo("/repos/o/r/compare/aaa...bbb?per_page=1"))
                .willReturn(aResponse().withBody("""{"status":"ahead","ahead_by":2,"behind_by":0}""")),
        )
        server.stubFor(get(urlEqualTo("/repos/o/r/compare/000...bbb?per_page=1")).willReturn(aResponse().withStatus(404)))
        client.compareStatus(77, "o", "r", "aaa", "bbb") shouldBe "ahead"
        client.compareStatus(77, "o", "r", "000", "bbb") shouldBe null
    }

    @Test
    fun `파일 바꾸기는 blob sha 와 base64 내용으로 PUT 하고 커밋 SHA 를 준다`() {
        server.stubFor(
            get(urlEqualTo("/repos/o/r/contents/apps/web/envs/alpha/values-image.yaml?ref=main"))
                .willReturn(aResponse().withBody("""{"type":"file","sha":"7926cf35","encoding":"base64","content":"eA=="}""")),
        )
        server.stubFor(
            com.github.tomakehurst.wiremock.client.WireMock
                .put(urlEqualTo("/repos/o/r/contents/apps/web/envs/alpha/values-image.yaml"))
                .withRequestBody(equalToJson("""{"message":"m","content":"aW1hZ2U6IHt9Cg==","sha":"7926cf35","branch":"main"}"""))
                .willReturn(aResponse().withStatus(200).withBody("""{"content":{"sha":"new"},"commit":{"sha":"c0ffee","html_url":"u"}}""")),
        )
        client.fileSha(77, "o", "r", "apps/web/envs/alpha/values-image.yaml", "main") shouldBe "7926cf35"
        client.putFile(77, "o", "r", "apps/web/envs/alpha/values-image.yaml", "main", "image: {}\n", "m", "7926cf35") shouldBe "c0ffee"
    }

    @Test
    fun `새 파일 만들기는 sha 없이 PUT 한다 (포털 전용 values-strategy)`() {
        server.stubFor(
            com.github.tomakehurst.wiremock.client.WireMock
                .put(urlEqualTo("/repos/o/r/contents/apps/web/values-strategy.yaml"))
                .withRequestBody(equalToJson("""{"message":"m","content":"eDogMQo=","branch":"main"}"""))
                .willReturn(aResponse().withStatus(201).withBody("""{"content":{"sha":"new"},"commit":{"sha":"c0ffee"}}""")),
        )
        client.putFile(77, "o", "r", "apps/web/values-strategy.yaml", "main", "x: 1\n", "m", null) shouldBe "c0ffee"
    }

    @Test
    fun `브랜치 head 는 object sha, 없으면 null 이고, 브랜치·PR 을 만든다`() {
        server.stubFor(
            get(
                urlEqualTo("/repos/o/r/git/ref/heads/main"),
            ).willReturn(aResponse().withBody("""{"ref":"refs/heads/main","object":{"sha":"5807d20","type":"commit"}}""")),
        )
        server.stubFor(get(urlEqualTo("/repos/o/r/git/ref/heads/nope")).willReturn(aResponse().withStatus(404)))
        server.stubFor(
            post(urlEqualTo("/repos/o/r/git/refs"))
                .withRequestBody(equalToJson("""{"ref":"refs/heads/telos/rollback/x","sha":"5807d20"}"""))
                .willReturn(aResponse().withStatus(201).withBody("{}")),
        )
        server.stubFor(
            post(urlEqualTo("/repos/o/r/pulls"))
                .withRequestBody(equalToJson("""{"title":"t","head":"telos/rollback/x","base":"main","body":"b"}"""))
                .willReturn(aResponse().withStatus(201).withBody("""{"number":3,"html_url":"https://github.com/o/r/pull/3"}""")),
        )
        client.branchHead(77, "o", "r", "main") shouldBe "5807d20"
        client.branchHead(77, "o", "r", "nope") shouldBe null
        client.createBranch(77, "o", "r", "telos/rollback/x", "5807d20")
        client.createPullRequest(77, "o", "r", "telos/rollback/x", "main", "t", "b") shouldBe "https://github.com/o/r/pull/3"
    }

    @Test
    fun `파일 여러 개를 커밋 하나로 만든다 (parent tree 위에 새 tree)`() {
        server.stubFor(
            get(urlEqualTo("/repos/o/r/git/commits/5807d20")).willReturn(aResponse().withBody("""{"sha":"5807d20","tree":{"sha":"t0"}}""")),
        )
        server.stubFor(
            post(urlEqualTo("/repos/o/r/git/trees"))
                .withRequestBody(
                    equalToJson(
                        """{"base_tree":"t0","tree":[{"path":"apps/web/app.yaml","mode":"100644","type":"blob","content":"a: 1"}]}""",
                    ),
                ).willReturn(aResponse().withStatus(201).withBody("""{"sha":"t1"}""")),
        )
        server.stubFor(
            post(urlEqualTo("/repos/o/r/git/commits"))
                .withRequestBody(equalToJson("""{"message":"m","tree":"t1","parents":["5807d20"]}"""))
                .willReturn(aResponse().withStatus(201).withBody("""{"sha":"c1"}""")),
        )
        client.createCommit(77, "o", "r", "5807d20", mapOf("apps/web/app.yaml" to "a: 1"), "m") shouldBe "c1"
    }

    @Test
    fun `브랜치를 지우고 없으면 false, PR 은 열림·병합 여부를 준다`() {
        server.stubFor(delete(urlEqualTo("/repos/o/r/git/refs/heads/telos/connect/web")).willReturn(aResponse().withStatus(204)))
        server.stubFor(delete(urlEqualTo("/repos/o/r/git/refs/heads/telos/connect/none")).willReturn(aResponse().withStatus(422)))
        server.stubFor(
            get(urlEqualTo("/repos/o/r/pulls?head=o%3Atelos%2Fconnect%2Fweb&state=all&per_page=10")).willReturn(
                aResponse().withBody(
                    """[{"number":5,"html_url":"https://github.com/o/r/pull/5","state":"closed","merged_at":"2026-11-24T01:00:00Z",
                         "head":{"ref":"telos/connect/web"}},
                       {"number":4,"html_url":"https://github.com/o/r/pull/4","state":"closed","merged_at":null,"head":{"ref":"telos/connect/web"}}]""",
                ),
            ),
        )
        client.deleteBranch(77, "o", "r", "telos/connect/web") shouldBe true
        client.deleteBranch(77, "o", "r", "telos/connect/none") shouldBe false
        client.pullRequests(77, "o", "r", "telos/connect/web") shouldBe
            listOf(
                GitHubPullRequest(5, "https://github.com/o/r/pull/5", open = false, merged = true, head = "telos/connect/web"),
                GitHubPullRequest(4, "https://github.com/o/r/pull/4", open = false, merged = false, head = "telos/connect/web"),
            )
    }

    @Test
    fun `PR 을 만들면 번호와 주소를 주고, 열린 PR 목록은 브랜치 이름을 준다 (팀 등록, 문서 기준)`() {
        server.stubFor(
            post(urlEqualTo("/repos/o/telos-gitops/pulls"))
                .withRequestBody(equalToJson("""{"title":"t","head":"portal/register-tenant-team-a","base":"main","body":"b"}"""))
                .willReturn(
                    aResponse().withStatus(201).withBody("""{"number":12,"html_url":"https://github.com/o/telos-gitops/pull/12"}"""),
                ),
        )
        server.stubFor(
            get(urlEqualTo("/repos/o/telos-gitops/pulls?state=open&base=main&per_page=100")).willReturn(
                aResponse().withBody(
                    """[{"number":12,"html_url":"https://github.com/o/telos-gitops/pull/12","state":"open","merged_at":null,
                         "head":{"ref":"portal/register-tenant-team-a"}}]""",
                ),
            ),
        )
        client.openPullRequest(77, "o", "telos-gitops", "portal/register-tenant-team-a", "main", "t", "b") shouldBe
            GitHubPullRequest(
                12,
                "https://github.com/o/telos-gitops/pull/12",
                open = true,
                merged = false,
                head = "portal/register-tenant-team-a",
            )
        client.openPullRequests(77, "o", "telos-gitops", "main").single().head shouldBe "portal/register-tenant-team-a"
    }

    @Test
    fun `디렉토리 목록은 파일 이름만 주고, 없는 디렉토리는 null 이다`() {
        server.stubFor(
            get(urlEqualTo("/repos/o/telos-gitops/contents/tenants?ref=main")).willReturn(
                aResponse().withBody(
                    """[{"name":"platform.yaml","type":"file"},{"name":"team-a.yaml","type":"file"},{"name":"old","type":"dir"}]""",
                ),
            ),
        )
        server.stubFor(get(urlEqualTo("/repos/o/telos-gitops/contents/none?ref=main")).willReturn(aResponse().withStatus(404)))
        client.listFiles(77, "o", "telos-gitops", "tenants", "main") shouldBe listOf("platform.yaml", "team-a.yaml")
        client.listFiles(77, "o", "telos-gitops", "none", "main") shouldBe null
    }
}
