-- 포털 감사 기록 (design.md §3.13.9: 사용자, 액션, TRN, 판정, 일치 정책, 요청 ID. 1년 보관, 5-5 P3).
-- 월 단위 범위 파티션(UTC). 파티션은 앱이 기동 때와 하루마다 이번 달·다음 달을 만들고 보관 기간이 지난 달을 지운다.
-- 기본 파티션은 파티션 생성이 늦었을 때 기록을 잃지 않으려는 안전망이다
CREATE TABLE audit_event (
    id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    request_id VARCHAR(64) NOT NULL,
    subject VARCHAR(64) NOT NULL,
    username VARCHAR(255) NOT NULL,
    action VARCHAR(80) NOT NULL,
    resource VARCHAR(300) NOT NULL,
    decision VARCHAR(30) NOT NULL,
    matched VARCHAR(500),
    policy_revision VARCHAR(20),
    CONSTRAINT audit_event_pk PRIMARY KEY (id, occurred_at)
) PARTITION BY RANGE (occurred_at);

CREATE INDEX audit_event_ix_time ON audit_event (occurred_at);
CREATE INDEX audit_event_ix_subject ON audit_event (subject, occurred_at);
CREATE INDEX audit_event_ix_request ON audit_event (request_id);

CREATE TABLE audit_event_default PARTITION OF audit_event DEFAULT;
