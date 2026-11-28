# provisioner API

프로비저너 모듈은 Git 카탈로그(원하는 상태)와 도구 설정(Keycloak, Harbor, OpenBao, Kubernetes, GitHub, Jenkins)을 팀·앱 단위로 대조한다. 대조 유스케이스와 단계는 `@ProvisionerEnabled`(설정 `telos.provisioner.openbao-url` 이 있음)일 때만 생긴다. API 는 세 묶음이다. 사용자 API 둘(`/api/teams/.../reconcile`, `/api/platform/...`)은 `@AuthzPolicyEnabled`(`telos.portal.authz.policy-dir`) 실행에 있고 대조 InPort 를 `ObjectProvider` 로 찾는다. 관리 API(`/internal/provisioner`)는 `@ProvisionerAdminApiEnabled`(`openbao-url` 이 있고 `telos.provisioner.admin-api-enabled=true`)일 때만 열린다. 소스는 `provisioner/src/main/kotlin/io/telos/portal/provisioner/` 다.

배포에서 portal-api 에는 프로비저너가 없다. 같은 이미지의 별도 워크로드 `portal-provisioner`(네임스페이스 `app-platform-portal-provisioner`, 프로필 `provisioner-deploy-<id>`)가 관리 API 를 열고, portal-api 는 `telos.portal.provisioner.remote-url` 이 있을 때 `RemoteProvisionerAdapter` 가 대조 InPort 를 HTTP 로 구현해 그 관리 API 를 부른다. `remote-url` 도 같은 실행의 프로비저너도 없으면 사용자 API 는 503 `PROVISIONER_DISABLED` 다.

