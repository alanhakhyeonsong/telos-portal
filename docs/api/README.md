# Portal API 명세

포털 BE(`portal-api`)가 제공하는 API 의 공통 규약과 엔드포인트 목록이다. 규약의 결정 원본은 ADR 0023(API 응답 규약), ADR 0031(TRN 논리 환경), `telos-platform/docs/design.md` §3.11·§3.13 이다.

- 기준 시점: 2026-11-28 (`main`)
- 계약 원본은 코드다. OpenAPI 문서는 `portal-local` 프로필(`make portal-dev`)에서만 켜지고(`/v3/api-docs`, `/swagger-ui.html`, 로그인 필요), 사본이 `frontend/openapi/portal-api.json` 에 있다. 문서에는 `/api` 경로만 실린다.
- 손으로 부를 때는 `http/*.http`(IntelliJ HTTP Client)를 쓴다.

## 모듈 문서

| 문서 | 경로 접두사 | 내용 |
|---|---|---|
| [authz](authz.md) | `/api/me`, `/api/teams/{team}/members` | 신원, 권한 조회, 팀 구성원, 인가 판정 |
| [delivery](delivery.md) | `/api/apps`, `/api/teams/{team}/apps/...`, `/api/platform/tenants...` | 앱 목록, 빌드, 이미지, 배포 기록, 롤백, 저장소 연결, 팀 등록 |
| [runtime](runtime.md) | `.../environments/{environment}/runtime` | 런타임 상태, Pod 로그 SSE |
| [observe](observe.md) | `.../environments/{environment}/observe`, `/api/platform/alerts` | 지표, 로그, 트레이스, 알림, 배포 전후 비교 |
| [provisioner](provisioner.md) | `.../apps/{app}/reconcile`, `/api/platform/.../reconcile`, `/internal/provisioner` | 앱·운영 대조, 프로비저너 관리 API |
| [hooks](hooks.md) | `/hooks/**` | 도구 이벤트·알림 수신 (기계 API) |

## 엔드포인트 한눈에 보기

`{scope}` 는 `/api/teams/{team}/apps/{app}/environments/{environment}` 의 줄임이다.

| 메서드 | 경로 | 모듈 | 성공 |
|---|---|---|---|
| GET | `/api/me` | authz | 200 |
| GET | `/api/me/permissions` | authz | 200 |
| GET | `/api/teams/{team}/members` | authz | 200 |
| GET | `/api/apps` | delivery | 200 |
| POST | `/api/teams/{team}/apps` | delivery | [delivery](delivery.md) 참고 |
| GET | `/api/teams/{team}/apps/{app}/connection` | delivery | 200 |
| GET | `/api/teams/{team}/apps/{app}/builds` | delivery | 200 |
| POST | `/api/teams/{team}/apps/{app}/builds` | delivery | [delivery](delivery.md) 참고 |
| GET | `/api/teams/{team}/apps/{app}/builds/source` | delivery | 200 |
| GET | `/api/teams/{team}/apps/{app}/builds/queue/{queueId}` | delivery | 200 |
| POST | `/api/teams/{team}/apps/{app}/builds/{number}/stop` | delivery | [delivery](delivery.md) 참고 |
| GET | `/api/teams/{team}/apps/{app}/builds/{number}/log` | delivery | 200 |
| GET | `/api/teams/{team}/apps/{app}/images` | delivery | 200 |
| GET | `{scope}/deliveries` | delivery | 200 |
| GET | `{scope}/deliveries/{commitSha}` | delivery | 200 |
| POST | `{scope}/rollback` | delivery | 202 |
| GET | `{scope}/rollout` | delivery | 200 |
| POST | `{scope}/rollout/actions` | delivery | 200 |
| PUT | `/api/teams/{team}/apps/{app}/strategy` | delivery | 202 |
| GET | `/api/platform/tenants` | delivery | 200 |
| POST | `/api/platform/tenants` | delivery | [delivery](delivery.md) 참고 |
| GET | `/api/platform/tenants/{tenant}/registration` | delivery | 200 |
| GET | `/api/platform/tenant-registration/options` | delivery | 200 |
| GET | `{scope}/runtime` | runtime | 200 |
| GET | `{scope}/runtime/pods/{pod}/log` | runtime | 200 (SSE) |
| GET | `{scope}/observe/panels` | observe | 200 |
| GET | `{scope}/observe/metrics/{panel}` | observe | 200 |
| GET | `{scope}/observe/deliveries/{commitSha}/comparison` | observe | 200 |
| GET | `{scope}/observe/logs` | observe | 200 |
| GET | `{scope}/observe/traces` | observe | 200 |
| GET | `{scope}/observe/traces/{traceId}` | observe | 200 |
| GET | `{scope}/observe/alerts` | observe | 200 |
| GET | `/api/platform/alerts` | observe | 200 |
| POST | `/api/teams/{team}/apps/{app}/reconcile` | provisioner | 200 |
| POST | `/api/platform/tenants/{tenant}/reconcile` | provisioner | 200 (실패 있으면 422) |
| POST | `/api/platform/tenants/{tenant}/apps/{app}/reconcile` | provisioner | 200 (실패 있으면 422) |
| POST | `/api/platform/reconcile` | provisioner | 200 (실패 있으면 422) |
| POST | `/internal/provisioner/tenants/{tenant}` | provisioner (관리 API) | 200 (실패 있으면 422) |
| POST | `/internal/provisioner/tenants/{tenant}/apps/{app}` | provisioner (관리 API) | 200 (실패 있으면 422) |
| POST | `/internal/provisioner/all` | provisioner (관리 API) | 200 (실패 있으면 422) |
| POST | `/hooks/delivery/ci-engine` | delivery (기계 API) | 204 |
| POST | `/hooks/delivery/gitops-cd` | delivery (기계 API) | 204 |
| POST | `/hooks/observe/alertmanager` | observe (기계 API) | 204 |

