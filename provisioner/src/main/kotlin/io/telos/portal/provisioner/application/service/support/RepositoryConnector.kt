package io.telos.portal.provisioner.application.service.support

import io.telos.portal.provisioner.ProvisionerEnabled
import io.telos.portal.provisioner.application.port.outbound.crypto.SshKeyOutPort
import io.telos.portal.provisioner.application.port.outbound.scm.NewDeployKey
import io.telos.portal.provisioner.application.port.outbound.scm.ScmRepository
import io.telos.portal.provisioner.application.port.outbound.scm.ScmVendorOutPort
import io.telos.portal.provisioner.application.port.outbound.secrets.SecretsOutPort
import io.telos.portal.provisioner.application.service.step.StepChanges
import io.telos.portal.provisioner.domain.exception.ProvisionerErrorCode
import io.telos.portal.provisioner.domain.exception.ReconcileStepException
import org.springframework.stereotype.Component

/**
 * 저장소 연결 공통 (ADR 0022): App 설치 확인, main 보호 확인, deploy key 등록과 개인키 KV.
 * 넘겨받기: KV 에 개인키가 있으면 그 공개키가 등록됐는지만 본다(같은 저장소에 키가 둘 생기지 않게).
 */
@Component
@ProvisionerEnabled
class RepositoryConnector(
    private val scm: ScmVendorOutPort,
    private val secrets: SecretsOutPort,
    private val keys: SshKeyOutPort,
    private val settings: ProvisionerSettings,
) {
    /** 설치·보호 확인. 보호가 없고 예외 프로필이면 설명을 돌려준다 */
    fun check(url: String): Pair<ScmRepository, String?> {
        val repo = ScmRepository.fromUrl(url)
        scm.findInstallation(repo)
            ?: throw ReconcileStepException(ProvisionerErrorCode.SCM_APP_NOT_INSTALLED, "${repo.owner}/${repo.name} 에 프로비저너 App 이 없다")
        if (scm.isBranchProtected(repo, settings.gitopsBranch)) return repo to null
        if (settings.branchProtectionRequired) {
            throw ReconcileStepException(
                ProvisionerErrorCode.BRANCH_NOT_PROTECTED,
                "${repo.owner}/${repo.name} ${settings.gitopsBranch} 보호 없음",
            )
        }
        return repo to "${repo.name} ${settings.gitopsBranch} 보호 없음 (프로필 예외, design.md §3.13.10 E2)"
    }

    /**
     * deploy key 하나. keyField 는 KV 안 개인키 키 이름, trailingNewline 은 기존 소비자 계약(Ansible 임시 역할과 같은 바이트).
     * extra 는 개인키와 함께 KV 에 두는 값(Argo CD 저장소 type·url).
     */
    fun ensureDeployKey(
        repo: ScmRepository,
        kvPath: String,
        keyField: String,
        trailingNewline: Boolean,
        title: String,
        comment: String,
        readOnly: Boolean,
        extra: Map<String, String>,
        dryRun: Boolean,
        changes: StepChanges,
    ) {
        val kv = secrets.read(kvPath)
        val stored = kv?.get(keyField)
        if (stored == null) {
            if (!dryRun) {
                val pair = keys.generate(comment)
                val private = if (trailingNewline) pair.privateKey else pair.privateKey.trimEnd('\n')
                secrets.write(kvPath, extra + (keyField to private))
                scm.addDeployKey(repo, NewDeployKey(title, pair.publicKey, readOnly))
            }
            changes.created("deploy key $title, KV $kvPath")
            return
        }
        val public = keys.publicKeyOf(stored)
        if (scm.listDeployKeys(repo).none { it.publicKey.startsWith(public) }) {
            if (!dryRun) scm.addDeployKey(repo, NewDeployKey(title, public, readOnly))
            changes.created("deploy key $title 등록")
        }
        if (extra.any { (k, v) -> kv[k] != v }) {
            if (!dryRun) secrets.write(kvPath, kv + extra)
            changes.updated("KV $kvPath")
        }
    }
}