오류 본문, 인증(401), CSRF, `X-Trace-Id` 는 [공통 규약](README.md#오류-본문)을 따른다. 인가 판정 흐름은 [authz API](authz.md#인가-판정-시퀀스-accessguardrequire) 를 본다.

## 엔드포인트 요약

| 메서드 | 경로 | 액션(TRN) | 성공 | 설명 |
|---|---|---|---|---|
| POST | `/api/teams/{team}/apps/{app}/reconcile` | `repo:Connect` (`trn:telos:mgmt:<team>:app/<app>`) | 200 | 팀 관리자 앱 대조 적용(저장소 연결 마지막 단계). 늘 적용 |
| POST | `/api/platform/tenants/{tenant}/reconcile` | `platform:Reconcile` (`trn:telos:mgmt:*:platform/tenants`) | 200, 실패 있으면 422 | 운영 테넌트 대조 |
| POST | `/api/platform/tenants/{tenant}/apps/{app}/reconcile` | `platform:Reconcile` (같음) | 200, 실패 있으면 422 | 운영 앱 대조 |
| POST | `/api/platform/reconcile` | `platform:Reconcile` (같음) | 200, 실패 있으면 422 | 운영 전체 대조 |
| POST | `/internal/provisioner/tenants/{tenant}` | 없음(호출자 확인) | 200, 실패 있으면 422 | 관리 API 테넌트 대조 |
| POST | `/internal/provisioner/tenants/{tenant}/apps/{app}` | 없음(호출자 확인) | 200, 실패 있으면 422 | 관리 API 앱 대조 |
| POST | `/internal/provisioner/all` | 없음(호출자 확인) | 200, 실패 있으면 422 | 관리 API 전체 대조 |

## 공통 규칙

### 경로 변수

| 이름 | 타입 | 규칙 | 실패 |
|---|---|---|---|
| `team`, `tenant` | string | provisioner `TenantId`: RFC 1123 라벨 `^[a-z0-9]([-a-z0-9]*[a-z0-9])?$`, **42자 이하**(빌드 네임스페이스 `telos-build-<id>`, ADR 0032) | 400 `INVALID_IDENTIFIER` |
| `app` | string | provisioner `AppName`: 같은 정규식, 63자 이하 | 400 `INVALID_IDENTIFIER` |

authz 의 팀 ID(63자)보다 짧다. 사용자 API 는 이 검사를 인가 판정 앞에서 한다(권한이 없는 사용자도 형식 오류면 400 을 받는다).

### `dryRun` 쿼리

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `dryRun` | boolean | `true`/`false`. 형식이 틀리면 MVC 가 400 `BAD_REQUEST` | `true` |

운영 대조와 관리 API 에만 있다. 드라이런은 상태를 바꾸지 않고 차이만 보고한다. 앱 대조(`/api/teams/.../reconcile`)는 파라미터가 없고 늘 적용(`dryRun=false`)이다.

### 적용 직렬화 (`ReconcileGate`)

적용(`dryRun=false`)은 한 번에 하나다. 기다리지 않고 바로 409 `RECONCILE_IN_PROGRESS` 로 끝난다. 드라이런은 막지 않는다. 두 겹이다.

1. 같은 JVM 안: `ReentrantLock.tryLock`. 겹치면 409 이고 `holder` 확장 필드가 없다.
2. 실행 사이: 적용 잠금 포트(`KubernetesLeaseLockAdapter`, `telos.provisioner.lease.enabled=true` 일 때). Management 의 Lease `app-platform-portal-provisioner/telos-provisioner-apply`, 기간 60초, 20초마다 갱신. 다른 보유자가 잡고 있으면 409 + `holder`(`pod:<이름>` 또는 `local:<사용자>`). Lease 를 읽거나 쓰지 못하면 503 `PROVISIONER_UNAVAILABLE`.

portal-api 에는 적용 잠금 포트가 없어 1번만 하고, Lease 는 원격 `portal-provisioner` 가 잡는다.

### 대조 보고서 (`ReconcileResponses.kt`)

`ReconcileResponse` (테넌트·앱 대조)

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `target` | string | 아니오 | 테넌트 대조는 `<tenant>`, 앱 대조는 `<tenant>/<app>` |
| `dryRun` | boolean | 아니오 | 드라이런 여부 |
| `changed` | boolean | 아니오 | 단계 중 `CREATED`·`UPDATED` 가 하나라도 있으면 true. 같은 적용을 두 번 하면 두 번째는 false 여야 한다(멱등) |
| `steps` | array<object> | 아니오 | 끝난 단계 결과(실패한 단계와 그 뒤 단계는 없다) |
| `steps[].step` | string | 아니오 | 단계 이름(아래 [대조 단계](#대조-단계) 표) |
| `steps[].outcome` | string | 아니오 | `CREATED`, `UPDATED`, `UNCHANGED`, `SKIPPED` |
| `steps[].detail` | string | 예 | 사람이 읽는 설명. `SKIPPED` 이면 사유가 반드시 있다. 비밀값은 없다 |
| `failure` | object | 예 | 실패가 없으면 null |
| `failure.step` | string | 아니오 | 실패한 단계 |
| `failure.code` | string | 아니오 | `ProvisionerErrorCode` 값 |
| `failure.message` | string | 아니오 | 도메인 메시지, 또는 도구 실패 요약 `도구 API 실패: <메서드> <경로> → HTTP <상태>`(도구 응답 원문은 넣지 않는다, `StepRunner.summary`) |

`ReconcileAllResponse` (전체 대조)

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `dryRun` | boolean | 아니오 | 드라이런 여부 |
| `reports` | array<ReconcileResponse> | 아니오 | 테넌트마다 테넌트 보고서, 이어서 그 테넌트 앱 보고서. 테넌트 대조가 실패하면 그 테넌트 앱은 빠진다 |
| `failures` | integer | 아니오 | 실패한 대상(보고서) 수 |

도메인 `ReconcileAllReport.orphans`(원하는 상태에서 빠졌지만 도구에 남은 대상)는 응답에 싣지 않는다.

```json
{
  "target": "team-sample/hello",
  "dryRun": true,
  "changed": true,
  "steps": [
    { "step": "SOURCE_REPOSITORY", "outcome": "UNCHANGED", "detail": null },
    { "step": "CI_PIPELINE", "outcome": "UPDATED", "detail": "ConfigMap jcasc-team-sample-hello 갱신 예정" }
  ],
  "failure": {
    "step": "APP_NAMESPACE",
    "code": "TOOL_API_FAILED",
    "message": "도구 API 실패: PATCH /api/v1/namespaces/app-team-sample-hello → HTTP 503"
  }
}
```

`steps[].detail` 문구는 단계마다 다르다. 위 값은 모양을 보이는 예시다(문구는 코드 미확인).

### 422 규칙

- 운영 대조와 관리 API: 보고서에 `failure` 가 있으면(전체 대조는 `failures > 0`) 상태 422, 본문은 보고서 그대로다. problem+json 이 아니다(작업 보고서). FE 는 오류가 아니라 결과로 다룬다.
- 앱 대조(`/api/teams/.../reconcile`): 보고서 대신 `failure.code` 를 `ReconcileStepException` 으로 던져 problem+json 으로 답한다. 상태는 아래 [오류 코드 표](#오류-코드--상태-provisionerexceptionhandler)를 따르므로 422 는 `SOURCE_REPOSITORY_INVALID` 때만이다.
- 테넌트·앱 파일이 없거나(`TENANT_NOT_FOUND`) owners 가 맞지 않는(`APP_OWNER_MISMATCH`) 것도 보고서의 `failure` 다. 테넌트 대조는 `failure.step = IDENTITY`, 앱 대조는 `SOURCE_REPOSITORY` 로 싣는다.
- 카탈로그 파일이 규칙에 어긋나면(`CATALOG_INVALID`) 보고서가 아니라 예외라 500 problem+json(고정 문구)이다. 전체 대조에서 카탈로그 목록 읽기가 도메인 예외가 아닌 이유로 실패하면 500 `INTERNAL_ERROR`(`PortalProblemHandler`)다.

## 팀 관리자 앱 대조

`POST /api/teams/{team}/apps/{app}/reconcile` (`AppReconcileController`)

- 인가: 액션 `repo:Connect`, TRN `trn:telos:mgmt:<team>:app/<app>` (`ResourceNames.managementApp`). 다른 팀 404, 권한 없음 403.
- 용도: 저장소 연결 PR 이 병합된 뒤 팀 관리자가 자기 앱의 대조를 적용한다(소스 저장소 키, CI Job, 앱 네임스페이스). 원하는 상태는 Git(검토한 PR)이라 요청으로 바꿀 값이 없다.
- 경로 변수: [공통 규칙](#경로-변수). 쿼리 없음. 늘 적용이다.
- 요청 본문: 없음. CSRF 헤더가 필요하다.
- 순서: 식별자 검사 → `AccessGuard.require` → InPort 확인(없으면 503 `PROVISIONER_DISABLED`) → `ReconcileGate.apply(dryRun=false)` → 앱 대조 → 로그 `앱 대조 요청 tenant= app= changed= failure= requestId=`.

응답 200: `ReconcileResponse`(`failure` 는 늘 null, `dryRun` 은 false).

```json
{
  "target": "team-sample/hello",
  "dryRun": false,
  "changed": true,
  "steps": [
    { "step": "SOURCE_REPOSITORY", "outcome": "CREATED", "detail": null },
    { "step": "CI_PIPELINE", "outcome": "CREATED", "detail": null },
    { "step": "APP_NAMESPACE", "outcome": "UNCHANGED", "detail": null }
  ],
  "failure": null
}
```

오류

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | `team`·`app` 형식 |
| 401 | `UNAUTHENTICATED`, `INVALID_IDENTITY` | 로그인 없음, 신원 불완전 |
| 403 | `ACCESS_DENIED`, `CSRF_INVALID` | 권한 없음, CSRF |
| 404 | `NOT_FOUND` | 다른 팀 |
| 404 | `TENANT_NOT_FOUND` | 대조 실패: `tenants/<team>.yaml` 이나 `apps/<app>/app.yaml` 이 없다 |
| 409 | `RECONCILE_IN_PROGRESS` | 다른 적용이 진행 중(원격이면 `holder` 포함 가능) |
| 409 | `APP_OWNER_MISMATCH`, `SCM_APP_NOT_INSTALLED`, `BRANCH_NOT_PROTECTED`, `CI_ENGINE_NOT_READY`, `BUILD_NAMESPACE_NOT_READY` | 대조 실패(선행 조건) |
| 422 | `SOURCE_REPOSITORY_INVALID` | 대조 실패: `source.repo`·`source.jenkinsfile` 형식 |
| 500 | `CATALOG_INVALID` | 카탈로그 파일이 규칙에 어긋난다 |
| 502 | `TOOL_API_FAILED` | 대조 단계의 도구 API 실패(detail 고정 `하위 도구 호출에 실패했습니다`) |
| 503 | `PROVISIONER_DISABLED` | 이 실행에 프로비저너가 없다 |
| 503 | `PROVISIONER_UNAVAILABLE` | 원격 프로비저너·적용 잠금에 닿지 않는다 |

## 운영 대조

`POST /api/platform/tenants/{tenant}/reconcile`
`POST /api/platform/tenants/{tenant}/apps/{app}/reconcile`
`POST /api/platform/reconcile`
(`PlatformReconcileController`)

- 인가: 액션 `platform:Reconcile`, TRN `trn:telos:mgmt:*:platform/tenants` (`ResourceNames.platform("tenants")`). 세 경로 모두 같다. 플랫폼 리소스라 다른 팀 404 는 없고 권한이 없으면 403.
- 경로 변수: [공통 규칙](#경로-변수). 쿼리 `dryRun`(기본 true).
- 요청 본문: 없음. CSRF 헤더가 필요하다.
- 순서: 식별자 검사 → `AccessGuard.require` → InPort 확인(없으면 503) → `ReconcileGate.apply(dryRun)` → 대조 → 로그 `운영 대조 target= dryRun= changed= failure= user= requestId=`.

응답

| 경로 | 200 | 422 |
|---|---|---|
| 테넌트, 앱 | `ReconcileResponse`, `failure` null | `ReconcileResponse`, `failure` 있음 |
| 전체 | `ReconcileAllResponse`, `failures` 0 | `ReconcileAllResponse`, `failures` 1 이상 |

```json
{
  "dryRun": true,
  "reports": [
    {
      "target": "team-sample",
      "dryRun": true,
      "changed": false,
      "steps": [
        { "step": "IDENTITY", "outcome": "UNCHANGED", "detail": null },
        { "step": "CONTAINER_REGISTRY", "outcome": "UNCHANGED", "detail": null },
        { "step": "SECRETS", "outcome": "UNCHANGED", "detail": null },
        { "step": "TARGET_CLUSTER", "outcome": "UNCHANGED", "detail": null },
        { "step": "BUILD_NAMESPACE", "outcome": "UNCHANGED", "detail": null },
        { "step": "GITOPS_REPOSITORY", "outcome": "UNCHANGED", "detail": null }
      ],
      "failure": null
    },
    {
      "target": "team-sample/hello",
      "dryRun": true,
      "changed": false,
      "steps": [
        { "step": "SOURCE_REPOSITORY", "outcome": "UNCHANGED", "detail": null }
      ],
      "failure": {
        "step": "CI_PIPELINE",
        "code": "CI_ENGINE_NOT_READY",
        "message": "<프로비저너가 쓴 문장>"
      }
    }
  ],
  "failures": 1
}
```

오류

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | `tenant`·`app` 형식 |
| 400 | `BAD_REQUEST` | `dryRun` 이 boolean 이 아니다 |
| 401 | `UNAUTHENTICATED`, `INVALID_IDENTITY` | 로그인 없음, 신원 불완전 |
| 403 | `ACCESS_DENIED`, `CSRF_INVALID` | 권한 없음, CSRF |
| 409 | `RECONCILE_IN_PROGRESS` | 적용 중 겹침(`holder` 는 Lease 충돌일 때만) |
| 422 | (보고서) | 대조 실패. 본문은 보고서 |
| 500 | `CATALOG_INVALID` | 카탈로그 파일 오류 |
| 503 | `PROVISIONER_DISABLED` | 이 실행에 프로비저너가 없다 |
| 503 | `PROVISIONER_UNAVAILABLE` | 원격 프로비저너·Lease 에 닿지 않는다 |

## 관리 API

`POST /internal/provisioner/tenants/{tenant}`
`POST /internal/provisioner/tenants/{tenant}/apps/{app}`
`POST /internal/provisioner/all`
(`ReconcileController`)

- 켜지는 조건: `@ProvisionerAdminApiEnabled`. 보안 체인 `provisionerAdminChain`(`/internal/provisioner/**`, CSRF 끔)이 같은 조건으로 생긴다. BFF 와 프로비저너를 함께 켠 로컬 실행(`admin-api-enabled` 미설정)과 portal-api 배포에는 없다.
- 호출자 확인 (`telos.provisioner.caller-auth`):
  - `enabled=false`(로컬 `make provision`): 인증 없음. 기본 `application.yml` 의 `server.address: 127.0.0.1` 을 로컬 프로필이 그대로 써서 루프백에만 묶인다(배포 프로필은 0.0.0.0).
  - `enabled=true`(클러스터 안 `portal-provisioner`): `ProvisionerCallerFilter` 가 `Authorization: Bearer <SA 토큰>` 을 TokenReview(audience `telos-provisioner`)로 확인하고, 주체가 `allowed-subjects`(배포값 `system:serviceaccount:app-platform-portal-api:portal-api`)에 있을 때만 권한 `PROVISIONER_CALLER` 를 준다. 세션 없음(STATELESS).
- 경로 변수: [공통 규칙](#경로-변수). 쿼리 `dryRun`(기본 true).
- 요청 헤더(선택, 감사 로그용)

| 헤더 | 규칙 | 설명 |
|---|---|---|
| `X-Telos-Requested-By` | `^[A-Za-z0-9][A-Za-z0-9_.@-]{0,63}$` | 요청한 사용자 이름(BFF 가 싣는다) |
| `X-Telos-Request-Id` | `^[A-Za-z0-9-]{1,64}$` | BFF 요청 추적 ID(BFF `traceId`) |

  형식 밖 값은 거부하지 않고 로그에 `-` 로 남긴다(로그 주입 방지). 로그 `내부 대조 target= dryRun= changed= failure= requestedBy= requestId= traceId=`.
- 요청 본문: 없음
- 응답: 운영 대조와 같다(200/422 + 보고서).

오류

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | `tenant`·`app` 형식 |
| 400 | `BAD_REQUEST` | `dryRun` 형식 |
| 401 | `UNAUTHENTICATED` | caller-auth 켜짐: 토큰 없음, 무효 토큰, 다른 audience, 허용 목록 밖 주체 |
| 409 | `RECONCILE_IN_PROGRESS` | 적용 중 겹침(`holder` 는 Lease 충돌일 때만) |
| 422 | (보고서) | 대조 실패 |
| 500 | `CATALOG_INVALID` | 카탈로그 파일 오류 |
| 503 | `PROVISIONER_UNAVAILABLE` | TokenReview 를 API 서버에 묻지 못했다, 또는 Lease 를 읽고 쓰지 못했다 |

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "다른 대조 적용이 진행 중입니다 (보유자 pod:portal-provisioner-7c9d5b6f4-x2k8q). 끝난 뒤 다시 요청하세요",
  "instance": "/internal/provisioner/all",
  "code": "RECONCILE_IN_PROGRESS",
  "holder": "pod:portal-provisioner-7c9d5b6f4-x2k8q",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

## portal-api 에서 원격 프로비저너까지

portal-api 의 운영 대조·앱 대조 컨트롤러와 팀 등록 드라이런 브리지(`ProvisionerReconcilePreviewAdapter`)는 대조 InPort 만 안다. 배포에서 그 구현은 `RemoteProvisionerAdapter`(`portal-app/src/main/kotlin/io/telos/portal/bridge/`)다.

- 켜지는 조건: `telos.portal.provisioner.remote-url` 이 `^https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?/?$` 형식으로 있을 때. 같은 실행에 `telos.provisioner.openbao-url` 도 있으면 InPort 가 둘이 되어 기동이 멈춘다. mgmt-kr1 배포값은 `http://portal-provisioner.app-platform-portal-provisioner.svc.cluster.local:80`(telos-gitops-platform values).
- 인증: 요청마다 projected SA 토큰 파일(`telos.portal.provisioner.token-file`, 기본 `/var/run/secrets/telos/provisioner/token`, audience `telos-provisioner`)을 읽어 `Authorization: Bearer` 로 싣는다. 파일을 못 읽으면 503 `PROVISIONER_UNAVAILABLE`.
- 요청자: 세션 사용자 이름을 `X-Telos-Requested-By`, 현재 `traceId` 를 `X-Telos-Request-Id` 로 싣는다.
- 시간 제한: 연결 5초, 응답 `telos.portal.provisioner.timeout`(기본 30분, 전체 적용이 길다).
- 응답 변환

| 원격 응답 | portal-api 결과 |
|---|---|
| 200, 422 | 대조 보고서로 읽어 그대로 이어 간다(앱 대조 컨트롤러는 `failure` 를 problem+json 으로 바꾼다) |
| 409 `RECONCILE_IN_PROGRESS` | 같은 예외, `holder` 유지 |
| 409, 다른 알려진 코드 | 같은 코드의 단계 예외 |
| 400 `INVALID_IDENTIFIER` | 같은 예외 |
| 500 `CATALOG_INVALID` | 같은 예외(detail 은 고정 문구) |
| 연결 실패, 시간 초과, 401·403·404·5xx, 모르는 코드, 보고서 모양 불일치 | 503 `PROVISIONER_UNAVAILABLE` (원격 본문 원문은 로그에 넣지 않는다) |

```mermaid
sequenceDiagram
    participant B as "Browser(FE)"
    participant A as "portal-api(PlatformReconcileController)"
    participant G as "AccessGuard"
    participant R as "RemoteProvisionerAdapter"
    participant F as "portal-provisioner(ProvisionerCallerFilter)"
    participant K as "Kubernetes API(Management)"
    participant C as "ReconcileController + ReconcileGate"
    participant U as "Reconcile*UseCase(StepRunner)"
    participant T as "도구(Keycloak, Harbor, OpenBao, GitHub, Kubernetes API)"

    B->>A: POST /api/platform/tenants/team-sample/reconcile?dryRun=false (CSRF)
    A->>A: TenantId 검사
    A->>G: require(user, "platform:Reconcile", "trn:telos:mgmt:*:platform/tenants")
    G-->>A: 통과 (아니면 403, 감사 기록 audit_event)
    A->>A: ReconcileGate (JVM 잠금, 겹치면 409)
    A->>R: ReconcileTenantInPort.reconcile(team-sample, false)
    R->>R: projected SA 토큰 읽기 (audience telos-provisioner)
    R->>F: POST /internal/provisioner/tenants/team-sample?dryRun=false (Bearer, X-Telos-Requested-By, X-Telos-Request-Id)
    F->>K: TokenReview (audience telos-provisioner)
    alt API 서버에 닿지 않음
        F-->>R: 503 PROVISIONER_UNAVAILABLE
    else 주체가 허용 목록 밖
        F-->>R: 401 UNAUTHENTICATED
    end
    F->>C: 통과 (PROVISIONER_CALLER)
    C->>K: Lease telos-provisioner-apply 획득 (다른 보유자면 409 + holder)
    C->>U: reconcile(team-sample, false)
    U->>U: Git 카탈로그에서 tenants/team-sample.yaml 읽기
    loop 단계마다 (실패하면 그 대상의 다음 단계 중단)
        U->>T: 대조와 적용 (server-side apply 등)
        T-->>U: 결과
    end
    U-->>C: ReconcileReport
    C->>K: Lease 해제
    C-->>R: 200 또는 422 + 보고서
    R-->>A: ReconcileReport
    A-->>B: 200 또는 422 + 보고서
```

원격 응답이 401·403·5xx 이면 portal-api 는 모두 503 `PROVISIONER_UNAVAILABLE` 로 사용자에게 답한다.

## 대조 단계

단계 이름은 도구 이름이 아니라 역할 이름이다(`ReconcileStep`). 순서는 유스케이스의 목록 순서다. 한 단계가 실패하면 그 대상의 다음 단계는 하지 않고, 이미 적용한 것은 되돌리지 않는다(`StepRunner`). 도메인 예외가 아닌 실패는 `TOOL_API_FAILED` 로 바꾼다.

테넌트 대조 (`ReconcileTenantUseCase`, 테넌트 파일 `tenants/<id>.yaml` 이 없으면 단계 없이 `TENANT_NOT_FOUND`)

| 순서 | step | 단계 클래스 | 하는 일 (KDoc 기준) | 쓰는 도구 | 단계 실패 코드 |
|---|---|---|---|---|---|
| 1 | `IDENTITY` | `IdentityStep` | 팀 그룹 `tenant-<id>` 와 운영자 팀 소속을 맞춘다. 사용자 구성원은 다루지 않고 운영자 소속은 넣기만 한다 | Keycloak | `TOOL_API_FAILED` |
| 2 | `CONTAINER_REGISTRY` | `RegistryStep` | 레지스트리 프로젝트, push 때 취약점 스캔, 불변 규칙, 운영자 그룹 멤버, robot `ci-push`·`pull` 과 그 KV | Harbor, OpenBao | `TOOL_API_FAILED` |
| 3 | `SECRETS` | `SigningAndAccessStep` | 테넌트 서명 키, 대상 클러스터별 ESO 정책·머신 역할(고정 템플릿) | OpenBao | `TOOL_API_FAILED` |
| 4 | `TARGET_CLUSTER` | `TargetClusterStep` | 대상 클러스터의 테넌트 오브젝트: ClusterSecretStore `openbao-<t>`, Kyverno 레지스트리 자격 증명, 서명·SBOM 검증 정책, Gateway 리스너와 인증서. 플랫폼 테넌트는 포털 서명 검증 정책의 공개키만 맞춘다 | Kubernetes API(대상 클러스터), OpenBao | `TOOL_API_FAILED` |
| 5 | `BUILD_NAMESPACE` | `BuildNamespaceStep` | 빌드 네임스페이스 ConfigMap `telos-build-sources`. 네임스페이스는 GitOps 가 만든다 | Kubernetes API(Management) | `BUILD_NAMESPACE_NOT_READY`(네임스페이스 없음) |
| 6 | `GITOPS_REPOSITORY` | `GitOpsRepositoryStep` | 테넌트 GitOps 저장소 연결: Argo CD 읽기 key, CI 게시 key, Argo CD 저장소 ExternalSecret | GitHub(source-control), OpenBao, Kubernetes API | `SCM_APP_NOT_INSTALLED`, `BRANCH_NOT_PROTECTED` |

앱 대조 (`ReconcileAppUseCase`, 앞서 테넌트·앱 파일 없음 `TENANT_NOT_FOUND`, owners 에 테넌트가 없으면 `APP_OWNER_MISMATCH`)

| 순서 | step | 단계 클래스 | 하는 일 (KDoc 기준) | 쓰는 도구 | 단계 실패 코드 |
|---|---|---|---|---|---|
| 1 | `SOURCE_REPOSITORY` | `SourceRepositoryStep` | 앱 소스 저장소 연결: Jenkins 읽기 deploy key 와 KV `tenants/<t>/source-control/<a>`. `source.repo` 가 없으면 `SKIPPED` | GitHub(source-control), OpenBao | `SCM_APP_NOT_INSTALLED`, `BRANCH_NOT_PROTECTED` |
| 2 | `CI_PIPELINE` | `CiPipelineStep` | 앱 빌드 Job: 앱마다 JCasC 조각 ConfigMap(multibranch Job `<t>/<a>`). Jenkins config-reload sidecar 가 읽는다. `source.repo` 가 없으면 `SKIPPED` | Kubernetes API(Management), 간접으로 Jenkins(ci-engine) | `CI_ENGINE_NOT_READY`(테넌트 폴더·cloud 조각 없음), `SOURCE_REPOSITORY_INVALID` |
| 3 | `APP_NAMESPACE` | `AppNamespaceStep` | 대상 클러스터 앱 네임스페이스와 기본 리소스, Argo CD 감시 네임스페이스 목록(KV)에 더하기만 한다 | Kubernetes API(대상 클러스터), OpenBao | `TOOL_API_FAILED` |

`GITOPS_REPOSITORY`·`SOURCE_REPOSITORY` 의 두 코드는 공통 보조 `RepositoryConnector.check`(GitHub App 설치, main 보호 확인)에서 온다. 보호 확인을 끈 프로필(`branch-protection-required=false`)은 실패 대신 설명을 남긴다. 모든 단계는 도구 오류면 `TOOL_API_FAILED` 가 될 수 있다.

전체 대조(`ReconcileAllUseCase`)는 카탈로그의 테넌트마다 테넌트 대조를 하고, 성공한 테넌트만 그 앱들을 대조한다. 하나가 실패해도 나머지는 계속한다.

## 오류 코드 → 상태 (`ProvisionerExceptionHandler`)

요청 처리 중 던진 예외(앱 대조의 단계 실패 포함)에 쓴다. 운영 대조·관리 API 의 단계 실패는 이 표가 아니라 422 보고서다.

| code | 상태 | detail |
|---|---|---|
| `INVALID_IDENTIFIER` | 400 | 도메인 메시지 |
| `TENANT_NOT_FOUND` | 404 | 도메인 메시지 |
| `APP_OWNER_MISMATCH`, `BUILD_NAMESPACE_NOT_READY`, `SCM_APP_NOT_INSTALLED`, `BRANCH_NOT_PROTECTED`, `CI_ENGINE_NOT_READY`, `RECONCILE_IN_PROGRESS` | 409 | 도메인 메시지. `RECONCILE_IN_PROGRESS` 는 보유자가 있으면 확장 필드 `holder` |
| `SOURCE_REPOSITORY_INVALID` | 422 | 도메인 메시지 |
| `CATALOG_INVALID` | 500 | 고정 `프로비저너가 요청을 처리하지 못했습니다` |
| `TOOL_API_FAILED` | 502 | 고정 `하위 도구 호출에 실패했습니다` |
| `PROVISIONER_DISABLED` | 503 | `프로비저너가 켜져 있지 않아 대조를 실행할 수 없습니다. 플랫폼 운영자에게 요청하세요` |
| `PROVISIONER_UNAVAILABLE` | 503 | `프로비저너에 닿지 않아 대조를 실행할 수 없습니다. 잠시 뒤 다시 시도하고, 계속되면 운영자가 로컬 실행으로 전환하세요` (호출자 확인 실패는 필터가 다른 문구로 답한다) |

## 소스

- `provisioner/src/main/kotlin/io/telos/portal/provisioner/adapter/reconcile/restIn/AppReconcileController.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/adapter/reconcile/restIn/PlatformReconcileController.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/adapter/reconcile/restIn/ReconcileController.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/adapter/reconcile/restIn/ReconcileGate.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/adapter/reconcile/restIn/ReconcileResponses.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/adapter/common/web/ProvisionerExceptionHandler.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/adapter/lock/kubernetesOut/KubernetesLeaseLockAdapter.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/application/service/ReconcileTenantUseCase.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/application/service/ReconcileAppUseCase.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/application/service/ReconcileAllUseCase.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/application/service/step/`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/domain/model/Identifiers.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/domain/model/ReconcileReport.kt`
- `provisioner/src/main/kotlin/io/telos/portal/provisioner/domain/exception/`
- `portal-app/src/main/kotlin/io/telos/portal/bridge/RemoteProvisionerAdapter.kt`
- `portal-app/src/main/kotlin/io/telos/portal/web/SecurityConfig.kt`
- `portal-app/src/main/kotlin/io/telos/portal/web/ProvisionerCallerFilter.kt`
- `portal-app/src/main/kotlin/io/telos/portal/web/ProvisionerCallerConfig.kt`
