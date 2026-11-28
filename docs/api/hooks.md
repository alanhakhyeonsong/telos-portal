# 기계 API (`/hooks`)

도구가 포털에 이벤트를 보내는 API 다(5-5 P4). 사람·브라우저가 부르지 않는다. 출처는 셋이고 출처마다 토큰이 따로다. 배포 기록 이벤트 두 개는 delivery 모듈(`delivery/src/main/kotlin/io/telos/portal/delivery/adapter/event/restIn/`), 알림 수신은 observe 모듈(`observe/src/main/kotlin/io/telos/portal/observe/adapter/alert/restIn/`)에 있다. 인증은 실행 모듈 `portal-app` 의 보안 체인 `hooksChain` 과 `HookTokenFilter` 가 한다.

- 보안 체인 `hooksChain` 은 `telos.portal.delivery.enabled` 또는 `telos.portal.observe.enabled` 가 true 일 때 뜬다(`@Order(0)`, `securityMatcher("/hooks/**")`).
- 배포 기록 이벤트 컨트롤러는 `@DeliveryEnabled`(`telos.portal.delivery.enabled=true`), 실제 처리 유스케이스는 `@DeliveryPollEnabled`(`telos.portal.delivery.poll.enabled=true`)일 때 뜬다.
- 알림 수신 컨트롤러는 `@ObserveEnabled`(`telos.portal.observe.enabled=true`)일 때 뜬다. 지표 조회 설정(`prometheus-url`)과 관계없다.

오류 본문(problem+json)과 traceId 는 [공통 규약](README.md)을 따른다. 세션·CSRF 는 없다.

## 엔드포인트 요약

| 메서드 | 경로 | 출처(권한) | 성공 | 설명 |
|---|---|---|---|---|
| POST | `/hooks/delivery/ci-engine` | `ci-engine` = Jenkins Controller (`HOOK_CI_ENGINE`) | 204 | 빌드 이벤트 → 그 앱 배포 기록 즉시 조회 |
| POST | `/hooks/delivery/gitops-cd` | `gitops-cd` = Argo CD notifications (`HOOK_GITOPS_CD`) | 204 | 동기화 이벤트 → 그 앱 배포 기록 즉시 조회 |
| POST | `/hooks/observe/alertmanager` | `alerting` = Alertmanager (`HOOK_ALERTING`) | 204 | 알림 묶음 저장 |

## 인증

| 항목 | 값 |
|---|---|
| 헤더 | `Authorization: Bearer <토큰>` (접두사 `Bearer ` 대소문자·공백 하나 정확히) |
| 토큰 설정 키 | `telos.portal.hooks.ci-engine-token`, `telos.portal.hooks.gitops-cd-token`, `telos.portal.hooks.alerting-token` |
| 토큰 원본 | OpenBao `kv/platform/portal/webhook/<출처>`. 배포에서는 ExternalSecret 이 `/secrets` 에 파일로 넣고 configtree 로 읽는다(파일 이름 = 속성 이름). 로컬 개발은 `make portal-dev` 의 configtree |
| 비교 | 받은 값을 출처별 토큰과 상수 시간(`MessageDigest.isEqual`)으로 비교한다 |
| 빈 설정 | 값이 비어 있는 출처는 어떤 토큰도 맞지 않는다(그 경로는 늘 401) |
| 결과 | 맞는 출처의 권한 `HOOK_<출처>` 하나만 준다. 주체 이름은 `hook:<출처>` |

경로별 허용(`SecurityConfig.hooksChain`):

| 경로 | 필요한 권한 |
|---|---|
| `/hooks/delivery/ci-engine` | `HOOK_CI_ENGINE` |
| `/hooks/delivery/gitops-cd` | `HOOK_GITOPS_CD` |
| `/hooks/observe/alertmanager` | `HOOK_ALERTING` |
| 그 밖의 `/hooks/**` | 모두 거부 |

인증 결과(`HookApiTest`, `AlertWebhookApiTest` 로 확인):

| 요청 | 응답 |
|---|---|
| 토큰 없음, 틀린 토큰, `Bearer ` 가 아닌 형식 | 401 `UNAUTHENTICATED` |
| 다른 출처의 맞는 토큰 | 403 `ACCESS_DENIED` |
| 맞는 토큰으로 정해지지 않은 `/hooks/**` 경로 | 403 `ACCESS_DENIED` |

