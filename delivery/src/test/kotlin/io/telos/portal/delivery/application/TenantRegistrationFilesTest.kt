package io.telos.portal.delivery.application

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.telos.portal.authz.adapter.condition.celOut.CelConditionAdapter
import io.telos.portal.authz.adapter.policy.fileOut.FilePolicySourceAdapter
import io.telos.portal.authz.application.service.support.PolicyValidator
import io.telos.portal.delivery.application.service.support.TenantRegistrationFiles
import io.telos.portal.delivery.domain.model.BuildQuota
import io.telos.portal.delivery.domain.model.EnvironmentId
import io.telos.portal.delivery.domain.model.QuotaPreset
import io.telos.portal.delivery.domain.model.TenantId
import io.telos.portal.delivery.domain.model.TenantRegistration
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.dataformat.yaml.YAMLMapper
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * 등록 PR 파일이 실제 규칙을 만족하는지 (ADR 0032 결정 5). 규칙 원본은 telos-gitops schemas/tenant.schema.json 과 check-tenants.py 다.
 * 시험은 스키마 사본(test resources)을 이 스키마가 쓰는 키워드만 아는 작은 검사기로 읽는다(새 의존성 없이).
 * 검사기 자체는 telos-gitops 의 스키마 픽스처(valid 통과, invalid 거부)로 확인하고, 작업 공간에 telos-gitops 가 있으면 사본이 원본과 같은지 본다
 */
class TenantRegistrationFilesTest {
    private val yaml = YAMLMapper()
    private val schema: JsonNode = JsonMapper().readTree(resource("schemas/tenant.schema.json"))

    private fun resource(path: String): String = requireNotNull(javaClass.classLoader.getResource(path)) { "시험 자원이 없다: $path" }.readText()

    private fun registration(
        id: String = "team-order",
        displayName: String = "주문 \"팀\" \\ 1",
        targets: List<String> = listOf("alpha-kr1"),
        repository: Boolean = true,
        admins: List<String> = listOf("kim", "lee.p"),
    ) = TenantRegistration.of(
        id,
        displayName,
        "small",
        targets,
        repository,
        admins,
        "주문 서비스 이관\n두 번째 줄",
        listOf(QuotaPreset("small", BuildQuota("2", "2", "3Gi", "5Gi"))),
        listOf(EnvironmentId("alpha-kr1"), EnvironmentId("beta-kr1")),
        "alanhakhyeonsong",
    )

    @Test
    fun `생성한 테넌트 파일은 스키마와 파일 규칙을 만족한다 (저장소 사용, 미사용, 대상 생략, 42자 ID)`() {
        listOf(
            registration(),
            registration(repository = false),
            registration(targets = emptyList()),
            registration(id = "t" + "x".repeat(40) + "z", targets = listOf("alpha-kr1", "beta-kr1")),
        ).forEach { r ->
            val text = TenantRegistrationFiles.tenantFile(r)
            val doc = yaml.readTree(text)
            errors(doc, "${r.tenant}.yaml").shouldBeEmpty()
        }
    }

    @Test
    fun `테넌트 파일은 기존 팀 파일과 같은 필드 순서·값이고 표시 이름은 따옴표로 그대로 읽힌다`() {
        val r = registration()
        val text = TenantRegistrationFiles.tenantFile(r)
        text.lines().first() shouldContain "design.md §3.15, ADR 0008"
        text.lines().first() shouldContain "ADR 0032"
        val doc = yaml.readTree(text)
        doc.propertyNames().toList() shouldContainExactly listOf("id", "displayName", "build", "gitopsRepo", "deploy")
        doc["displayName"].asString() shouldBe "주문 \"팀\" \\ 1"
        doc["build"]["quota"]["pods"].asString() shouldBe "2"
        doc["gitopsRepo"].asString() shouldBe "git@github.com:alanhakhyeonsong/telos-gitops-team-order.git"
        doc["deploy"]["targetClusters"].values().map { it.asString() } shouldBe listOf("alpha-kr1")
        TenantRegistrationFiles.tenantFile(registration(repository = false, targets = emptyList())) shouldNotContain "gitopsRepo"
    }

    @Test
    fun `바인딩 파일은 팀 그룹 viewer 와 사람별 team-admin 이고 포털 정책 적재 규칙을 통과한다`(
        @TempDir dir: Path,
    ) {
        val r = registration()
        val text = TenantRegistrationFiles.bindingFile(r)
        val doc = yaml.readTree(text)
        doc["tenant"].asString() shouldBe "team-order"
        doc["metadata"]["name"].asString() shouldBe "team-order"
        doc["bindings"][0]["role"].asString() shouldBe "viewer"
        doc["bindings"][0]["subjects"][0]["name"].asString() shouldBe "tenant-team-order"
        doc["bindings"][1]["role"].asString() shouldBe "team-admin"
        doc["bindings"][1]["subjects"].values().map { it["kind"].asString() to it["name"].asString() } shouldBe
            listOf("User" to "kim", "User" to "lee.p")

        // 실제 정책 적재기(authz)가 읽고 규칙 위반이 없다. 역할은 이름만 맞춘 최소 정의다
        Files.writeString(dir.resolve("viewer.yaml"), role("viewer"))
        Files.writeString(dir.resolve("team-admin.yaml"), role("team-admin"))
        Files.writeString(dir.resolve("team-order.yaml"), text)
        val set = FilePolicySourceAdapter(dir).read()
        set.bindings.single().name shouldBe "team-order"
        PolicyValidator(CelConditionAdapter()).errors(set).shouldBeEmpty()
    }

