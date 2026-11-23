package io.telos.portal.provisioner.application.port.outbound

/** Git 저장소 원격 읽기 (원하는 상태의 원본, design.md §3.14.1). 구현은 Git 프로토콜(JGit)이고 벤더와 무관하다. */
interface GitRepositoryOutPort {
    /** 원격 브랜치의 파일 내용. 파일이 없으면 null */
    fun readFile(
        repo: RepositoryRef,
        path: String,
    ): String?

    /** 원격 브랜치에서 path 바로 아래 파일 이름. path 가 없으면 빈 목록 */
    fun listFiles(
        repo: RepositoryRef,
        path: String,
    ): List<String>

    /** 원격 브랜치에서 path 바로 아래 디렉토리 이름. path 가 없으면 빈 목록 */
    fun listDirectories(
        repo: RepositoryRef,
        path: String,
    ): List<String>
}

/** 저장소 주소(SSH 또는 HTTPS)와 브랜치 */
data class RepositoryRef(
    val url: String,
    val branch: String = "main",
)