- 세션을 만들지 않는다(`STATELESS`, 응답에 `Set-Cookie` 없음). 요청 캐시도 끈다.
- 401·403 본문의 detail 은 BFF 와 같은 문구다(`ApiSecurityProblems`: "로그인이 필요합니다", "이 작업을 할 권한이 없습니다").

## 이벤트 처리 원칙 (배포 기록)

이벤트 본문의 상태(빌드 결과, 동기화 상태)는 받지도 쓰지도 않는다. 이벤트는 "이 앱을 지금 조회하라" 는 신호다. 상태는 앞으로만 가서 꾸민 이벤트를 그대로 반영하면 잘못된 상태가 영구히 남기 때문이다(design.md §3.11.3, `RefreshDeliveryInPort` KDoc).

1. 대상(팀·앱·환경)을 Job 경로 또는 Application 이름에서 다시 계산한다.
2. GitOps 도구(gitops-cd 역할, Argo CD)에서 그 앱의 Application 을 조회해 대상이 맞는지 확인한다. 대상이 아니면 아무것도 하지 않는다(`IGNORED`).
3. 대상의 기록을 주기 조회와 같은 `DeliveryReconciler` 로 도구의 실제 상태에 맞춘다: CI 배포 환경이면 Jenkins(ci-engine) 최근 빌드, Argo CD 동기화 리비전, GitHub(source-control) GitOps 저장소의 이미지 값 파일.
4. 같은 대상을 이미 조회 중이면 겹쳐 부르지 않는다(`COALESCED`). Argo CD 는 동기화 한 번에 이벤트를 여러 번 보낸다. 놓친 변화는 주기 조회가 맞춘다.

결과(`REFRESHED`, `COALESCED`, `IGNORED`)는 응답에 싣지 않는다. 셋 다 204 다. 조회는 요청 처리 안에서 동기로 끝난 뒤 204 를 준다.

## Jenkins 빌드 이벤트
`POST /hooks/delivery/ci-engine`

- 인증: 출처 `ci-engine` 토큰 (`HOOK_CI_ENGINE`)
- 요청 헤더: `Authorization: Bearer <토큰>`, `Content-Type: application/json`
- 요청 본문(`CiEngineEventRequest`):

| 필드 | 타입 | 필수 | 규칙 |
|---|---|---|---|
| `job` | string | 예 | Jenkins Job 경로 `<tenant>/<app>/<branch>`. 300자 이하, `/` 로 나눈 조각이 정확히 3개. tenant·app 은 RFC 1123 라벨 |

알려지지 않은 필드는 무시한다(코드 미확인: Jackson 의 알 수 없는 속성 처리 설정을 확인하지 않았다. 단 `{"nope":1}` 은 `job` 이 없어 400 이다).

```json
{ "job": "team-sample/hello/main" }
```

- 처리(`RefreshDeliveryUseCase.ciTarget`):
  - 조각 셋째(branch)가 `telos.portal.delivery.ci-branch`(배포 프로필 `main`)가 아니면 `IGNORED`.
  - Argo CD 에서 라벨 `telos.io/tenant=<tenant>,telos.io/app=<app>` 인 Application 들을 읽고, 그중 CI 배포 환경(`DeployEnvPolicy`: 라벨 `telos.io/deploy-env`, 없으면 설정 `ci-environment`)을 고른다. 없으면 `IGNORED`.
- 응답: 204, 본문 없음
- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `BAD_REQUEST` | 본문이 JSON 이 아니거나 `job` 이 없다(MVC) |
| 400 | `INVALID_IDENTIFIER` | Job 경로가 300자 초과·조각 수가 3이 아님, tenant·app 형식 |
| 401 | `UNAUTHENTICATED` | 토큰 없음·틀림 |
| 403 | `ACCESS_DENIED` | 다른 출처 토큰 |
| 404 | `NOT_FOUND` | delivery 모듈이 꺼져 컨트롤러가 없다(`hooksChain` 은 observe 만 켜도 뜬다) (코드 해석) |
| 405 | `METHOD_NOT_ALLOWED` | POST 가 아니다 |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | `Content-Type` 이 JSON 이 아니다 (코드 해석) |
| 500 | `INTERNAL_ERROR` | 도구(Argo CD·Jenkins·GitHub) 호출 실패. 아래 "CLAUDE.md 와 다른 점" |
| 503 | `TOOLS_DISABLED` | 주기 조회(`telos.portal.delivery.poll.enabled`)가 꺼져 유스케이스가 없다 |

