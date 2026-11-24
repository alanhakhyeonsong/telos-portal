-- 배포 기록 (design.md §3.11.3, 5-5 P4). 커밋 하나가 한 환경에 닿기까지를 한 행으로 추적한다.
-- 상태는 앞으로만 간다(앱이 판단한다). version 은 이벤트 수신과 주기 조회가 같은 행을 동시에 고칠 때의 낙관적 잠금이다.
-- 보관 기간은 아직 정하지 않았다(행이 커밋 수만큼만 쌓인다). 정하면 감사 기록처럼 파티션을 검토한다
CREATE TABLE delivery_record (
    id UUID NOT NULL,
    tenant VARCHAR(63) NOT NULL,
    app VARCHAR(63) NOT NULL,
    environment VARCHAR(63) NOT NULL,
    commit_sha VARCHAR(40) NOT NULL,
    status VARCHAR(20) NOT NULL,
    build_number BIGINT,
    build_result VARCHAR(20),
    build_started_at TIMESTAMPTZ,
    build_finished_at TIMESTAMPTZ,
    image_digest VARCHAR(71),
    image_signed BOOLEAN,
    gitops_revision VARCHAR(40),
    gitops_applied_at TIMESTAMPTZ,
    sync_revision VARCHAR(40),
    sync_status VARCHAR(20),
    health_status VARCHAR(20),
    sync_observed_at TIMESTAMPTZ,
    first_seen_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT delivery_record_pk PRIMARY KEY (id),
    CONSTRAINT delivery_record_uk_key UNIQUE (tenant, app, environment, commit_sha)
);

-- 앱 상세 > 배포 추적 목록 (최근 것부터, 키셋 쪽 나누기)
CREATE INDEX delivery_record_ix_history ON delivery_record (tenant, app, environment, first_seen_at DESC, id DESC);
