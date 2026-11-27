-- 알림 (계획 portal-observe-mgmt-delivery B3). Alertmanager 웹훅으로 받은 알림을 30일 둔다(결정 M4, 관측 저장소 보관과 같다).
-- 키는 Alertmanager fingerprint(라벨 집합 해시) + starts_at 이다. 재전송·해소 통지는 같은 행을 덮어쓴다.
-- 라벨은 허용 목록(alertname, severity, cluster, namespace, job, pod)만, annotations 은 summary 만 둔다.
-- 앱 알림은 namespace = 'app-<tenant>-<app>' 로 고른다(조회 때 정확히 비교한다). 그 밖은 플랫폼 알림이다
CREATE TABLE observe_alert (
    fingerprint VARCHAR(16) NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ,
    status VARCHAR(10) NOT NULL,
    alertname VARCHAR(200) NOT NULL,
    severity VARCHAR(253),
    cluster VARCHAR(253),
    namespace VARCHAR(253),
    job VARCHAR(253),
    pod VARCHAR(253),
    summary VARCHAR(1000),
    first_received_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT observe_alert_pk PRIMARY KEY (fingerprint, starts_at)
);

-- 앱 상세 > 관측 > 알림 (환경·앱 네임스페이스, 최근 것부터)
CREATE INDEX observe_alert_ix_scope ON observe_alert (cluster, namespace, starts_at DESC);
-- 30일 정리
CREATE INDEX observe_alert_ix_received ON observe_alert (received_at);
