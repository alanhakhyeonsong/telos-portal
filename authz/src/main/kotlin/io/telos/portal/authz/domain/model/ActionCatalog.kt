package io.telos.portal.authz.domain.model

/** 리소스 종류별로 화면이 판정하는 액션 (design.md §3.13.4 제품·액션 표, §3.13.5 버튼) */
object ActionCatalog {
    val PRODUCTS = listOf("repo", "build", "deploy", "image", "artifact", "quality", "runtime", "observe", "iam", "console", "platform")

    private val BY_TYPE =
        mapOf(
            "app" to
                listOf(
                    "repo:Read",
                    "repo:Connect",
                    "build:Read",
                    "build:Run",
                    "build:Cancel",
                    "deploy:Read",
                    "deploy:Rollback",
                    "deploy:Promote",
                    "image:Read",
                    "runtime:Read",
                    "runtime:ReadLogs",
                    "observe:ReadMetrics",
                    "observe:ReadLogs",
                    "observe:ReadTraces",
                ),
            "iam" to listOf("iam:Read", "iam:ManageBinding"),
            "console" to listOf("console:Read"),
            "platform" to listOf("platform:Read", "platform:Reconcile", "platform:RegisterTenant"),
        ).mapValues { (_, v) -> v.map(Action::parse) }

    fun forType(type: String): List<Action> = BY_TYPE[type].orEmpty()
}