그 밖의 경로: `/oauth2/authorization/keycloak`(로그인 시작), `/login/oauth2/code/keycloak`(콜백), `POST /logout`, `/healthz`, `/readyz`, 그리고 `portal-local` 프로필에서만 켜지는 `/v3/api-docs`·`/swagger-ui.html`(로그인 필요). 이 밖은 모두 거부한다.

## 인증과 세션

| 호출자 | 경로 | 인증 | 상태를 바꾸는 요청 |
|---|---|---|---|
| 브라우저 (portal-web) | `/api/**` | 세션 쿠키 `TELOS_SESSION` (HttpOnly, Secure, SameSite=Lax, 8시간) | CSRF 헤더 `X-XSRF-TOKEN` = 쿠키 `XSRF-TOKEN` 값 |
| 도구 (Jenkins, Argo CD, Alertmanager) | `/hooks/**` | 출처별 토큰. [hooks](hooks.md) | CSRF 없음 |
| portal-api → portal-provisioner | `/internal/provisioner/**` | `Authorization: Bearer <projected SA 토큰>` (audience `telos-provisioner`), TokenReview | CSRF 없음 |

- 미인증 `/api` 요청은 401 problem+json 이다. 로그인 페이지로 리다이렉트하지 않는다. `/api` 밖 경로에 로그인하지 않은 브라우저가 오면 Keycloak 로 302 한다.
- 로그아웃 뒤 `/api` POST 는 CSRF 쿠키가 지워져 401 이 아니라 403 `CSRF_INVALID` 다. FE 는 `GET /api/me` 로 토큰을 새로 받아 한 번만 다시 보낸다.
- 로그아웃은 `POST /logout` + `Accept: application/json` 이면 200 `{"redirectUrl": "<Keycloak end-session 주소>"}` 를 준다(fetch 는 Keycloak 으로 가는 302 를 따라가지 못한다).

## 인가

```mermaid
flowchart LR
    req["요청 (경로 변수)"] --> vo["모듈 VO 검사 (TenantId, AppName, EnvironmentId)"]
    vo -->|"형식 오류"| e400["400 INVALID_IDENTIFIER"]
    vo --> env["환경 대응표 telos.portal.environments (CLUSTER_ID → 논리 환경)"]
    env -->|"없음"| e404env["404 ENVIRONMENT_NOT_FOUND"]
    env --> trn["ResourceNames 로 TRN 생성"]
    trn --> guard["AccessGuard.require(user, action, trn)"]
    guard -->|"다른 팀"| e404["404 NOT_FOUND"]
    guard -->|"자기 팀, 권한 없음"| e403["403 ACCESS_DENIED"]
    guard -->|"허용"| uc["UseCase"]
    guard -.->|"모든 판정"| audit[("audit_event")]
```