    @Test
    fun `PR 은 정해진 제목과 요청자·사유·입력·다음 할 일을 담고, 파일은 허용된 두 경로뿐이다`() {
        val r = registration()
        TenantRegistrationFiles.title(r.tenant) shouldBe "feat(tenants): team-order 등록 (포털)"
        TenantRegistrationFiles.of(r).keys shouldBe setOf("tenants/team-order.yaml", "iam/bindings/team-order.yaml")
        TenantRegistrationFiles.branch(TenantId("team-order")) shouldBe "portal/register-tenant-team-order"
        TenantRegistrationFiles.tenantOf("portal/register-tenant-team-order") shouldBe "team-order"
        TenantRegistrationFiles.tenantOf("telos/connect/web") shouldBe null
        val body = TenantRegistrationFiles.body(r, "op\nInjected", "trace-1")
        body shouldContain "요청자: op_Injected"
        body shouldContain "주문 서비스 이관"
        body shouldContain "telos-gitops-team-order"
        body shouldContain "make provision TARGET=tenants/team-order DRY_RUN=false"
        body shouldContain "Keycloak 그룹 tenant-team-order"
        // main 보호를 시키지 않는다(CI 게시·Alpha 롤백이 main 에 바로 커밋한다. 2026-11-28 team-gopher PR 본문에서 발견)
        body shouldNotContain "main 을 보호한다"
    }

    @Test
    fun `작은 검사기는 telos-gitops 스키마 픽스처를 원본 검사기와 같게 판정한다`() {
        listOf("team-full", "team-min").forEach { name ->
            errors(yaml.readTree(resource("schemas/tests/valid/$name.yaml")), "$name.yaml").shouldBeEmpty()
        }
        listOf(
            "a234567890123456789012345678901234567890123",
            "bad-memory",
            "name-mismatch",
            "quota-missing",
            "repo-mismatch",
            "telos-reserved",
            "unknown-field",
            "Upper-Case",
        ).forEach { name -> errors(yaml.readTree(resource("schemas/tests/invalid/$name.yaml")), "$name.yaml").shouldNotBeEmpty() }
    }

    @Test
    fun `스키마 사본은 telos-gitops 원본과 같다 (작업 공간에 있을 때만)`() {
        val origin =
            Paths
                .get(System.getenv("TELOS_GITOPS_DIR") ?: "../../telos-gitops")
                .resolve("schemas/tenant.schema.json")
                .toAbsolutePath()
                .normalize()
        assumeTrue(Files.isRegularFile(origin), "telos-gitops 스키마가 없어 건너뛴다: $origin")
        JsonMapper().readTree(Files.readString(origin)) shouldBe schema
    }

    private fun role(name: String) =
        """
        apiVersion: iam.telos.io/v1
        kind: Role
        metadata: { name: $name }
        statements:
          - effect: Allow
            actions: ["repo:Read"]
            resources: ["trn:telos:*:*:app/*"]
        """.trimIndent()

    /** 스키마 위반 + check-tenants.py 파일 규칙(id = 파일 이름, gitopsRepo 이름 = telos-gitops-<id>) */
    private fun errors(
        doc: JsonNode,
        fileName: String,
    ): List<String> {
        val found = mutableListOf<String>()
        validate(schema, doc, "", found)
        val id = doc.path("id").asString("")
        if (id != fileName.removeSuffix(".yaml")) found += "id 가 파일 이름과 다르다"
        doc.path("gitopsRepo").takeIf { it.isString }?.let {
            if (!it.asString().endsWith("/telos-gitops-$id.git")) found += "gitopsRepo 저장소 이름이 telos-gitops-$id 가 아니다"
        }
        return found
    }

    /** 이 스키마가 쓰는 키워드만 본다: type, required, properties, additionalProperties, pattern, not.pattern, 길이, items, enum */
    private fun validate(
        s: JsonNode,
        v: JsonNode,
        at: String,
        found: MutableList<String>,
    ) {
        when (s.path("type").asString("")) {
            "object" -> {
                if (!v.isObject) return run { found += "$at: object 가 아니다" }
                s
                    .path("required")
                    .values()
                    .map { it.asString() }
                    .filterNot { v.has(it) }
                    .forEach { found += "$at/$it: 필수" }
                val props = s.path("properties")
                v.propertyNames().forEach { k ->
                    if (props.has(k)) {
                        validate(props[k], v[k], "$at/$k", found)
                    } else if (s.path("additionalProperties").let { it.isBoolean && !it.asBoolean() }) {
                        found += "$at/$k: 모르는 필드"
                    }
                }
            }
            "array" -> {
                if (!v.isArray) return run { found += "$at: array 가 아니다" }
                val items = v.values().toList()
                if (items.size < s.path("minItems").asInt(0)) found += "$at: 항목 수 부족"
                if (s.path("uniqueItems").asBoolean(false) && items.distinct().size != items.size) found += "$at: 중복"
                items.forEachIndexed { i, item -> validate(s.path("items"), item, "$at/$i", found) }
            }
            "string" -> {
                if (!v.isString) return run { found += "$at: string 이 아니다" }
                val text = v.asString()
                val length = text.codePointCount(0, text.length)
                s.path("pattern").takeIf { it.isString }?.let { if (!Regex(it.asString()).containsMatchIn(text)) found += "$at: pattern" }
                s.path("not").path("pattern").takeIf { it.isString }?.let {
                    if (Regex(it.asString()).containsMatchIn(text)) found += "$at: not.pattern"
                }
                if (s.has("minLength") && length < s["minLength"].asInt()) found += "$at: minLength"
                if (s.has("maxLength") && length > s["maxLength"].asInt()) found += "$at: maxLength"
                if (s.has("enum") && s["enum"].values().none { it.asString() == text }) found += "$at: enum"
            }
        }
    }
}
