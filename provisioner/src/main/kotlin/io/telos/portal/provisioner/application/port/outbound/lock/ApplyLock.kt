package io.telos.portal.provisioner.application.port.outbound.lock

/** 잡은 적용 잠금. close 하면 놓는다. 놓는 일은 어댑터가 정하고, 두 번 불러도 되게 만든다 */
class ApplyLock(
    private val release: () -> Unit,
) : AutoCloseable {
    override fun close() = release()
}