- 리소스 이름은 TRN `trn:telos:<논리 환경>:<팀>:<리소스>` 이다(예: `trn:telos:alpha:team-sample:app/hello`). 환경 자리는 논리 환경(`mgmt`, `alpha`, `beta`, `prod`)이고 경로의 CLUSTER_ID(`alpha-kr1`)는 대응표로 바꾼다(ADR 0031).
- 다른 팀 리소스는 없는 것과 같은 404 다(존재를 알리지 않는다). 자기 팀 리소스에서 권한이 없으면 403 이다.
- 모든 `/api` 응답에 헤더 `X-Telos-Policy-Revision` 이 붙는다. 값이 바뀌면 FE 는 `GET /api/me/permissions` 를 다시 부른다.
- 화면에서 버튼을 숨기는 것은 보안 통제가 아니다. BE 가 매 요청에서 다시 판정한다.

## 성공 응답

- 봉투(`{data, error}`) 없이 리소스를 그대로 준다.
- 생성은 201 + `Location`, 비동기 접수는 202 + 상태 조회 주소(`Location`), 본문 없는 성공은 204 다.
- 필드는 camelCase, 시각은 ISO-8601 UTC 문자열, 열거 값은 UPPER_SNAKE_CASE 다. 식별자(TRN, 액션 `deploy:Rollback`, 팀 ID)는 원래 표기다.
- 목록 필드는 null 대신 빈 배열이다. 값이 없는 단일 필드는 null 로 두고 생략하지 않는다.
- 모든 응답(성공 포함)에 `X-Trace-Id` 헤더가 있다.

## 목록 (커서)

```json
{
  "items": [ { "...": "..." } ],
  "nextCursor": "eyJ0IjoiMjAyNi0xMS0yN1QxMDowMDowMFoiLCJpIjo0Mn0"
}
```

| 요청 파라미터 | 규칙 |
|---|---|
| `limit` | 기본 20, 1~100. 범위 밖은 400 `INVALID_PAGE_REQUEST`. 예외: 관측 로그 검색(기본 100, 최대 500), 트레이스 목록(기본·최대 50, 커서 없음). [observe](observe.md) |
| `cursor` | 앞 응답의 `nextCursor` 를 그대로. 서버만 해석한다. 틀리면 400 `INVALID_PAGE_REQUEST` |

- 마지막 쪽이면 `nextCursor` 가 null 이다. 전체 개수는 주지 않는다(하나 더 읽어 다음 쪽을 판정한다).
- 정렬은 API 마다 하나로 고정이고 모듈 문서에 적는다.

## 스트림 (SSE)

빌드 로그와 Pod 로그는 `text/event-stream` 이다.

```text
event: log
id: 1024
data: {"text":"Started by user ...\n"}

event: end
data: {"reason":"COMPLETED","next":null}
```

- 이벤트 이름으로 종류를 나누고 본문은 JSON 이다(줄바꿈이 SSE 프레임을 깨지 않게).
- 빌드 로그: `id` 는 다음 위치다. 끊기면 `Last-Event-ID` 로 이어 받는다. 끝은 `end` 이벤트(`reason`, `next`)다.
- Pod 로그: `id` 를 보내지 않고 이어 받기를 지원하지 않는다. `end` 에는 `reason` 만 있다.
- 이벤트 이름과 `reason` 값은 모듈 문서([delivery](delivery.md), [runtime](runtime.md))에 있다.
- 오류(없음, 권한, 도구 실패)는 스트림을 열기 전에 problem+json 으로 답한다.
- 한 스트림은 최대 15분이다. 동시 스트림 상한을 넘으면 503 `TOOLS_BUSY`.

## 오류 본문

모든 오류는 RFC 9457 `application/problem+json` 하나다. 보안 필터, MVC 표준 예외, 도메인 모듈 예외, 컨테이너 오류 디스패치(`/error`) 어디서 나든 같다.

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "TRN 형식이 아니다: arn:aws:s3:::bucket",
  "instance": "/api/me/permissions",
  "code": "INVALID_RESOURCE",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

| 필드 | 설명 |
|---|---|
| `code` | UPPER_SNAKE_CASE. 화면은 이것으로 분기한다 |
| `detail` | 한국어 문장. 5xx 는 고정 문구(원문은 로그) |
| `traceId` | 응답 헤더 `X-Trace-Id`, 로그 MDC 와 같은 값. 추적이 켜진 실행에서는 OpenTelemetry 트레이스 ID |
| 확장 필드 | 코드에 따라 붙는다: `errors`(`VALIDATION_FAILED`, `[{field, message}]`), `holder`(`RECONCILE_IN_PROGRESS`), `pullRequestUrl`(`REGISTRATION_IN_PROGRESS`), `conflictingTenant`(`TENANT_ID_CONFLICT`) |