보내는 쪽: telos-platform `pipeline-library` 의 `PortalEvents.notifyBuild()` 가 Jenkins Controller 에서 보호 브랜치 빌드만 보낸다. 주소는 Controller 환경 `TELOS_PORTAL_HOOK_URL`, 연결 3초·읽기 5초 타임아웃이고 실패해도 빌드를 실패시키지 않는다.

### 시퀀스: Jenkins 이벤트 → 배포 기록 갱신

```mermaid
sequenceDiagram
    participant J as "Jenkins Controller (ci-engine)"
    participant F as "HookTokenFilter / hooksChain"
    participant C as "DeliveryEventController"
    participant U as "RefreshDeliveryUseCase"
    participant A as "Argo CD (gitops-cd)"
    participant R as "DeliveryReconciler"
    participant G as "GitHub (source-control)"
    participant D as "PostgreSQL"

    J->>F: POST /hooks/delivery/ci-engine (Bearer 토큰, {"job":"team-sample/hello/main"})
    F->>F: 출처 토큰 상수 시간 비교 → HOOK_CI_ENGINE
    alt 토큰 없음·틀림
        F-->>J: 401 UNAUTHENTICATED
    else 다른 출처 토큰
        F-->>J: 403 ACCESS_DENIED
    end
    F->>C: 인증 통과
    C->>U: refresh(CiJob(job))
    U->>U: Job 경로 검사 (3조각, 300자), branch == ci-branch ?
    alt 배포 브랜치가 아님
        U-->>C: IGNORED
    else 배포 브랜치
        U->>A: Application 목록 (라벨 tenant, app)
        A-->>U: 환경별 동기화 상태
        U->>U: CI 배포 환경 선택, 이미 조회 중이면 COALESCED
        U->>R: reconcile(대상)
        R->>J: 최근 빌드 조회
        J-->>R: 빌드 번호·결과·이미지·배포 결과
        R->>G: 동기화 리비전의 이미지 값 파일
        G-->>R: 배포된 소스 커밋
        R->>D: 배포 기록 관찰 반영 (멱등)
        R-->>U: 바뀐 기록 수
        U-->>C: REFRESHED
    end
    C-->>J: 204 No Content
```

## Argo CD 동기화 이벤트
`POST /hooks/delivery/gitops-cd`

- 인증: 출처 `gitops-cd` 토큰 (`HOOK_GITOPS_CD`)
- 요청 헤더: `Authorization: Bearer <토큰>`, `Content-Type: application/json`
- 요청 본문(`GitOpsCdEventRequest`):

| 필드 | 타입 | 필수 | 규칙 |
|---|---|---|---|
| `application` | string | 예 | Argo CD Application 이름. RFC 1123 subdomain `^[a-z0-9]([-a-z0-9.]{0,251}[a-z0-9])?$` |

```json
{ "application": "team-sample-hello-alpha-kr1" }
```

- 처리: 이름으로 Application 하나를 Argo CD 에서 읽는다. 없거나, 포털 조회 계정 권한 밖이거나, 테넌트 앱 라벨(`telos.io/tenant`, `telos.io/app`, `telos.io/cluster-id`)·값 소스(`ref=values`)가 없으면 `IGNORED`. 있으면 위 원칙 3~4 와 같다.
- 응답: 204, 본문 없음
- 오류: Jenkins 이벤트와 같다. `INVALID_IDENTIFIER` 는 Application 이름 형식이다.

보내는 쪽: telos-gitops `clusters/<mgmt>/argocd/values.yaml` 의 notifications 웹훅 `telos-portal`. 본문 템플릿은 `{"application": "{{.app.metadata.name}}"}` 이고 트리거 `on-deployed`(동기화 성공 + Healthy, 동기화 작업 끝 시각마다 한 번)다.

## Alertmanager 알림 수신
`POST /hooks/observe/alertmanager`

- 인증: 출처 `alerting` 토큰 (`HOOK_ALERTING`)
- 요청 헤더: `Authorization: Bearer <토큰>`. 본문은 `Content-Type` 과 관계없이 바이트로 읽어 JSON 으로 해석한다.
- 본문 크기 상한: 256 KiB (262,144 바이트). `Content-Length` 가 상한보다 크면 읽기 전에, 없으면 상한+1 바이트까지만 읽고 넘으면 413 `PAYLOAD_TOO_LARGE`.
- 요청 본문: Alertmanager 웹훅 version 4 형식. 쓰는 필드만 읽고 나머지는 무시한다(`AlertmanagerWebhookRequest`).

