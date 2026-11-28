# authz API

인가 모듈은 로그인 신원 해석, 정책 판정(PEP·PDP), 감사 기록을 맡는다. 다른 도메인 모듈 컨트롤러는 이 모듈의 `AccessGuard` 를 요청 처리 앞에서 부른다. `GET /api/me` 는 BFF 보안 체인(Keycloak 클라이언트 설정)이 있는 실행에서 늘 있다. `GET /api/me/permissions`, `GET /api/teams/{team}/members`, `AccessGuard`, `PolicyRevisionFilter` 는 `@AuthzPolicyEnabled`, 곧 설정 `telos.portal.authz.policy-dir` 이 있을 때만 생긴다(배포는 `/policy`, 로컬은 `TELOS_PORTAL_POLICY_DIR`). 소스는 `authz/src/main/kotlin/io/telos/portal/authz/` 다.

오류 본문, 인증(401), CSRF, `X-Trace-Id` 는 [공통 규약](README.md#오류-본문)을 따른다.

## 엔드포인트 요약

| 메서드 | 경로 | 액션(TRN) | 성공 | 설명 |
|---|---|---|---|---|
| GET | `/api/me` | 없음(로그인만) | 200 | 로그인 사용자의 팀, 플랫폼 역할, 환경 대응표 |
| GET | `/api/me/permissions` | 없음(로그인만, 판정은 화면 계산용) | 200 | 메뉴(제품) 노출 여부와 리소스별 버튼 액션 허용·거부 |
| GET | `/api/teams/{team}/members` | `iam:Read` (`trn:telos:mgmt:<team>:iam/members`) | 200 | 팀 정책 바인딩의 구성원과 역할 계층 |

## 공통 동작

### 응답 헤더 `X-Telos-Policy-Revision`

`PolicyRevisionFilter` 가 `/api/` 로 시작하는 모든 요청의 응답에 지금 메모리에 올린 정책 revision 을 싣는다. 정책을 한 번도 읽지 못했으면 `none` 이다. 화면은 값이 바뀌면 `GET /api/me/permissions` 를 다시 받는다. 인가가 꺼진 실행(`policy-dir` 없음)에는 헤더가 없다.

### 정책 적재

- 원본: `telos.portal.authz.policy-dir` 디렉토리의 `*.yaml`(`FilePolicySourceAdapter`). 배포는 ConfigMap `telos-portal-policy`(원본 telos-gitops `iam/`)를 `/policy` 에 붙인다. 하위 디렉토리 구조에 기대지 않고 `kind` 로 나눈다(`Role`, `Policy`, `PolicyBinding`, 회귀 기대값 `PolicyTest` 는 건너뜀). `apiVersion` 은 `iam.telos.io/v1` 이어야 한다.
- revision: 파일 이름과 내용을 이름순으로 SHA-256 한 값의 앞 12자리.
- 주기: 기동 때 한 번, 그 뒤 `telos.portal.authz.reload-interval`(기본 30초)마다 다시 읽는다(`PolicyReloader`). 새 정책이 규칙(`PolicyValidator`)에 맞을 때만 바꾸고, 읽지 못하거나 어긋나면 이전 정책을 유지한다(`PolicyStore`).
- 한 번도 읽지 못했으면 모든 판정이 `NO_POLICY` 로 거부된다(fail closed).

### 판정 순서 (`PolicyEvaluator`)

1. 리소스가 팀 리소스(`app`, `iam`, `console`)인데 사용자 팀이 아니고 플랫폼 운영자(`OPERATOR`)도 아니면 `OTHER_TEAM`(API 404).
2. 사용자에게 걸린 바인딩을 모은다. 팀 바인딩은 그 팀 소속이어야 하고 그 팀 리소스에만 적용된다. 플랫폼 바인딩(`tenant` 없음)은 모두에게 적용 후보다. 바인딩 대상은 그룹 이름(`Group`) 또는 사용자 이름(`User`)으로 맞춘다.
3. 역할은 상속(`inherits`)을 펼치고(최대 16단) 바인딩의 제한 정책을 더한다.
4. 일치하는 Deny 가 있으면 `EXPLICIT_DENY`, 없고 Allow 가 있으면 `ALLOW`, 둘 다 없으면 `NO_MATCHING_POLICY`.

문장의 `condition` 은 CEL 식이다(`CelConditionAdapter`, cel-java). 변수는 `principal{username, teams, groups}`, `resource{cluster, team, type, name}`, `action{product, verb}` 이고 결과는 bool 이어야 한다. 평가 오류는 fail closed 다: Allow 는 맞지 않은 것으로, Deny 는 맞은 것으로 본다.

### 감사 기록

`AccessGuard.require`·`allowed` 의 판정은 모두 PostgreSQL `audit_event` 에 한 행씩 남는다(`JdbcAuditAdapter`, 형식 오류 포함). 열은 시각, 요청 ID(`X-Trace-Id` 와 같은 값), subject, 사용자 이름, 액션(80자), 리소스(300자), 판정(`ALLOW`, `EXPLICIT_DENY`, `NO_MATCHING_POLICY`, `OTHER_TEAM`, `NO_POLICY`, 형식 오류는 `INVALID`), 일치 출처(`role:<이름>`, `policy:<이름>`), 정책 revision 이다. 테이블은 UTC 월 단위 파티션이고 보관 기간(`telos.portal.authz.audit-retention-months`, 기본 12)이 지난 파티션을 하루마다 지운다. 기록 실패는 판정을 바꾸지 않는다(WARN 로그만). `GET /api/me/permissions` 는 화면 표시용이라 기록하지 않는다.

### TRN 과 `ResourceNames`

TRN 형식은 `trn:telos:<논리 환경>:<team>:<type>/<name>` 이다. 각 자리는 RFC 1123 라벨(`^[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?$`)이고, `type` 은 팀 리소스(`app`, `iam`, `console`, 팀 자리는 라벨) 또는 플랫폼 리소스(`platform`, 팀 자리는 `*`)다. 도메인 모듈은 TRN 을 직접 이어 붙이지 않고 `ResourceNames` 로 만든다.

| 함수 | 만드는 TRN | 쓰는 곳 |
|---|---|---|
| `app(environment, team, app)` | `trn:telos:<stage>:<team>:app/<app>` (경로의 CLUSTER_ID 를 대응표로 바꾼다. 없으면 404 `ENVIRONMENT_NOT_FOUND`) | 대상 환경 앱 리소스 |
| `appOrNull(...)` | 위와 같고 대응표에 없으면 null | 목록 거르기 |
| `managementApp(team, app)` | `trn:telos:mgmt:<team>:app/<app>` | 빌드, 이미지, 저장소 연결 |
| `managementIam(team, name)` | `trn:telos:mgmt:<team>:iam/<name>` | 구성원 |
| `platform(name)` | `trn:telos:mgmt:*:platform/<name>` | 운영 영역 |
| `environments()` | CLUSTER_ID → 논리 환경 대응표 | `GET /api/me` |

### 인가 판정 시퀀스 (`AccessGuard.require`)

```mermaid
sequenceDiagram
    participant B as "Browser(FE)"
    participant C as "portal-api 도메인 모듈 컨트롤러"
    participant G as "AccessGuard"
    participant U as "AuthorizeUseCase"
    participant S as "PolicyStore(메모리 정책)"
    participant E as "PolicyEvaluator(CEL)"
    participant D as "PostgreSQL audit_event"

    B->>C: 요청 (세션 쿠키)
    C->>C: 경로 변수를 식별자 VO 로 검사, ResourceNames 로 TRN 생성
    C->>G: require(user, action, trn)
    G->>G: OIDC 클레임 → Principal (팀, 플랫폼 역할)
    G->>U: require(AuthorizeQuery, requestId = traceId)
    U->>U: Action.parse, Trn.parse
    alt 형식 오류
        U->>D: decision = INVALID
        U-->>B: 400 INVALID_RESOURCE
    end
    U->>S: current()
    alt 정책 없음
        U->>U: NO_POLICY
    else 정책 있음
        U->>E: evaluate(set, principal, action, trn)
        E-->>U: ALLOW / EXPLICIT_DENY / NO_MATCHING_POLICY / OTHER_TEAM
    end
    U->>D: 판정 기록 (실패해도 판정 유지)
    alt OTHER_TEAM
        U-->>B: 404 NOT_FOUND
    else EXPLICIT_DENY, NO_MATCHING_POLICY, NO_POLICY
        U-->>B: 403 ACCESS_DENIED
    else ALLOW
        U-->>C: 통과
        C-->>B: 요청 처리 결과
    end
```

## 로그인 사용자

`GET /api/me`

- 인가: 없음. 로그인 세션만 필요하다(미인증은 401 `UNAUTHENTICATED`). 정책 판정·감사 기록을 하지 않는다.
- 경로 변수·쿼리: 없음
- 요청 본문: 없음
- 신원 해석(`ResolvePrincipalUseCase`): Keycloak 클레임 `sub`, `preferred_username`, `groups` 를 쓴다. 그룹 앞의 `/` 를 뗀다.
  - 팀: `tenant-<id>` 그룹. `<id>` 가 팀 ID 규칙(RFC 1123 라벨, 42자 이하)에 맞지 않으면 버린다. 중복 제거 후 이름순.
  - 플랫폼 역할: `telos-operators` → `OPERATOR`, `telos-viewers` → `VIEWER`. 이름순.
  - 기계 그룹(`telos-portal-*`)과 그 밖의 그룹은 무시한다.

응답 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `subject` | string | 아니오 | OIDC `sub` |
| `username` | string | 아니오 | `preferred_username` |
| `teams` | array<string> | 아니오 | 소속 팀 ID (빈 배열 가능) |
| `platformRoles` | array<string> | 아니오 | `OPERATOR`, `VIEWER` |
| `environments` | object(string → string) | 아니오 | CLUSTER_ID → 논리 환경(`mgmt`, `alpha`, `beta`, `prod`). 설정 `telos.portal.environments`, 키 순. 화면이 같은 TRN 을 만들 때 쓴다(ADR 0031) |

```json
{
  "subject": "8a1c2e4f-0b6d-4c1e-9a77-2f5d3c1b9e10",
  "username": "dev-kim",
  "teams": ["team-sample"],
  "platformRoles": [],
  "environments": { "alpha-kr1": "alpha", "mgmt-kr1": "mgmt" }
}
```

오류

| 상태 | code | 언제 |
|---|---|---|
| 401 | `UNAUTHENTICATED` | 로그인 세션이 없다 |
| 401 | `INVALID_IDENTITY` | 세션 클레임에 subject 나 사용자 이름이 없다(빈 값 포함) |

## 화면 계산용 권한

`GET /api/me/permissions`

- 인가: 없음(로그인만). 결과는 메뉴·버튼 계산용이고 보안 통제가 아니다. 실제 요청은 각 도메인 모듈 API 가 `AccessGuard` 로 다시 판정한다. 감사 기록에 남지 않는다.
- 켜지는 조건: `@AuthzPolicyEnabled`. `policy-dir` 이 없는 실행에는 이 경로가 없다.

쿼리

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `resource` | string, 반복 가능(`?resource=a&resource=b`) | TRN 원문. 위 [TRN 형식](#trn-과-resourcenames)이어야 한다. 최대 50개. 같은 값은 하나로 합친다 | 없음(빼면 제품 요약만, `resources` 는 빈 배열) |

TRN 검사(`Trn.parse`): 접두사 `trn:telos:`, 콜론으로 나뉜 세 자리와 `<type>/<name>` 이어야 하고, 각 자리가 RFC 1123 라벨, `type` 이 `app`·`iam`·`console`(팀 자리 라벨)이나 `platform`(팀 자리 `*`)이어야 한다. 어긋나면 400 `INVALID_RESOURCE` 이고 detail 에 입력 앞 120자가 들어간다. 51개 이상이면 같은 코드로 `리소스는 한 번에 50개까지`.

리소스마다 판정하는 액션은 종류별 고정 목록이다(`ActionCatalog`).

| type | 액션 |
|---|---|
| `app` | `repo:Read`, `repo:Connect`, `build:Read`, `build:Run`, `build:Cancel`, `deploy:Read`, `deploy:Rollback`, `deploy:Promote`, `image:Read`, `runtime:Read`, `runtime:ReadLogs`, `observe:ReadMetrics`, `observe:ReadLogs`, `observe:ReadTraces` |
| `iam` | `iam:Read`, `iam:ManageBinding` |
| `console` | `console:Read` |
| `platform` | `platform:Read`, `platform:Reconcile`, `platform:RegisterTenant` |

응답 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `subject` | string | 아니오 | OIDC `sub` |
| `teams` | array<string> | 아니오 | 소속 팀 ID |
| `policyRevision` | string | 예 | 판정에 쓴 정책 revision. 정책을 한 번도 읽지 못했으면 null(모두 거부) |
| `ttlSeconds` | integer | 아니오 | 브라우저 캐시 수명, 고정 60. revision 헤더가 바뀌면 먼저 다시 받는다 |
| `products` | object(string → boolean) | 아니오 | 제품(메뉴)별 노출. 키는 `repo`, `build`, `deploy`, `image`, `artifact`, `quality`, `runtime`, `observe`, `iam`, `console`, `platform`. 사용자에게 걸린 Allow 문장의 액션이 제품을 덮으면 true. `platform` 은 플랫폼 바인딩에서만 켜진다 |
| `resources` | array<object> | 아니오 | 요청한 리소스별 판정 |
| `resources[].resource` | string | 아니오 | 요청한 TRN 원문 |
| `resources[].allowed` | array<string> | 아니오 | 허용 액션 |
| `resources[].denied` | array<string> | 아니오 | 거부 액션. 사유는 담지 않는다. 다른 팀 리소스도 모두 여기로 와서 존재를 알리지 않는다 |

```json
{
  "subject": "8a1c2e4f-0b6d-4c1e-9a77-2f5d3c1b9e10",
  "teams": ["team-sample"],
  "policyRevision": "3f2c1a9b7d4e",
  "ttlSeconds": 60,
  "products": {
    "repo": true, "build": true, "deploy": true, "image": true, "artifact": false, "quality": false,
    "runtime": true, "observe": true, "iam": true, "console": false, "platform": false
  },
  "resources": [
    {
      "resource": "trn:telos:alpha:team-sample:app/hello",
      "allowed": ["repo:Read", "build:Read", "deploy:Read", "image:Read", "runtime:Read", "runtime:ReadLogs", "observe:ReadMetrics", "observe:ReadLogs", "observe:ReadTraces"],
      "denied": ["repo:Connect", "build:Run", "build:Cancel", "deploy:Rollback", "deploy:Promote"]
    }
  ]
}
```

오류

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_RESOURCE` | `resource` 가 TRN 형식·규칙에 맞지 않거나 50개를 넘는다 |
| 401 | `UNAUTHENTICATED`, `INVALID_IDENTITY` | 로그인 없음, 신원 불완전 |

## 팀 구성원

`GET /api/teams/{team}/members`

- 인가: 액션 `iam:Read`, TRN `trn:telos:mgmt:<team>:iam/members` (`ResourceNames.managementIam(team, "members")`). 정책 원본이 Management 포털에 있어 환경 자리는 `mgmt` 다. 다른 팀이면 404, 권한이 없으면 403.
- 켜지는 조건: `@AuthzPolicyEnabled`.
- 원본: 메모리 정책의 그 팀 바인딩(telos-gitops `iam/bindings/<팀>.yaml`)이다. Keycloak 그룹의 실제 소속자 목록이 아니다(외부 호출 없음). 플랫폼 바인딩과 다른 팀 바인딩은 담지 않는다.

경로 변수

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `team` | string | authz `TenantId`: `^[a-z0-9]([-a-z0-9]{0,40}[a-z0-9])?$` (42자 이하, ADR 0032). 어긋나면 판정 전에 400 `INVALID_RESOURCE` | 없음 |

요청 본문: 없음

응답 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `team` | string | 아니오 | 팀 ID |
| `policyRevision` | string | 예 | 정책을 한 번도 읽지 못했으면 null (이때 `members`·`roles` 는 빈 배열) |
| `teamGroup` | string | 아니오 | 바인딩이 팀 리소스에 적용되려면 속해야 하는 Keycloak 그룹 `tenant-<team>` |
| `members` | array<object> | 아니오 | 바인딩 대상. 가장 높은 역할 순, 같으면 그룹 먼저, 이름순 |
| `members[].kind` | string | 아니오 | `USER`, `GROUP` |
| `members[].name` | string | 아니오 | 사용자 이름 또는 그룹 이름 |
| `members[].roles` | array<string> | 아니오 | 대상에 건 역할, 높은 것부터 |
| `members[].policies` | array<string> | 아니오 | 함께 건 제한 정책 이름, 이름순 |
| `roles` | array<object> | 아니오 | 역할 계층. 높은 역할부터, 계층 밖 역할은 뒤 |
| `roles[].name` | string | 아니오 | 역할 이름 |
| `roles[].inherits` | string | 예 | 바로 아래 역할 (가장 낮은 역할은 null) |

```json
{
  "team": "team-sample",
  "policyRevision": "3f2c1a9b7d4e",
  "teamGroup": "tenant-team-sample",
  "members": [
    { "kind": "GROUP", "name": "tenant-team-sample-admins", "roles": ["team-admin"], "policies": [] },
    { "kind": "USER", "name": "dev-kim", "roles": ["developer"], "policies": ["no-prod-rollback"] }
  ],
  "roles": [
    { "name": "team-admin", "inherits": "developer" },
    { "name": "developer", "inherits": "viewer" },
    { "name": "viewer", "inherits": null }
  ]
}
```

오류

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_RESOURCE` | `team` 이 팀 ID 형식이 아니다 |
| 401 | `UNAUTHENTICATED`, `INVALID_IDENTITY` | 로그인 없음, 신원 불완전 |
| 403 | `ACCESS_DENIED` | 자기 팀인데 `iam:Read` 를 허용하는 정책이 없다(정책 미적재 포함) |
| 404 | `NOT_FOUND` | 다른 팀이다(없는 팀과 같은 응답) |

## 오류 코드 → 상태 (`AuthzExceptionHandler`)

| code | 상태 | detail |
|---|---|---|
| `INVALID_IDENTITY` | 401 | 도메인 메시지 |
| `INVALID_RESOURCE` | 400 | 도메인 메시지(입력 일부 포함) |
| `INVALID_POLICY` | 500 | 고정 문구 `인가 정책을 처리하지 못했습니다` |
| `ACCESS_DENIED` | 403 | 고정 문구 `이 작업을 할 권한이 없습니다` |
| `NOT_FOUND` | 404 | 고정 문구 `리소스를 찾을 수 없습니다` |
| `ENVIRONMENT_NOT_FOUND` | 404 | 고정 문구 `환경을 찾을 수 없습니다` (`ResourceNames.app` 을 쓰는 다른 모듈 API) |

이 처리기는 이 모듈의 sealed `DomainException` 만 잡으므로, 다른 모듈 컨트롤러가 `AccessGuard` 를 불러 난 예외도 같은 표로 답한다.

## 소스

- `authz/src/main/kotlin/io/telos/portal/authz/adapter/me/restIn/MeController.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/me/restIn/PermissionsController.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/me/restIn/MeResponses.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/me/restIn/OidcClaims.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/members/restIn/TeamMembersController.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/members/restIn/TeamMembersResponses.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/common/web/AccessGuard.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/common/web/ResourceNames.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/common/web/PolicyRevisionFilter.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/common/web/AuthzExceptionHandler.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/application/service/AuthorizeUseCase.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/application/service/PermissionsUseCase.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/application/service/ResolvePrincipalUseCase.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/application/service/TeamMembersUseCase.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/application/service/support/PolicyEvaluator.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/application/service/support/PolicyStore.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/policy/fileOut/FilePolicySourceAdapter.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/condition/celOut/CelConditionAdapter.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/audit/jdbcOut/JdbcAuditAdapter.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/adapter/common/schedule/PolicyReloader.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/domain/model/Resources.kt`
- `authz/src/main/kotlin/io/telos/portal/authz/domain/model/ActionCatalog.kt`