- 도구 오류 원문은 응답에 싣지 않는다. 502 의 detail 은 역할 이름과 HTTP 상태(`ci-engine 호출에 실패했습니다 (HTTP 503)`)이거나 고정 문구다.
- 예외: 대조 API 의 단계 실패는 problem+json 이 아니라 대조 보고서(422)로 준다. [provisioner](provisioner.md) 참고.

## 오류 코드

모듈 오류 코드 enum(`*ErrorCode`)과 처리기의 매핑에서 뽑았다.

| 상태 | code | 모듈 | 언제 |
|---|---|---|---|
| 400 | `INVALID_IDENTIFIER` | delivery, runtime, observe, provisioner | 팀·앱·환경·커밋 등 경로 식별자 형식이 틀렸다. 운영 대조는 인가보다 먼저 검사한다 |
| 400 | `INVALID_RESOURCE` | authz | TRN 형식이 틀렸다. authz 경로(`/api/teams/{team}/members`)의 팀 형식 오류도 이 코드다 |
| 400 | `INVALID_PAGE_REQUEST` | 공통 | 목록 `limit`·`cursor` |
| 400 | `INVALID_TIME_RANGE`, `INVALID_FILTER` | observe | 조회 시간 범위, 로그·트레이스 필터 |
| 400 | `INVALID_ALERT_PAYLOAD` | observe | 알림 웹훅 본문 |
| 400 | `CONNECT_REQUEST_INVALID` | delivery | 저장소 연결 값 |
| 400 | `VALIDATION_FAILED` | delivery | 팀 등록 입력 (확장 필드 `errors`) |
| 400 | `ROLLOUT_REQUEST_INVALID` | delivery | 점진 배포 요청 값(action, strategy, preset)이 허용 값이 아니다 |
| 400 | `BAD_REQUEST` | 공통 | MVC 파라미터·본문 형식 |
| 401 | `UNAUTHENTICATED` | 공통 | 로그인 없음, 기계 API 토큰이 없거나 틀림 |
| 401 | `INVALID_IDENTITY` | authz | 그룹 클레임은 있는데 subject·사용자 이름이 빠졌다 |
| 403 | `ACCESS_DENIED` | authz, 공통 | 자기 팀 리소스인데 권한이 없다, 다른 출처의 기계 API 토큰이나 정해지지 않은 `/hooks/**` 경로, 로그인한 사용자의 포털 API 밖 경로 |
| 403 | `CSRF_INVALID` | 공통 | CSRF 토큰이 없거나 틀렸다 |
| 404 | `NOT_FOUND` | authz, 공통 | 없다, 또는 다른 팀 리소스다 |
| 404 | `ENVIRONMENT_NOT_FOUND` | authz, runtime | 환경 대응표에 없는 CLUSTER_ID |
| 404 | `APP_NOT_FOUND`, `BUILD_NOT_FOUND`, `DELIVERY_NOT_FOUND`, `CONNECTION_NOT_FOUND`, `TENANT_NOT_FOUND` | delivery | 대상이 없다 |
| 404 | `POD_NOT_FOUND` | runtime | 앱 네임스페이스에 그 Pod 가 없다 |
| 404 | `PANEL_NOT_FOUND`, `TRACE_NOT_FOUND`, `DELIVERY_NOT_FOUND` | observe | 대상이 없다 |
| 404 | `TENANT_NOT_FOUND` | provisioner | 카탈로그에 테넌트가 없다 |
| 405·406·415 | HTTP 상태 이름 | 공통 | 메서드·응답 형식·본문 형식 |
| 409 | `CONCURRENT_UPDATE` | delivery | 배포 기록 낙관적 잠금 충돌 |
| 409 | `NO_ROLLBACK_TARGET`, `ROLLBACK_CONFLICT` | delivery | 되돌릴 대상이 없다, 다른 변경과 충돌 |
| 409 | `APP_ALREADY_CONNECTED`, `CONNECT_IN_PROGRESS`, `GITOPS_REPOSITORY_MISSING` | delivery | 저장소 연결 선행 조건 |
| 409 | `TENANT_EXISTS`, `REGISTRATION_IN_PROGRESS`, `TENANT_ID_CONFLICT`, `TENANT_ID_RESERVED` | delivery | 팀 등록 선행 조건 |
| 409 | `ROLLOUT_STATE_CONFLICT`, `ROLLOUT_IN_PROGRESS`, `ROLLOUT_SCALE_DOWN_PENDING` | delivery | 지금 Rollout 상태에서 그 동작을 할 수 없다, Rollout 이 진행 중이라 전략을 바꿀 수 없다, 롤링 전환 전에 이전 버전 Pod 가 아직 정리되지 않았다 (ADR 0035) |
| 409 | `NOT_DEPLOYED` | observe | 비교할 배포가 아직 환경에 닿지 않았다 |
| 409 | `RECONCILE_IN_PROGRESS` | provisioner | 다른 대조 적용이 진행 중. Lease 충돌이면 확장 필드 `holder`(`pod:<이름>`, `local:<사용자>`)가 붙고, 같은 실행 안의 겹침이면 없다 |
| 409 | `APP_OWNER_MISMATCH`, `BUILD_NAMESPACE_NOT_READY`, `CI_ENGINE_NOT_READY`, `SCM_APP_NOT_INSTALLED`, `BRANCH_NOT_PROTECTED` | provisioner | 대조 단계 선행 조건 (대조 보고서의 `failure.code` 로도 나간다) |
| 413 | `PAYLOAD_TOO_LARGE` | observe | 알림 웹훅 본문 256 KiB 초과 |
| 422 | `SOURCE_REPOSITORY_INVALID` | provisioner | 원하는 상태의 소스 저장소 값이 규칙에 어긋난다 |
| 422 | `STRATEGY_NOT_SUPPORTED` | delivery | 워크로드 종류가 그 배포 전략을 지원하지 않는다(블루그린·카나리는 service 만) |
| 422 | `CHART_VERSION_UNSUPPORTED` | delivery | 앱의 표준 앱 차트 버전(`app.yaml` `chart.version`)이 점진 배포를 지원하지 않는다(0.5.0 미만) |
| 500 | `INTERNAL_ERROR` | 공통 | 처리하지 못한 예외 |
| 500 | `INVALID_POLICY` | authz | 정책을 읽지 못했다 |
| 500 | `CATALOG_INVALID` | provisioner | 원하는 상태 원본(Git 카탈로그)의 데이터 오류 |
| 502 | `TOOL_API_FAILED` | delivery, runtime, observe, provisioner | 하위 도구 호출 실패 |
| 502 | `SCM_API_FAILED` | delivery | 팀 등록의 GitHub 호출 실패 (만든 브랜치는 지운다) |
| 503 | `TOOLS_DISABLED` | delivery, runtime | 이 실행에 도구 연결이 꺼져 있다 (Rollout 액션은 액션 계정이 없을 때도) |
| 503 | `OBSERVE_DISABLED` | observe | 이 실행에 관측 조회가 꺼져 있다 |
| 503 | `PROVISIONER_DISABLED` | provisioner | 이 실행에 프로비저너가 없다 |
| 503 | `PROVISIONER_UNAVAILABLE` | provisioner | 원격 프로비저너·신원·적용 잠금에 닿지 않는다 |
| 503 | `TOOLS_BUSY` | delivery, runtime, observe | 로그 스트림 동시 상한, 관측 백엔드 동시 호출 상한(8건, 2초 대기) |
| 503 | `CATALOG_WRITE_UNAVAILABLE` | delivery | 포털 GitHub App 이 플랫폼 카탈로그 저장소에 없다 |

## 호환성

- BE·FE 는 배포 단위가 따로다. FE 가 쓰는 API 를 BE 가 먼저 깨지 않는다. 추가는 자유, 제거·의미 변경은 FE 가 옮긴 뒤에 한다.
- API 를 바꾸면 `./gradlew :portal-app:test --tests '*OpenApiDocTest'` 뒤 `frontend/` 에서 `npm run api:sync` 로 OpenAPI 사본과 FE 타입을 함께 갱신하고, 이 디렉토리의 모듈 문서도 고친다.

## 소스

- `core/common-web/src/main/kotlin/io/telos/portal/common/web/` (`ApiProblems`, `CursorPage`, `PageRequests`, `Cursors`, `TraceIds`)
- `portal-app/src/main/kotlin/io/telos/portal/web/` (`SecurityConfig`, `PortalProblemHandler`, `ApiSecurityProblems`, `PortalErrorController`, `TraceIdFilter`, `SpaLogoutSuccessHandler`)
- `*/src/main/kotlin/io/telos/portal/*/domain/exception/*ErrorCode.kt`, `*/adapter/common/web/*ExceptionHandler.kt`