| 필드 | 타입 | 필수 | 쓰는 방식 |
|---|---|---|---|
| `alerts` | array<Alert> | 예 | 없거나 null 이면 400 `INVALID_ALERT_PAYLOAD` |
| `alerts[].fingerprint` | string | 알림마다 | 소문자 16진수 16자. 아니면 그 알림만 건너뛴다 |
| `alerts[].status` | string | 알림마다 | `firing`·`resolved` (대소문자 무관). 아니면 건너뛴다 |
| `alerts[].startsAt` | string(ISO-8601) | 알림마다 | 해석 실패면 건너뛴다 |
| `alerts[].endsAt` | string(ISO-8601) | 아니오 | `0001-01-01…`(울리는 중)이면 null 로 둔다 |
| `alerts[].labels` | object | 알림마다 | `alertname` 이 비어 있으면 건너뛴다. 허용 목록 `alertname`(200자), `severity`, `cluster`, `namespace`, `job`, `pod`(253자)만 저장한다 |
| `alerts[].annotations` | object | 아니오 | `summary` 만 저장한다(1,000자) |

```json
{
  "version": "4",
  "status": "firing",
  "receiver": "telos-portal",
  "alerts": [
    {
      "status": "firing",
      "labels": { "alertname": "KubePodCrashLooping", "severity": "warning", "cluster": "alpha-kr1", "namespace": "app-team-sample-hello", "pod": "hello-7d9c5b6f4-abcde" },
      "annotations": { "summary": "Pod is crash looping." },
      "startsAt": "2026-11-28T01:25:00Z",
      "endsAt": "0001-01-01T00:00:00Z",
      "fingerprint": "3f2c1a9b8d7e6f50"
    }
  ]
}
```

