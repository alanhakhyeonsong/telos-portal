package io.telos.portal.authz.adapter.policy.fileOut

import io.telos.portal.authz.AuthzPolicyEnabled
import io.telos.portal.authz.application.port.outbound.policy.PolicySourceOutPort
import io.telos.portal.authz.domain.exception.InvalidPolicyException
import io.telos.portal.authz.domain.model.ActionPattern
import io.telos.portal.authz.domain.model.Binding
import io.telos.portal.authz.domain.model.Effect
import io.telos.portal.authz.domain.model.Grant
import io.telos.portal.authz.domain.model.Policy
import io.telos.portal.authz.domain.model.PolicySet
import io.telos.portal.authz.domain.model.Role
import io.telos.portal.authz.domain.model.Statement
import io.telos.portal.authz.domain.model.Subject
import io.telos.portal.authz.domain.model.SubjectKind
import io.telos.portal.authz.domain.model.TenantId
import io.telos.portal.authz.domain.model.TrnPattern
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.dataformat.yaml.YAMLMapper
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readBytes

/**
 * 디렉토리의 *.yaml 을 모두 읽어 kind 로 나눈다 (Role, Policy, PolicyBinding). 하위 디렉토리 구조에 기대지 않는다:
 * ConfigMap 마운트는 평평하고(..data 링크 아래 키 = 파일 이름), 작업 사본은 roles/·policies/·bindings/ 로 나뉜다.
 * ConfigMap 마운트의 숨은 항목(..data, ..<타임스탬프>)은 건너뛴다. kind 가 PolicyTest 인 회귀 기대값 파일도 건너뛴다.
 * revision 은 파일 이름과 내용을 정렬해 만든 SHA-256 앞 12자리다
 */
@Component
@AuthzPolicyEnabled
class FilePolicySourceAdapter(
    @param:Value("\${telos.portal.authz.policy-dir}") private val dir: Path,
) : PolicySourceOutPort {
    private val yaml: ObjectMapper = YAMLMapper()

    override fun read(): PolicySet {
        if (!Files.isDirectory(dir)) throw InvalidPolicyException("정책 디렉토리가 없다: $dir")
        val files =
            Files
                .walk(dir)
                .use { s ->
                    s
                        .filter { it.isRegularFile() && it.extension in setOf("yaml", "yml") }
                        .filter { p -> dir.relativize(p).none { it.name.startsWith("..") } }
                        .toList()
                }.sortedBy { it.name }
        if (files.isEmpty()) throw InvalidPolicyException("정책 파일이 없다: $dir")
        val digest = MessageDigest.getInstance("SHA-256")
        val roles = mutableMapOf<String, Role>()
        val policies = mutableMapOf<String, Policy>()
        val bindings = mutableListOf<Binding>()
        for (f in files) {
            val bytes = f.readBytes()
            digest.update(f.name.toByteArray())
            digest.update(bytes)
            val doc = parse(f, bytes)
            val where = "${f.name}: "
            when (val kind = doc.text("kind")) {
                "Role" -> role(doc, where).also { put(roles, it.name, it, where) }
                "Policy" -> policy(doc, where).also { put(policies, it.name, it, where) }
                "PolicyBinding" -> bindings += binding(doc, where)
                "PolicyTest" -> Unit
                else -> throw InvalidPolicyException("${where}알 수 없는 kind: $kind")
            }
        }
        if (bindings.map { it.name }.toSet().size != bindings.size) throw InvalidPolicyException("바인딩 이름이 겹친다")
        val revision = digest.digest().joinToString("") { "%02x".format(it) }.take(REVISION_LENGTH)
        return PolicySet(revision, roles, policies, bindings)
    }

    private fun parse(
        f: Path,
        bytes: ByteArray,
    ): JsonNode {
        val doc =
            try {
                yaml.readTree(bytes)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: RuntimeException,
            ) {
                throw InvalidPolicyException("${f.name}: YAML 이 아니다 (${e.javaClass.simpleName})")
            }
        if (doc == null || !doc.isObject) throw InvalidPolicyException("${f.name}: 문서가 비었다")
        if (doc.text("apiVersion") != API_VERSION) throw InvalidPolicyException("${f.name}: apiVersion 은 $API_VERSION 이어야 한다")
        return doc
    }

    private fun <T> put(
        map: MutableMap<String, T>,
        name: String,
        value: T,
        where: String,
    ) {
        if (map.putIfAbsent(name, value) != null) throw InvalidPolicyException("${where}이름 $name 이 겹친다")
    }

    private fun role(
        doc: JsonNode,
        where: String,
    ) = Role(name(doc, where), doc.text("inherits"), statements(doc, where))

    private fun policy(
        doc: JsonNode,
        where: String,
    ) = Policy(name(doc, where), statements(doc, where))

    private fun binding(
        doc: JsonNode,
        where: String,
    ): Binding {
        val tenant =
            doc.text("tenant")?.let { TenantId.parseOrNull(it) ?: throw InvalidPolicyException("${where}tenant 형식이 틀렸다: $it") }
        val grants =
            doc.list("bindings", where).map { g ->
                Grant(
                    role = g.text("role"),
                    policies = g.optList("policies").map { it.asString() },
                    subjects =
                        g.optList("subjects").map { s ->
                            val kind =
                                when (s.text("kind")) {
                                    "Group" -> SubjectKind.GROUP
                                    "User" -> SubjectKind.USER
                                    else -> throw InvalidPolicyException("${where}subject kind 는 Group 이나 User 다")
                                }
                            Subject(kind, s.text("name") ?: throw InvalidPolicyException("${where}subject 에 name 이 없다"))
                        },
                )
            }
        return Binding(name(doc, where), tenant, grants)
    }

    private fun statements(
        doc: JsonNode,
        where: String,
    ) = doc.list("statements", where).map { st ->
        val effect =
            when (st.text("effect")) {
                "Allow" -> Effect.ALLOW
                "Deny" -> Effect.DENY
                else -> throw InvalidPolicyException("${where}effect 는 Allow 나 Deny 다")
            }
        val actions = st.list("actions", where).map { ActionPattern.parse(it.asString()) }
        val resources = st.list("resources", where).map { TrnPattern.parse(it.asString()) }
        Statement(effect, actions, resources, st.text("condition"))
    }

    private fun name(
        doc: JsonNode,
        where: String,
    ) = doc.get("metadata")?.text("name")?.takeIf { NAME.matches(it) }
        ?: throw InvalidPolicyException("${where}metadata.name 이 없거나 형식이 틀렸다")

    private fun JsonNode.text(field: String): String? = get(field)?.takeIf { it.isString }?.asString()

    private fun JsonNode.optList(field: String): List<JsonNode> = get(field)?.takeIf { it.isArray }?.toList() ?: emptyList()

    private fun JsonNode.list(
        field: String,
        where: String,
    ): List<JsonNode> = optList(field).takeIf { it.isNotEmpty() } ?: throw InvalidPolicyException("${where}$field 가 없거나 비었다")

    private companion object {
        const val API_VERSION = "iam.telos.io/v1"
        const val REVISION_LENGTH = 12
        val NAME = Regex("^[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?$")
    }
}
