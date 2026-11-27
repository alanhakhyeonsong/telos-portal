package io.telos.portal.observe.application.port.inbound.logs

/** 앱 로그 검색 (계획 portal-observe-mgmt-delivery C-7). 최신순. 인가(observe:ReadLogs)는 들어오는 어댑터가 먼저 한다 */
interface ObserveLogsInPort {
    /** 백엔드 실패는 ToolApiFailedException, 동시 상한은 ToolsBusyException */
    fun search(query: LogSearchQuery): LogPage
}
