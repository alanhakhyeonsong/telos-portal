package io.telos.portal.delivery.application.port.outbound.reconcile

/** 테넌트 대조 드라이런 결과 요약. failure 가 있으면 그 단계에서 멈췄다 */
data class ReconcilePreview(
    /** 적용하면 바뀌는 것이 있다 */
    val changed: Boolean,
    val failure: ReconcilePreviewFailure?,
)

/** 대조가 멈춘 단계와 오류 코드. message 는 프로비저너가 쓴 문장이다(도구 원문을 넣지 않는다) */
data class ReconcilePreviewFailure(
    val step: String,
    val code: String,
    val message: String,
)