- 처리(`AlertIntakeUseCase`, `JdbcAlertStoreAdapter`):
  - 알림마다 형식을 검사한다. 틀린 알림은 건너뛰고 나머지를 저장한다(Alertmanager 는 2xx 가 아니면 묶음 전체를 다시 보내므로 한 건 때문에 전체를 거부하지 않는다). 건너뛴 수는 경고 로그(`received`, `skipped`)에만 남는다.
  - 같은 묶음 안 같은 키는 뒤의 것을 쓴다.
  - 키 `(fingerprint, startsAt)` 로 멱등 upsert 한다. 재전송·해소 통지는 같은 행을 덮어쓴다(`status`, `ends_at`, 라벨, `summary`, `received_at`). `first_received_at` 은 처음 넣을 때만 쓴다. 같은 라벨 알림이 해소 뒤 다시 울리면 `startsAt` 이 달라 새 행이다.
  - 앱 알림은 `namespace = app-<tenant>-<app>` 으로, 그 밖은 플랫폼 알림으로 조회 때 나눈다(수신 때 나누지 않는다). 조회 API 는 [observe](observe.md#앱-알림-목록).
- 저장(`portal-app/src/main/resources/db/migration/V5__observe_alert.sql`): 테이블 `observe_alert`, 기본 키 `(fingerprint, starts_at)`, 색인 `(cluster, namespace, starts_at DESC)`, `(received_at)`.
- 보존 30일: `AlertRetentionScheduler` 가 하루 한 번(기동 뒤 `telos.portal.observe.retention.initial-delay`, 기본 7분) `received_at < 지금 - 30일` 인 행을 지운다. 실패하면 다음 날 다시 한다.
- 응답: 204, 본문 없음(저장·건너뜀 수를 알리지 않는다)
- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_ALERT_PAYLOAD` | JSON 이 아니다, `alerts` 가 없다 |
| 401 | `UNAUTHENTICATED` | 토큰 없음·틀림 |
| 403 | `ACCESS_DENIED` | 다른 출처 토큰 |
| 413 | `PAYLOAD_TOO_LARGE` | 본문 256 KiB 초과. detail `알림 본문이 너무 큽니다 (상한 262144 바이트)` |
| 500 | `INTERNAL_ERROR` | 저장소(DB) 실패. 예외를 삼키지 않아 Alertmanager 가 다시 보낸다 |

보내는 쪽: telos-gitops `clusters/<mgmt>/prometheus/values.yaml` 의 Alertmanager 수신자 `telos-portal`. `send_resolved: true`, 한 번에 `max_alerts: 50`(256 KiB 안에 들게), 토큰은 `credentials_file` 로 붙인다. `Watchdog` 은 보내지 않는다.

### 시퀀스: Alertmanager → 저장

```mermaid
sequenceDiagram
    participant AM as "Alertmanager (alerting)"
    participant F as "HookTokenFilter / hooksChain"
    participant C as "AlertWebhookController"
    participant U as "AlertIntakeUseCase"
    participant D as "PostgreSQL (observe_alert)"
    participant S as "AlertRetentionScheduler"

    AM->>F: POST /hooks/observe/alertmanager (Bearer 토큰, 알림 묶음)
    F->>F: 출처 토큰 상수 시간 비교 → HOOK_ALERTING
    alt 토큰 없음·틀림 / 다른 출처
        F-->>AM: 401 UNAUTHENTICATED / 403 ACCESS_DENIED
    end
    F->>C: 인증 통과
    C->>C: Content-Length 또는 읽은 바이트 > 256 KiB ?
    alt 상한 초과
        C-->>AM: 413 PAYLOAD_TOO_LARGE
    end
    C->>C: JSON 해석, alerts 있음 ?
    alt 형식 오류
        C-->>AM: 400 INVALID_ALERT_PAYLOAD
    end
    C->>U: receive(ReceiveAlertsCommand)
    U->>U: 알림마다 Alert.of (키 형식, 상태, alertname, 라벨 허용 목록), 틀린 건 건너뜀
    U->>D: insert ... on conflict (fingerprint, starts_at) do update (행마다)
    D-->>U: 반영
    U-->>C: stored, skipped
    C-->>AM: 204 No Content
    Note over S,D: 하루 한 번 delete from observe_alert where received_at < 지금-30일
```

## CLAUDE.md 와 다른 점

- CLAUDE.md §5-1 "기계 API" 는 "다른 출처 토큰은 403" 만 쓴다. 토큰이 없거나 틀리면 401 `UNAUTHENTICATED` 이고, 맞는 토큰이라도 정해지지 않은 `/hooks/**` 경로는 403 이다.
- 배포 기록 이벤트 처리 중 도구(Argo CD·Jenkins·GitHub) 호출이 실패하면 `core/common-http` 의 `ToolApiException` 이 `RefreshDeliveryUseCase` 에서 도메인 예외(`ToolApiFailedException`, 502 `TOOL_API_FAILED`)로 바뀌지 않는다. 다른 delivery 유스케이스는 바꾸지만 이 유스케이스와 컨트롤러는 바꾸지 않아 `PortalProblemHandler` 가 500 `INTERNAL_ERROR` 로 답한다 (코드 해석, 시험 없음). §5-1 의 "하위 도구 호출 실패는 502" 와 다르다.
- 알림 웹훅의 413 은 Spring `HttpStatus.CONTENT_TOO_LARGE`(413)다. 표와 같다.

## 소스

- `portal-app/src/main/kotlin/io/telos/portal/web/HookTokenFilter.kt`
- `portal-app/src/main/kotlin/io/telos/portal/web/SecurityConfig.kt` (`hooksChain`)
- `portal-app/src/main/kotlin/io/telos/portal/web/ApiSecurityProblems.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/event/restIn/DeliveryEventController.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/event/restIn/DeliveryEventRequests.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/application/port/inbound/refresh/RefreshDeliveryInPort.kt`, `RefreshModels.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/application/service/RefreshDeliveryUseCase.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/application/service/support/DeliveryReconciler.kt`, `DeployEnvPolicy.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/cd/argocdOut/ArgoCdSyncStateAdapter.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/alert/restIn/AlertWebhookController.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/alert/restIn/AlertWebhookRequests.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/application/service/AlertIntakeUseCase.kt`, `PurgeAlertsUseCase.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/alert/jdbcOut/JdbcAlertStoreAdapter.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/common/schedule/AlertRetentionScheduler.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/domain/model/Alert.kt`
- `portal-app/src/main/resources/db/migration/V5__observe_alert.sql`
- 시험: `portal-app/src/test/kotlin/io/telos/portal/web/HookApiTest.kt`, `AlertWebhookApiTest.kt`
