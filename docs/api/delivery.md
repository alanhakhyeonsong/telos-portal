# delivery API

앱 목록, 빌드, 이미지, 배포 기록, 롤백, 점진 배포(블루그린·카나리), 저장소 연결, 운영 > 테넌트(팀 등록)를 맡는 도메인 모듈이다. 컨트롤러는 `telos.portal.delivery.enabled=true` 일 때 켜진다(`@DeliveryEnabled`). 도구(Jenkins, Argo CD, Harbor, GitHub)를 부르는 유스케이스는 `telos.portal.delivery.poll.enabled=true` 일 때만 빈이 생긴다(`@DeliveryPollEnabled`). 이 설정이 꺼져 있으면 컨트롤러가 `ObjectProvider.ifAvailable` 로 포트를 찾지 못해 503 `TOOLS_DISABLED` 로 답한다. 배포 기록 조회(`/deliveries`)만 예외로, DB 만 읽어 `@DeliveryEnabled` 로 동작한다. 소스는 `delivery/src/main/kotlin/io/telos/portal/delivery/` 다.

도구 이벤트 수신(`/hooks/delivery/ci-engine`, `/hooks/delivery/gitops-cd`)은 이 문서에서 다루지 않는다: [도구 이벤트 수신](hooks.md).

공통 규약(problem+json 오류 본문, 커서 목록, SSE, 인증, CSRF, traceId)은 [공통 규약](README.md#오류-본문)을 따른다. 아래 오류 표에는 이 모듈과 이 엔드포인트에 고유한 것만 적는다. 모든 사용자 엔드포인트에 공통인 것은 다음과 같다.

| 상태 | code | 언제 |
|---|---|---|
| 401 | `UNAUTHENTICATED`, `INVALID_IDENTITY` | 로그인이 없거나 신원이 불완전하다 |
| 403 | `ACCESS_DENIED` | 자기 팀 리소스인데 그 액션 권한이 없다(`AccessGuard.require`) |
| 403 | `CSRF_INVALID` | POST 의 CSRF 토큰이 틀렸다 |
| 404 | `NOT_FOUND` | 다른 팀 리소스다(존재를 알리지 않는다) |
| 400 | `INVALID_IDENTIFIER` | 경로 변수(팀, 앱, 환경, 커밋 SHA)가 식별자 규칙에 맞지 않는다. 인가 판정보다 먼저 검사한다 |

## 엔드포인트 요약

| 메서드 | 경로 | 액션(TRN) | 성공 | 설명 |
|---|---|---|---|---|
| GET | `/api/apps` | `deploy:Read` (`app`, 환경마다) | 200 | 앱 목록 |
| GET | `/api/teams/{team}/apps/{app}/builds` | `build:Read` (`managementApp`) | 200 | 최근 빌드 |
| GET | `/api/teams/{team}/apps/{app}/builds/source` | `build:Read` (`managementApp`) | 200 | 빌드 출처 (자기 Job, 함께 게시한 앱) |
| POST | `/api/teams/{team}/apps/{app}/builds` | `build:Run` (`managementApp`) | 202 | 빌드 실행 |
| GET | `/api/teams/{team}/apps/{app}/builds/queue/{queueId}` | `build:Read` (`managementApp`) | 200 | 실행 큐 상태 |
| POST | `/api/teams/{team}/apps/{app}/builds/{number}/stop` | `build:Cancel` (`managementApp`) | 202 | 빌드 중단 |
| GET | `/api/teams/{team}/apps/{app}/builds/{number}/log` | `build:Read` (`managementApp`) | 200 SSE | 빌드 로그 스트림 |
| GET | `/api/teams/{team}/apps/{app}/images` | `image:Read` (`managementApp`) | 200 | 이미지 목록 |
| GET | `/api/teams/{team}/apps/{app}/environments/{environment}/deliveries` | `deploy:Read` (`app`) | 200 | 배포 기록 목록 |
| GET | `/api/teams/{team}/apps/{app}/environments/{environment}/deliveries/{commitSha}` | `deploy:Read` (`app`) | 200 | 배포 기록 하나 (`?build=` 로 빌드 지정) |
| POST | `/api/teams/{team}/apps/{app}/environments/{environment}/rollback` | `deploy:Rollback` (`app`) | 202 | 롤백 |
| GET | `/api/teams/{team}/apps/{app}/environments/{environment}/rollout` | `deploy:Read` (`app`) | 200 | 점진 배포 상태 |
| POST | `/api/teams/{team}/apps/{app}/environments/{environment}/rollout/actions` | `deploy:Advance`·`deploy:Abort` (`app`) | 200 | 진행·전환·중단 |
| PUT | `/api/teams/{team}/apps/{app}/strategy` | `app:Configure` (`app`, 자동 배포 환경) | 202 | 배포 전략 변경 |
| POST | `/api/teams/{team}/apps` | `repo:Connect` (`managementApp`) | 202 | 저장소 연결 요청 |
| GET | `/api/teams/{team}/apps/{app}/connection` | `repo:Read` (`managementApp`) | 200 | 저장소 연결 상태 |
| GET | `/api/platform/tenants` | `platform:Read` (`platform("tenants")`) | 200 | 테넌트 목록 |
| GET | `/api/platform/tenant-registration/options` | `platform:Read` (`platform("tenants")`) | 200 | 팀 등록 폼 선택지 |
| POST | `/api/platform/tenants` | `platform:RegisterTenant` (`platform("tenants")`) | 201 | 팀 등록(카탈로그 PR) |
| GET | `/api/platform/tenants/{tenant}/registration` | `platform:Read` (`platform("tenants")`) | 200 | 팀 등록 상태 |

TRN 은 authz `ResourceNames` 로만 만든다.

| 함수 | TRN | 쓰는 곳 |
|---|---|---|
| `app(environment, team, app)` | `trn:telos:<논리 환경>:<team>:app/<app>` | 배포 기록, 롤백, 점진 배포(전략 변경은 앱의 CI 자동 배포 환경). 경로의 CLUSTER_ID 를 `telos.portal.environments` 대응표로 논리 환경(alpha, beta, prod)으로 바꾼다. 대응표에 없으면 404 `ENVIRONMENT_NOT_FOUND` |
| `appOrNull(...)` | 위와 같다 | 앱 목록. 대응표에 없는 환경은 null 이라 목록에서 빠진다 |
| `managementApp(team, app)` | `trn:telos:mgmt:<team>:app/<app>` | 빌드, 이미지, 저장소 연결 |
| `platform("tenants")` | `trn:telos:mgmt:*:platform/tenants` | 운영 > 테넌트. 플랫폼 바인딩에서만 열린다 |

식별자 규칙(`domain/model/Identifiers.kt`):

| 값 | 규칙 |
|---|---|
| 팀(`team`, `tenant`) | RFC 1123 라벨, 42자 이하 `^[a-z0-9]([-a-z0-9]{0,40}[a-z0-9])?$` (ADR 0032) |
| 앱(`app`), 환경(`environment`) | RFC 1123 라벨 `^[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?$` |
| 커밋 SHA | `^[0-9a-f]{40}$` |
| 빌드 번호, 큐 ID | 양의 정수. 0 이하면 400 `INVALID_IDENTIFIER`("번호 형식이 아닙니다"), 숫자가 아니면 MVC 400 `BAD_REQUEST` |

## 앱 목록

`GET /api/apps`

- 인가: 판정 실패로 요청을 거부하지 않는다. 앱마다 환경별로 `deploy:Read` 를 `appOrNull(environment, team, app)` 에 판정(`AccessGuard.allowed`, 감사 기록에 남는다)해 보이는 환경만 담는다. 보이는 환경이 하나도 없는 앱은 빠진다.
- 범위: 플랫폼 역할이 없으면 사용자 팀(`principal.teams`)만, 있으면 모든 팀이다.
- 원본: Argo CD(gitops-cd) 의 테넌트 Application 전체다(`ListAppsUseCase`). 테넌트 저장소는 읽지 않는다.
- 쿼리:

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `limit` | integer | 1~100 | 20 |
| `cursor` | string | 앞 쪽의 `nextCursor`. 안은 (팀, 앱) | 없음 |

- 정렬: 팀, 앱 이름 오름차순. `environments` 는 환경 이름 오름차순.
- 요청 본문: 없음
- 응답: 200, `{ items, nextCursor }`

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `items[].tenant` | string | 아니오 | 팀 ID |
| `items[].app` | string | 아니오 | 앱 이름 |
| `items[].environments[].environment` | string | 아니오 | 환경(CLUSTER_ID) |
| `items[].environments[].syncStatus` | string | 아니오 | `SYNCED`, `OUT_OF_SYNC`, `UNKNOWN` |
| `items[].environments[].healthStatus` | string | 아니오 | `HEALTHY`, `PROGRESSING`, `DEGRADED`, `SUSPENDED`, `MISSING`, `UNKNOWN` |
| `items[].environments[].deployEnv` | boolean | 아니오 | 테넌트의 CI 배포 환경이면 true. 롤백이 즉시 커밋이고, 아니면 PR 이다. `app.yaml` 의 `autoDeploy` 와는 다른 값이다 |
| `items[].environments[].awaitingFirstDeploy` | boolean | 아니오 | Argo CD 가 아직 한 번도 동기화하지 못했다(동기화 리비전 없음). 배포 기록과 롤백 대상이 없다 |
| `nextCursor` | string | 예 | 마지막 쪽이면 null |

```json
{
  "items": [
    {
      "tenant": "team-sample",
      "app": "hello",
      "environments": [
        {
          "environment": "alpha-kr1",
          "syncStatus": "SYNCED",
          "healthStatus": "HEALTHY",
          "deployEnv": true,
          "awaitingFirstDeploy": false
        }
      ]
    }
  ],
  "nextCursor": null
}
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_PAGE_REQUEST` | `limit` 범위 밖, `cursor` 형식 오류 |
| 503 | `TOOLS_DISABLED` | 도구 연결(주기 조회 설정)이 꺼져 있다. 판정보다 먼저 검사한다 |
| 502 | `TOOL_API_FAILED` | Argo CD 호출 실패(역할 이름 `gitops-cd`) |

## 빌드

빌드는 Management 의 Jenkins(ci-engine) 에서 돈다. Job 경로는 `<tenant>/<app>/<CI 브랜치>` 다(`JenkinsCiControlAdapter`, 브랜치는 설정 `ciBranch`). Jenkins 호출 실패는 모두 502 `TOOL_API_FAILED`(`ci-engine 호출에 실패했습니다 (HTTP <상태>)`)다. 모든 빌드 엔드포인트에서 도구 연결이 꺼져 있으면 판정 뒤 503 `TOOLS_DISABLED` 다.

### 빌드 출처

`GET /api/teams/{team}/apps/{app}/builds/source`

자기 CI Job 이 없고 같은 팀 다른 앱의 빌드가 이미지를 함께 게시하는 앱(파이프라인 `alsoPublish`, 예: `platform/portal-api` 빌드가 `portal-provisioner` 에도 같은 digest 를 쓴다)을 알린다. 화면은 이 결과로 빌드 실행을 막고, 빌드 번호에 게시한 앱 이름을 붙이고(`portal-api 빌드 #19`), 게시한 앱의 빌드 탭으로 안내한다.

- 인가: 액션 `build:Read`, TRN `managementApp(team, app)`
- 판정(`BuildSourceUseCase`):
  1. 자기 배포 브랜치 Job(`<tenant>/<app>/<CI 브랜치>`)이 있으면 `ownJob=true`, `publishedBy=null`. 대부분의 앱은 Jenkins 한 번만 묻는다.
  2. 없으면 CI 배포 환경(`DeployEnvPolicy.pick`)에 동기화된 리비전의 `values-image.yaml` 의 `trace.buildId` 를 읽는다. Jenkins `BUILD_TAG`(`jenkins-<팀>-<앱>-<CI 브랜치>-<번호>`)라 팀과 브랜치를 빼면 게시한 앱 이름이 남는다(`BuildPublishers`).
  3. 아직 배포 전이거나, 빌드 ID 형식이 다르거나(손으로 고친 값 파일), 자기 앱 이름이면 `publishedBy=null`.
- 응답: 200

| 필드 | 타입 | null | 설명 |
|---|---|---|---|
| `ownJob` | boolean | 아니오 | 앱의 배포 브랜치 CI Job 이 있다 |
| `publishedBy` | string | 예 | 자기 Job 이 없을 때 이미지를 함께 게시하는 같은 팀 앱 이름. 모르면 null |

```json
{ "ownJob": false, "publishedBy": "portal-api" }
```

- 오류: 400 `INVALID_IDENTIFIER`, 403·404(인가), 502 `TOOL_API_FAILED`(역할 `ci-engine`, `gitops-cd`, `source-control`), 503 `TOOLS_DISABLED`

### 최근 빌드

`GET /api/teams/{team}/apps/{app}/builds`

- 인가: 액션 `build:Read`, TRN `trn:telos:mgmt:<team>:app/<app>` (`managementApp`)
- 경로 변수·쿼리:

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `team` | string | RFC 1123 라벨 | |
| `app` | string | RFC 1123 라벨 | |
| `limit` | integer | 1~100 | 20 |

- 정렬: 최신 빌드부터. Jenkins 가 남긴 범위(최근 30개)뿐이라 `nextCursor` 는 늘 null 이고 `cursor` 쿼리는 받지 않는다.
- 요청 본문: 없음
- 응답: 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `items[].number` | integer | 아니오 | 빌드 번호 |
| `items[].sourceSha` | string | 아니오 | 소스 커밋 SHA |
| `items[].result` | string | 예 | `SUCCESS`, `FAILURE`, `ABORTED`. 진행 중이면 null |
| `items[].startedAt` | string(ISO-8601) | 아니오 | |
| `items[].finishedAt` | string(ISO-8601) | 예 | 진행 중이면 null |
| `nextCursor` | string | 예 | 늘 null |

```json
{
  "items": [
    {
      "number": 12,
      "sourceSha": "3f2c1a9e8b7d6c5f4a3b2c1d0e9f8a7b6c5d4e3f",
      "result": "SUCCESS",
      "startedAt": "2026-11-28T03:10:00Z",
      "finishedAt": "2026-11-28T03:14:21Z"
    }
  ],
  "nextCursor": null
}
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_PAGE_REQUEST` | `limit` 범위 밖 |
| 502 | `TOOL_API_FAILED` | Jenkins 호출 실패 |
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다 |

Job 이 없으면 빈 목록이다(`JenkinsClient.recentBuilds` 가 null, `JenkinsCiBuildAdapter` 가 빈 목록으로 바꾼다).

### 빌드 실행

`POST /api/teams/{team}/apps/{app}/builds`

- 인가: 액션 `build:Run`, TRN `managementApp`
- 동작: Jenkins `buildWithParameters` 로 파라미터 기본값 실행을 건다. 비동기 접수다.
- 요청 본문: 없음
- 응답: 202, 헤더 `Location: <현재 요청 URI>/queue/{queueId}`

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `queueId` | integer | 아니오 | Jenkins 전체 큐 번호 |

```json
{ "queueId": 4821 }
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 404 | `BUILD_NOT_FOUND` | 그 앱의 CI Job 이 없다(큐 ID 를 받지 못했다) |
| 502 | `TOOL_API_FAILED` | Jenkins 호출 실패 |
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다 |

```mermaid
sequenceDiagram
    participant B as "Browser(FE)"
    participant A as "portal-api BuildController"
    participant G as "AccessGuard"
    participant U as "BuildUseCase"
    participant J as "Jenkins (ci-engine)"

    B->>A: POST /api/teams/{team}/apps/{app}/builds
    A->>A: TenantId, AppName 검사 (400 INVALID_IDENTIFIER)
    A->>G: require(build:Run, trn:telos:mgmt:team:app/app)
    G-->>A: 허용 (아니면 403 또는 404)
    A->>U: run(AppKey)
    U->>J: buildWithParameters (job tenant/app/ciBranch)
    J-->>U: 큐 ID (없으면 null)
    U-->>A: queueId (null 이면 404 BUILD_NOT_FOUND)
    A-->>B: 202 Location .../builds/queue/{queueId}
    loop "화면이 상태를 볼 때"
        B->>A: GET .../builds/queue/{queueId}
        A->>U: queue(AppKey, queueId)
        U->>J: 큐 항목 조회
        J-->>U: cancelled, executable.number
        U-->>A: WAITING, STARTED(buildNumber), CANCELLED
        A-->>B: 200
    end
```

### 실행 큐 상태

`GET /api/teams/{team}/apps/{app}/builds/queue/{queueId}`

- 인가: 액션 `build:Read`, TRN `managementApp`
- 경로 변수: `queueId` integer, 양수
- 동작: Jenkins 큐 항목의 Job 주소가 이 앱의 Job 경로로 끝날 때만 그 앱의 것으로 본다. 다른 앱의 큐 번호면 404 다.
- 요청 본문: 없음
- 응답: 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `state` | string | 아니오 | `WAITING`(대기), `STARTED`(빌드 시작), `CANCELLED`(취소) |
| `buildNumber` | integer | 예 | `STARTED` 일 때만 값이 있다 |

```json
{ "state": "STARTED", "buildNumber": 13 }
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | `queueId` 가 0 이하 |
| 404 | `BUILD_NOT_FOUND` | 큐 항목이 없거나(만료 포함) 이 앱의 것이 아니다 |
| 502 | `TOOL_API_FAILED` | Jenkins 호출 실패 |

### 빌드 중단

`POST /api/teams/{team}/apps/{app}/builds/{number}/stop`

- 인가: 액션 `build:Cancel`, TRN `managementApp`
- 동작: 중단 요청만 받는다. 이미 끝난 빌드도 Jenkins 가 받으면 202 다.
- 요청 본문: 없음
- 응답: 202, 본문 없음
- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | `number` 가 0 이하 |
| 404 | `BUILD_NOT_FOUND` | Job 이나 빌드가 없다 |
| 502 | `TOOL_API_FAILED` | Jenkins 호출 실패 |

### 빌드 로그 (SSE)

`GET /api/teams/{team}/apps/{app}/builds/{number}/log`

- 인가: 액션 `build:Read`, TRN `managementApp`
- 응답 형식: `text/event-stream` (SSE 다. `BuildLogStreamer`)
- 요청 헤더:

| 이름 | 규칙 | 기본값 |
|---|---|---|
| `Last-Event-ID` | 이어 받을 위치(0 이상 정수). 숫자가 아니거나 음수면 0 으로 본다 | 0 |

- 동작: 첫 조각은 요청 스레드에서 읽는다. 빌드가 없거나 Jenkins 가 실패하면 스트림을 열기 전에 problem+json 으로 답한다. 그 뒤로는 가상 스레드가 1초마다 Jenkins `progressiveText` 를 이어 읽어 보낸다. Jenkins 콘솔 주석(`ESC[8mha:...ESC[0m`)은 뺀다. 로그는 저장하지 않는다.
- 상한:

| 항목 | 값 | 닿으면 |
|---|---|---|
| 동시 스트림 | 20 | 503 `TOOLS_BUSY` (스트림을 열지 않는다) |
| 스트림 하나가 보낸 양 | 4 Mi (보낸 `text` 의 문자 수 합) | `end` 이벤트 `reason: BYTE_LIMIT` |
| 스트림 하나의 시간 | 15분 | `end` 이벤트 `reason: TIME_LIMIT` |

- 이벤트:

| 이벤트 | `id` | `data` (JSON) | 설명 |
|---|---|---|---|
| `log` | 다음 위치 | `{ "text": string }` | 로그 조각. 빈 조각은 보내지 않는다 |
| `end` | 없음 | `{ "reason": string, "next": integer }` | `reason` 은 `COMPLETED`(빌드 끝남), `BYTE_LIMIT`, `TIME_LIMIT`. 상한으로 끝나면 `next` 를 `Last-Event-ID` 로 다시 연결한다 |

```
event: log
id: 2048
data: {"text":"[Pipeline] stage\n[Pipeline] { (build)\n"}

event: end
data: {"reason":"COMPLETED","next":10240}
```

- 오류(스트림을 열기 전):

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | `number` 가 0 이하 |
| 404 | `BUILD_NOT_FOUND` | Job 이나 빌드가 없다 |
| 502 | `TOOL_API_FAILED` | Jenkins 호출 실패 |
| 503 | `TOOLS_BUSY` | 동시 스트림 20개에 닿았다 |
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다 |

스트림 중간에 Jenkins 호출이 실패하면 `SseEmitter.completeWithError` 로 닫는다. 이때 화면이 받는 마지막 프레임 모양은 (코드 미확인).

## 이미지

`GET /api/teams/{team}/apps/{app}/images`

- 인가: 액션 `image:Read`, TRN `trn:telos:mgmt:<team>:app/<app>` (`managementApp`). 레지스트리 robot 은 모든 팀 프로젝트를 읽을 수 있어 팀 범위는 이 판정이 막는다.
- 원본: Harbor(container-registry) 프로젝트 `<team>` 의 저장소 `<app>` 아티팩트. 프로젝트나 저장소가 없으면 빈 목록이다.
- 쿼리:

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `limit` | integer | 1~100. `cursor` 가 있으면 무시하고 커서 안의 쪽 크기를 쓴다 | 20 |
| `cursor` | string | 앞 쪽의 `nextCursor`. 안은 (Harbor 쪽 번호, 쪽 크기) | 없음(1쪽) |

- 정렬: push 시각 내림차순
- 요청 본문: 없음
- 응답: 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `items[].digest` | string | 아니오 | `sha256:<64자>`. 배포 기준 값이다(ADR 0013) |
| `items[].tags` | array<string> | 아니오 | 사람이 읽는 태그. 없으면 빈 배열 |
| `items[].pushedAt` | string(ISO-8601) | 예 | |
| `items[].size` | integer | 아니오 | 바이트 |
| `items[].signed` | boolean | 아니오 | 서명 있음 |
| `items[].sbom` | boolean | 아니오 | SBOM 있음 |
| `items[].vulnerabilities` | object | 예 | 스캔이 없으면 null |
| `items[].vulnerabilities.status` | string | 아니오 | 스캐너 상태 원문(예: `Success`) |
| `items[].vulnerabilities.critical`, `high`, `medium`, `low`, `total` | integer | 아니오 | 심각도별 개수 |
| `nextCursor` | string | 예 | 마지막 쪽이면 null |

```json
{
  "items": [
    {
      "digest": "sha256:9b2f4c1d0e8a7f6b5c4d3e2f1a0b9c8d7e6f5a4b3c2d1e0f9a8b7c6d5e4f3a2b",
      "tags": ["3f2c1a9"],
      "pushedAt": "2026-11-28T03:14:00Z",
      "size": 48213345,
      "signed": true,
      "sbom": true,
      "vulnerabilities": { "status": "Success", "critical": 0, "high": 1, "medium": 4, "low": 9, "total": 14 }
    }
  ],
  "nextCursor": "<불투명 문자열>"
}
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_PAGE_REQUEST` | `limit` 범위 밖, `cursor` 형식 오류(쪽 번호 1 미만, 쪽 크기 1~100 밖) |
| 502 | `TOOL_API_FAILED` | Harbor 호출 실패(`container-registry 호출에 실패했습니다`) |
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다. 판정 뒤에 검사한다 |

## 배포 기록

배포 기록은 빌드(이미지) 하나가 한 환경에 닿기까지를 한 행으로 추적한다(`delivery_record`, 키는 팀·앱·환경·소스 커밋 SHA·빌드 번호, Flyway V6). 같은 커밋을 다시 빌드하면 이미지가 달라 따로 배포·롤백되므로 행도 따로다(계획 portal-progressive-delivery-fixes FX-D1). 빌드를 보지 못하고 연 기록(GitOps·동기화로 처음 본 커밋)은 빌드 번호가 null 이고 커밋마다 하나다. V6 이전에 같은 커밋 재빌드가 한 행에 합쳐진 과거 기록은 고치지 않는다(어느 빌드가 언제 배포됐는지 복원할 근거가 없다). 포털 DB 만 읽으므로 도구 연결이 꺼져 있어도 동작한다. 기록을 바꾸는 쪽은 [배포 기록 갱신](#배포-기록-갱신-주기-조회와-이벤트)이다.

### 배포 기록 목록

`GET /api/teams/{team}/apps/{app}/environments/{environment}/deliveries`

- 인가: 액션 `deploy:Read`, TRN `trn:telos:<논리 환경>:<team>:app/<app>` (`app`). 환경마다 판정한다.
- 경로 변수·쿼리:

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `team`, `app`, `environment` | string | RFC 1123 라벨. `environment` 는 CLUSTER_ID(예: `alpha-kr1`) | |
| `limit` | integer | 1~100 | 20 |
| `cursor` | string | 앞 쪽의 `nextCursor`. 안은 (처음 본 시각 에포크 마이크로초, 기록 UUID) | 없음 |

- 정렬: 처음 본 시각(`firstSeenAt`) 내림차순, 같으면 내부 id 내림차순. 하나 더 읽어 다음 쪽을 판정한다.
- 요청 본문: 없음
- 응답: 200, `{ items: [배포 기록], nextCursor }`. 배포 기록 필드는 아래 [배포 기록 하나](#배포-기록-하나)와 같다.
- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_PAGE_REQUEST` | `limit` 범위 밖, `cursor` 형식 오류 |
| 404 | `ENVIRONMENT_NOT_FOUND` | 환경이 `telos.portal.environments` 대응표에 없다(판정 전) |

### 배포 기록 하나

`GET /api/teams/{team}/apps/{app}/environments/{environment}/deliveries/{commitSha}?build={buildNumber}`

- 인가: 액션 `deploy:Read`, TRN `app`
- 경로 변수: `commitSha` 소문자 16진수 40자. 판정 전에 검사한다.
- 쿼리: `build`(선택, 정수) 그 커밋의 빌드 번호. 없으면 그 커밋의 가장 새 빌드 기록이다(빌드 번호 null 기록은 마지막).
- 요청 본문: 없음
- 응답: 200. 아직 없는 단계는 null 이다.

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `tenant` | string | 아니오 | |
| `app` | string | 아니오 | |
| `environment` | string | 아니오 | CLUSTER_ID |
| `commitSha` | string | 아니오 | 소스 커밋 SHA |
| `status` | string | 아니오 | [배포 기록 상태](#배포-기록-상태와-전이) |
| `build` | object | 예 | CI 빌드 |
| `build.number` | integer | 아니오 | |
| `build.result` | string | 예 | `SUCCESS`, `FAILURE`, `ABORTED`. 진행 중이면 null |
| `build.startedAt` | string(ISO-8601) | 예 | 시작을 관찰하지 못했으면 null |
| `build.finishedAt` | string(ISO-8601) | 예 | |
| `image` | object | 예 | 빌드 성공 때 실린 이미지 |
| `image.digest` | string | 아니오 | `sha256:<64자>` |
| `image.signed` | boolean | 예 | 서명을 확인하지 못했으면 null |
| `gitops` | object | 예 | CI 가 GitOps 저장소에 반영한 커밋 |
| `gitops.revision` | string | 아니오 | GitOps 커밋 SHA |
| `gitops.appliedAt` | string(ISO-8601) | 아니오 | |
| `sync` | object | 예 | Argo CD 동기화 관찰 |
| `sync.revision` | string | 아니오 | 동기화된 GitOps 커밋 |
| `sync.syncStatus` | string | 아니오 | `SYNCED`, `OUT_OF_SYNC`, `UNKNOWN` |
| `sync.healthStatus` | string | 아니오 | `HEALTHY`, `PROGRESSING`, `DEGRADED`, `SUSPENDED`, `MISSING`, `UNKNOWN` |
| `sync.observedAt` | string(ISO-8601) | 아니오 | |
| `deployedAt` | string(ISO-8601) | 예 | 처음 `DEPLOYED` 가 된 시각. 롤백으로 다시 동기화돼도 바뀌지 않는다. 배포 전이거나 V4 이전 기록이면 null |
| `firstSeenAt` | string(ISO-8601) | 아니오 | 처음 본 시각(마이크로초 정밀도). 화면은 기록 시각으로 `build.startedAt` 을 먼저 쓴다 |
| `updatedAt` | string(ISO-8601) | 아니오 | |

```json
{
  "tenant": "team-sample",
  "app": "hello",
  "environment": "alpha-kr1",
  "commitSha": "3f2c1a9e8b7d6c5f4a3b2c1d0e9f8a7b6c5d4e3f",
  "status": "DEPLOYED",
  "build": { "number": 12, "result": "SUCCESS", "startedAt": "2026-11-28T03:10:00Z", "finishedAt": "2026-11-28T03:14:21Z" },
  "image": { "digest": "sha256:9b2f4c1d0e8a7f6b5c4d3e2f1a0b9c8d7e6f5a4b3c2d1e0f9a8b7c6d5e4f3a2b", "signed": true },
  "gitops": { "revision": "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678", "appliedAt": "2026-11-28T03:14:21Z" },
  "sync": {
    "revision": "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678",
    "syncStatus": "SYNCED",
    "healthStatus": "HEALTHY",
    "observedAt": "2026-11-28T03:16:02Z"
  },
  "deployedAt": "2026-11-28T03:16:02Z",
  "firstSeenAt": "2026-11-28T03:10:05.123456Z",
  "updatedAt": "2026-11-28T03:16:03Z"
}
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 404 | `DELIVERY_NOT_FOUND` | 그 범위에 그 커밋(빌드)의 기록이 없다 |
| 404 | `ENVIRONMENT_NOT_FOUND` | 환경이 대응표에 없다 |

### 배포 기록 상태와 전이

상태 값(`DeliveryStatus`, design.md §3.11.3). 단계(stage)는 앞으로만 간다.

| 상태 | 단계 | 실패 | 뜻 |
|---|---|---|---|
| `BUILDING` | 0 | 아니오 | CI 빌드가 시작됐다 |
| `CI_FAILED` | 1 | 예 | 빌드가 실패(`FAILURE`, `ABORTED`)했다 |
| `CI_SUCCEEDED` | 1 | 아니오 | 빌드가 성공했다(이미지 digest 를 함께 싣는다) |
| `GITOPS_APPLIED` | 2 | 아니오 | CI 봇이 GitOps 저장소에 이 커밋의 이미지를 반영했다 |
| `SYNC_FAILED` | 3 | 예 | Argo CD 동기화 작업 자체가 실패했다 |
| `DEGRADED` | 3 | 예 | 동기화됐지만 앱이 Degraded 다 |
| `DEPLOYED` | 3 | 아니오 | Synced + Healthy |
| `SUPERSEDED` | 3 | 아니오 | GitOps 에 반영됐지만 다른 소스 커밋이 배포돼 끝났다(뒤 커밋이 먼저 배포, GitOps 되돌리기) |

관찰 → 목표 상태:

| 관찰 | 목표 상태 | 비고 |
|---|---|---|
| `BuildStarted` | `BUILDING` | (커밋, 빌드 번호) 기록을 연다. 같은 커밋의 빌드 번호 null 기록이 있으면 그 행을 채운다 |
| `BuildFinished` (SUCCESS) | `CI_SUCCEEDED` | 위와 같다 |
| `BuildFinished` (그 밖) | `CI_FAILED` | 위와 같다 |
| `GitOpsApplied` | `GITOPS_APPLIED` | 기록을 연다 |
| `SyncObserved` operationFailed | `SYNC_FAILED` | 기록을 열지 않는다 |
| `SyncObserved` Synced + Healthy | `DEPLOYED` | 기록을 열지 않는다 |
| `SyncObserved` Synced + Degraded | `DEGRADED` | 기록을 열지 않는다 |
| `SyncObserved` 그 밖(Progressing, OutOfSync 등) | 바꾸지 않는다 | |
| `Superseded(by)` | `SUPERSEDED` | 지금 `GITOPS_APPLIED` 이고 `by` 가 자기 기록(커밋·빌드)이 아닐 때만. 같은 커밋의 앞 빌드도 끝낸다 |

기록 고르기(빌드 단위, FX-D1):

- 빌드 관찰은 (커밋, 빌드 번호) 기록에 쓴다. 같은 커밋에 더 새 빌드 기록이 이미 있으면 옛 빌드 기록은 새로 열지 않는다(조회 창의 앞 빌드가 V6 이전에 합쳐진 기록 위에 새 행으로 생기는 것을 막는다).
- GitOps 반영·동기화 관찰은 그 리비전 값 파일의 `trace.buildId`(Jenkins `BUILD_TAG`) 끝 번호로 기록을 고른다. 읽지 못하면 그 커밋의 가장 새 빌드 기록이다. digest 는 쓰지 않는다(재빌드가 재현 가능하면 같을 수 있다).
- 동기화 판정은 값 파일이 가리키는 빌드 기록 하나에만 한다. 그래서 같은 커밋 재빌드의 점진 배포 정지·미리보기(`Suspended`·`Progressing`) 동안 새 빌드 기록은 `GITOPS_APPLIED` 에 머물고, "지금 배포된 버전"은 운영 중인 앞 빌드로 남는다. 중단(`Degraded`)은 새 빌드 기록만 `DEGRADED` 다.

전이 규칙(`DeliveryRecord.apply`, `DeliveryStatus.canAdvanceTo`):

- 더 뒤 단계로는 언제나 간다. 이벤트가 빠지면 단계를 건너뛸 수 있다(예: `BUILDING` → `DEPLOYED`).
- 같은 단계에서는 실패 상태에서 다른 결과로만 간다(`CI_FAILED` → `CI_SUCCEEDED` 재시도 성공, `DEGRADED` → `DEPLOYED`, `SYNC_FAILED` → `DEGRADED` 등). 같은 단계의 CI 재시도는 더 새 빌드 번호여야 한다.
- 앞 단계로 되돌리는 관찰은 무시한다.
- `DEPLOYED` 기록이 다른 리비전으로 다시 동기화되면(롤백으로 되돌아옴) 상태는 그대로 두고 `sync` 만 새로 한다. 같은 리비전의 반복 관찰은 무시한다.
- 재동기화 대기(`resyncPending`): `DEPLOYED` 기록을 다른 리비전이 다시 가리키는데 Synced 이고 건강 상태가 `Progressing`·`Suspended`·`Degraded` 이면(이전 빌드로 되돌린 롤백 커밋이 점진 배포 단계에서 정지·중단됨) 상태는 `DEPLOYED` 그대로 두고 `sync` 에 그 건강 상태를 남긴다. 대기 중에는 건강 상태가 바뀔 때마다 쓰고, Healthy 가 되면 대기가 끝난다. 정상 기록의 같은 리비전 일시 비정상(Pod 재시작 등)은 무시한다. 지금 배포 중인 기록 자체에 이미지와 무관한 커밋(설정·전략 변경)이 들어가 점진 배포가 정지·진행 중인 것도 대기가 아니다(`DeliveryRecorder` 가 범위의 지금 배포인지 보고 무시한다). 롤링 롤백의 짧은 `Progressing` 동안에도 대기이고, 그동안 화면은 Git 이 앞선 것으로 본다(의도한 동작). 목록 배지는 대기 중 정지·진행이면 "되돌리는 중", 중단이면 "되돌리기 중단" 이다. 화면에서는 `status: DEPLOYED` 이고 `sync.healthStatus` 가 `HEALTHY` 가 아닌 기록이다(2026-12-06 되돌리기로 시작한 카나리 중단에서 그 카나리를 롤백 대상으로 제안한 오류 수정).
- 같은 커밋의 더 새 빌드는 새 기록이다(V6 부터). 이전에는 한 행의 `build`, `image` 를 덮어써서 정지·중단한 재빌드가 "배포됨"으로 보였다(2026-12-06 화면 검증 I1).

```mermaid
flowchart LR
    BUILDING["BUILDING"] --> CI_FAILED["CI_FAILED"]
    BUILDING --> CI_SUCCEEDED["CI_SUCCEEDED"]
    CI_FAILED -->|"재빌드 성공"| CI_SUCCEEDED
    CI_SUCCEEDED --> GITOPS_APPLIED["GITOPS_APPLIED"]
    GITOPS_APPLIED --> DEPLOYED["DEPLOYED"]
    GITOPS_APPLIED --> SYNC_FAILED["SYNC_FAILED"]
    GITOPS_APPLIED --> DEGRADED["DEGRADED"]
    GITOPS_APPLIED -->|"다른 커밋이 배포됨"| SUPERSEDED["SUPERSEDED"]
    SYNC_FAILED -->|"같은 단계 다른 결과"| DEPLOYED
    DEGRADED -->|"같은 단계 다른 결과"| DEPLOYED
    SYNC_FAILED --> DEGRADED
    DEGRADED --> SYNC_FAILED
```

그림은 주요 경로만 그렸다. 뒤 단계로 건너뛰는 전이(예: `CI_SUCCEEDED` → `DEPLOYED`)도 모두 허용된다.

## 배포 기록 갱신 (주기 조회와 이벤트)

사용자 API 가 아니라 배포 기록을 채우는 흐름이다. 두 입구가 같은 `DeliveryReconciler.reconcile(AppSyncState)` 를 쓴다.

- 주기 조회: `DeliveryPollScheduler` 가 `telos.portal.delivery.poll.interval`(기본 60초, 첫 지연 10초) 마다 `PollDeliveriesUseCase.poll()` 을 부른다. Argo CD 의 테넌트 Application 전체를 돌며 앱(팀·앱·환경)마다 맞춘다. 앱 하나가 실패해도 다음 앱은 계속한다. 포털 복제본이 여럿이면 각자 조회하고, 관찰이 멱등이고 저장이 낙관적 잠금이라 결과는 같다.
- 이벤트: `/hooks/delivery/*` 가 `RefreshDeliveryUseCase.refresh()` 를 부른다. 이벤트 본문의 상태는 쓰지 않고 대상만 다시 계산한다. Jenkins 이벤트는 Job 경로 `<tenant>/<app>/<branch>` 에서 (CI 브랜치가 아니면 무시) 그 팀·앱의 CI 배포 환경(`DeployEnvPolicy.pick`)을, Argo CD 이벤트는 Application 이름으로 Argo CD 를 조회한다. 같은 대상의 조회가 진행 중이면 겹쳐 부르지 않는다(COALESCED).
- 함께 게시되는 앱(`alsoPublish`): 자기 Job 이 없어 빌드 관찰을 할 수 없다. 그래서 동기화된 리비전의 값 파일 `trace.buildId` 로 게시한 앱을 찾고(`BuildPublishers`, 빌드 출처 API 와 같은 규칙) 그 앱 Job 의 최근 빌드로 기록을 연다. 기록에 넣는 빌드는 끝났고 이 환경에 반영했으며 `deploy.json` 의 `apps` 에 이 앱이 있는 빌드뿐이다(같은 GitOps 커밋에 이 앱 값 파일도 썼다는 뜻). 진행 중·실패·다른 앱에만 쓴 빌드는 넣지 않는다. 진행 중에 기록을 열면 그 빌드가 이 앱을 쓰지 않았을 때 `BUILDING`·`BUILD_SUCCEEDED` 로 영영 남기 때문이다. 진행 상황은 게시한 앱의 빌드 탭에서 본다. 기록의 빌드 번호는 게시한 앱 Job 의 번호다. Jenkins 이벤트는 Job 의 앱만 바로 갱신하고, 함께 게시된 앱은 다음 주기 조회(60초 안)가 맞춘다.
- 기록 저장: `DeliveryRecorder` 가 읽기 → `DeliveryRecord.apply` → 버전 조건 저장을 하고, 겹치면 3번까지 다시 시도한다. 그래도 겹치면 `ConcurrentUpdateException`(409 `CONCURRENT_UPDATE`).

```mermaid
sequenceDiagram
    participant S as "DeliveryPollScheduler"
    participant H as "DeliveryEventController (/hooks)"
    participant P as "PollDeliveriesUseCase"
    participant RF as "RefreshDeliveryUseCase"
    participant R as "DeliveryReconciler"
    participant AC as "Argo CD (gitops-cd)"
    participant J as "Jenkins (ci-engine)"
    participant GH as "GitHub (source-control)"
    participant RC as "DeliveryRecorder"
    participant DB as "PostgreSQL (delivery_record)"

    alt "주기 조회 (기본 60초)"
        S->>P: poll()
        P->>AC: 테넌트 Application 전체 (applications)
        AC-->>P: AppSyncState 목록
    else "도구 이벤트"
        H->>RF: refresh(CiJob 또는 GitOpsApplication)
        RF->>AC: 대상 Application 다시 조회
        AC-->>RF: AppSyncState (없으면 IGNORED)
    end
    loop "앱(팀, 앱, 환경)마다"
        P->>R: reconcile(target)
        opt "동기화 리비전이 있다"
            R->>GH: 리비전의 values-image.yaml (trace.sourceSha, trace.buildId)
        end
        opt "CI 배포 환경 (DeployEnvPolicy)"
            Note over R: "buildId 가 다른 앱 Job 이면 그 앱의 빌드를 본다 (alsoPublish)"
            R->>J: 최근 빌드 (buildWindow)
            J-->>R: 빌드 번호, sourceSha, 결과, 이미지, 배포 결과
            R->>RC: BuildStarted / BuildFinished / GitOpsApplied
            RC->>DB: find, insert 또는 update(version)
        end
        opt "동기화 리비전이 있다"
            R->>RC: SyncObserved(revision, sync, health)
            RC->>DB: find, update(version)
            opt "Synced 이고 동기화 실패 아님"
                R->>DB: 최근 기록 (supersedeWindow)
                R->>GH: 동기화 리비전이 GITOPS_APPLIED 기록의 커밋을 포함하나
                R->>RC: Superseded(by 배포된 커밋)
                RC->>DB: update(version)
            end
        end
    end
```

Harbor 는 이 흐름에서 부르지 않는다. 이미지 digest 와 서명 여부는 Jenkins 빌드 결과(`CiBuild.image`)에서 온다(`DeliveryReconciler.observations`).

## 롤백

`POST /api/teams/{team}/apps/{app}/environments/{environment}/rollback`

- 인가: 액션 `deploy:Rollback`, TRN `trn:telos:<논리 환경>:<team>:app/<app>` (`app`). developer 는 Alpha·Beta, Prod 는 release-manager 이상이다(컨트롤러 KDoc, 정책 원본은 authz).
- 요청 본문(선택, 없어도 된다):

| 필드 | 타입 | 필수 | 규칙 |
|---|---|---|---|
| `targetCommitSha` | string | 아니오 | 소문자 16진수 40자. 비우면 바로 이전 배포로 되돌린다 |
| `targetBuildNumber` | integer | 아니오 | 그 커밋의 어느 빌드인지(같은 커밋 재빌드 구분, FX-D1). 1 이상, `targetCommitSha` 와 함께만. 비우면 그 커밋의 가장 최근 후보 |

```json
{ "targetCommitSha": "0c9d8e7f6a5b4c3d2e1f0a9b8c7d6e5f4a3b2c1d", "targetBuildNumber": 16 }
```

- 대상 고르기(`RollbackPlanner`, 같은 범위의 최근 기록 50개):
  - 지금 배포 중 = 재동기화 대기가 아닌 `DEPLOYED` 중 동기화 관찰이 가장 최근인 기록
  - 후보 = 그 밖의 `DEPLOYED` 기록 중 GitOps 반영 리비전(`gitops`)을 아는 것
  - Git 앞섬 = 지금 배포보다 나중에 관찰된 `GITOPS_APPLIED`·`DEGRADED`·재동기화 대기 `DEPLOYED` 기록(GitOps 리비전 있음). 있으면 지금 배포도 후보이고 지정이 없을 때의 대상이며, 앞섬 기록 자체는 후보가 아니다(Git 이 이미 가리킨다)
  - 기록은 빌드 단위다. 같은 커밋의 앞 빌드도 따로 후보다
  - 지정이 없으면 지금 것보다 먼저 본 후보 중 가장 최근, 지정이 있으면 후보 안에 있어야 한다(빌드 번호를 주면 그 빌드, 아니면 그 커밋의 가장 최근 후보)
- 동작: 대상 기록이 처음 GitOps 에 반영된 리비전의 `values-image.yaml` 을 그대로 되살린다(digest 와 `trace.sourceSha` 가 함께 맞는다). 되살린 파일에 대상 커밋 SHA 가 없으면 거부한다. 분기는 `DeployEnvPolicy.deployEnv` 다.
  - CI 배포 환경(Argo CD Application 라벨 `telos.io/deploy-env=true`, 라벨이 없으면 설정 `telos.portal.delivery.ci-environment` 와 같은 환경. 지금 프로필에서는 Alpha): 기본 브랜치에 바로 커밋, `mode: COMMIT`
  - 그 밖의 환경: 브랜치 `telos/rollback/<env>/<app>-<sha 7자>-<requestId 7자>` 로 PR, `mode: PULL_REQUEST`
  - 커밋·PR 제목은 `rollback(<app>): <env> <sha 7자>`, 본문에 요청 ID 와 사용자 이름이 들어간다.
- 응답: 202, 헤더 `Location: <요청 호스트 기준 절대 주소>/api/teams/{team}/apps/{app}/environments/{environment}/deliveries/{targetCommitSha}`(대상에 빌드 번호가 있으면 `?build=<번호>`). 배포 결과는 그 배포 기록(동기화)으로 본다. 동기화는 주기 조회가 기록에 반영한다.

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `targetCommitSha` | string | 아니오 | 되돌린 대상 소스 커밋 |
| `targetBuildNumber` | integer | 예 | 되돌린 대상 빌드 번호. 빌드를 모르는 기록이면 null |
| `mode` | string | 아니오 | `COMMIT`, `PULL_REQUEST` |
| `gitopsCommit` | string | 예 | `COMMIT` 일 때 GitOps 커밋 SHA |
| `pullRequestUrl` | string | 예 | `PULL_REQUEST` 일 때 PR 주소 |

```json
{
  "targetCommitSha": "0c9d8e7f6a5b4c3d2e1f0a9b8c7d6e5f4a3b2c1d",
  "targetBuildNumber": 16,
  "mode": "COMMIT",
  "gitopsCommit": "b7c6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0b9c8",
  "pullRequestUrl": null
}
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | 경로 변수나 `targetCommitSha` 형식 오류, `targetBuildNumber` 가 1 미만이거나 `targetCommitSha` 없이 옴(판정 전) |
| 404 | `ENVIRONMENT_NOT_FOUND` | 환경이 대응표에 없다 |
| 404 | `APP_NOT_FOUND` | Argo CD 에 그 앱·환경의 Application 이 없다 |
| 409 | `NO_ROLLBACK_TARGET` | 지금 배포된 기록이 없다, 지정한 커밋이 후보가 아니다, 이전 배포가 없다, 이전 배포의 이미지 값 파일이 없다 |
| 409 | `ROLLBACK_CONFLICT` | GitHub 가 409·422 로 답했다(값 파일이 그 사이 바뀜) |
| 502 | `TOOL_API_FAILED` | 도구 호출 실패. detail 의 역할 이름은 실패한 도구의 것이다: Argo CD 조회 `gitops-cd`, GitOps 저장소 `source-control` |
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다. 판정 뒤에 검사한다 |

```mermaid
sequenceDiagram
    participant B as "Browser(FE)"
    participant A as "portal-api RollbackController"
    participant G as "AccessGuard"
    participant U as "RollbackUseCase"
    participant AC as "Argo CD (gitops-cd)"
    participant DB as "PostgreSQL (delivery_record)"
    participant GH as "GitHub (source-control, 테넌트 GitOps 저장소)"

    B->>A: POST .../environments/{environment}/rollback
    A->>A: 식별자 검사, 환경 대응표 (400, 404)
    A->>G: require(deploy:Rollback, trn:telos:env:team:app/app)
    G-->>A: 허용
    A->>U: rollback(RollbackCommand)
    U->>AC: Application 조회 (라벨 tenant, app, cluster)
    AC-->>U: AppSyncState (없으면 404 APP_NOT_FOUND)
    U->>DB: 범위의 최근 기록 50개
    DB-->>U: 기록 목록
    U->>U: RollbackPlanner.target (없으면 409 NO_ROLLBACK_TARGET)
    U->>GH: 대상 gitops.revision 의 values-image.yaml
    GH-->>U: 파일 내용 (대상 SHA 포함 확인)
    alt "CI 배포 환경 (Alpha)"
        U->>GH: 기본 브랜치에 values-image.yaml 커밋
        GH-->>U: GitOps 커밋 SHA
    else "그 밖의 환경"
        U->>GH: 브랜치 telos/rollback/... 생성, 파일 커밋, PR 열기
        GH-->>U: PR 주소
    end
    U-->>A: RollbackResult
    A-->>B: 202 Location .../deliveries/{targetCommitSha}
    Note over AC,DB: "Argo CD 동기화 결과는 주기 조회가 배포 기록에 반영한다"
```

## 점진 배포 (블루그린·카나리)

설계는 `telos-platform/docs/design.md` §4.5 와 ADR 0035 다. 포털은 전략 값을 테넌트 GitOps 저장소에 쓰고(`apps/<app>/values-strategy.yaml`), Rollout 상태는 Argo CD 조회 계정으로 읽고, 진행·전환·중단만 Argo CD 액션 계정(`telos.portal.delivery.gitops-cd-action.*`, Keycloak 서비스 계정 `telos-portal-cd-action`)으로 resource action 을 부른다. 액션은 트래픽만 옮기고 원하는 상태(이미지)는 Git 이다. 배포 기록 상태 기계는 바꾸지 않는다(PD-D6): 카나리 정지(Argo CD health `Suspended`)는 `GITOPS_APPLIED`, 중단(`Degraded`)은 `DEGRADED` 로 떨어진다.

### Rollout 상태

`GET /api/teams/{team}/apps/{app}/environments/{environment}/rollout`

- 인가: `deploy:Read`, TRN `app(environment, team, app)` (롤백과 같다).
- 동작(`GetRolloutUseCase`): 범위의 Argo CD Application 의 `status.resources` 에서 `argoproj.io/Rollout`(이름 = 앱)을 찾아 리소스 API(`GET /api/v1/applications/{name}/resource`)로 live 객체를 읽는다. 없으면 `strategy: ROLLING`. 카나리는 Gateway API 플러그인 설정의 HTTPRoute 를, 블루그린은 `<app>-preview` HTTPRoute 를 더 읽는다. 진행 중이면 안정 ReplicaSet(`<rollout>-<status.stableRS>`)의 이미지를 포털 런타임 조회 SA(대상 클러스터 앱 네임스페이스 `replicasets` get)로 읽는다. Argo CD 리소스 API 는 테넌트 AppProject 허용 목록 밖의 자식 ReplicaSet 을 주지 않는다(2026-12-06 실측, 400 `not found as part of application`). 런타임 조회가 꺼졌거나 조회가 실패(403 등)하면 `stableImage` 만 null 이고 나머지는 그대로 답한다. 전략 전환 진행은 기본 브랜치의 `values-strategy.yaml` 에서 읽는다.

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `strategy` | string | 아니오 | `ROLLING`, `BLUE_GREEN`, `CANARY` |
| `detached` | boolean | 아니오 | 점진 → 롤링 1단계(Service·라우트를 놓은 Rollout) |
| `phase` | string | 예 | `HEALTHY`, `PROGRESSING`, `PAUSED`, `DEGRADED`, `UNKNOWN`. Rollout 이 없으면 null |
| `aborted` | boolean | 아니오 | Rollout `status.abort` |
| `currentStep`, `totalSteps` | number | 예 | 카나리 단계(0부터)와 전체 단계 수. 정지(pause)도 세는 Rollout 원값이다(표준 프리셋 4단계: 20% 정지 1, 50% 정지 3, 끝 4). 화면 표기는 아래 비율 단계를 쓴다 |
| `weightSteps` | number[] | 예 | 카나리 비율 단계(%). `setWeight` 만 차례로, 마지막이 100 이 아니면 100(암묵 완료)을 더한다. 표준 `[20, 50, 100]`, 빠르게 `[50, 100]`. 카나리가 아니거나 steps 가 없으면 null |
| `currentWeightStep` | number | 예 | 지난 비율 단계 수(0..`weightSteps` 개수). `currentStep` 앞의 `setWeight` 개수이고 steps 를 모두 지나면 전부다. 표준 20% 정지 1, 50% 정지 2, 끝 3 |
| `canaryWeight` | number | 예 | Rollout `status.canary.weights.canary.weight` |
| `routeCanaryWeight` | number | 예 | HTTPRoute 의 `<app>-canary` backendRef weight |
| `trafficMismatch` | boolean | 아니오 | 카나리이고 두 weight 가 다르며, `PAUSED` 면 정지(`pausedSince`)한 지, `PROGRESSING` 이면 Rollout `status.conditions[Progressing].lastUpdateTime` 이 바뀐 지 30초가 지났다(ADR 0035 실측 함정 1·2, 라우트를 못 바꾸고 진행 중에 멈춘 경우 포함). 그 30초 안이거나 다른 상태면 false 다. 기준 시각은 클러스터 시각이고 판정 시각은 포털 시계라 시계 차이만큼 어긋날 수 있다. 액션 직후에는 컨트롤러가 라우트와 status 를 차례로 바꾸고 Argo CD 캐시도 늦어 잠깐 다를 수 있다(2026-12-06 화면 검증 I3, FX-D2) |
| `routeNotReady` | boolean | 아니오 | 카나리(detach 아님)이고 트래픽 라우팅 HTTPRoute(live)를 읽었는데 `<app>-canary` backendRef 가 없다. 전략 커밋 뒤 Argo CD 가 오래된 diff 로 Rollout·canary Service 만 적용하고 HTTPRoute 를 건너뛰면 Rollout 이 `TrafficRoutingError` 로 Healthy 가 되지 못하고 동기화 작업이 끝나지 않는다(2026-11-30 nhncloud alpha 실측). 운영자가 동기화 작업을 끝내고 다시 동기화해야 풀린다. 라우트를 읽지 못했으면 false |
| `activeRevision`, `previewRevision` | string | 예 | 블루그린 active·preview Pod 템플릿 해시 |
| `previewUrl` | string | 예 | 블루그린 미리보기 주소 `https://<미리보기 HTTPRoute 첫 호스트>` |
| `stableImage`, `canaryImage` | string | 예 | 이미지 참조(digest 포함). 진행 중이 아니면 `canaryImage` 는 null |
| `pausedSince` | string(ISO-8601) | 예 | `status.pauseConditions[].startTime` 의 가장 이른 값 |
| `strategySwitch` | object | 예 | 점진 → 롤링 전환 중일 때만. `stage`(`SWITCHING_TO_ROLLING`, `STRATEGY_SWITCH_STALLED`), `requestedAt` |

```json
{
  "strategy": "CANARY", "detached": false, "phase": "PAUSED", "aborted": false,
  "currentStep": 1, "totalSteps": 4, "weightSteps": [20, 50, 100], "currentWeightStep": 1, "canaryWeight": 20, "routeCanaryWeight": 20, "trafficMismatch": false, "routeNotReady": false,
  "activeRevision": null, "previewRevision": null, "previewUrl": null,
  "stableImage": "harbor.example/team-sample/web@sha256:<...>", "canaryImage": "harbor.example/team-sample/web@sha256:<...>",
  "pausedSince": "2026-11-30T01:02:03Z", "strategySwitch": null
}
```

- 오류: 400 `INVALID_IDENTIFIER`, 404 `ENVIRONMENT_NOT_FOUND`·`APP_NOT_FOUND`, 502 `TOOL_API_FAILED`(`gitops-cd`, `source-control`), 503 `TOOLS_DISABLED`.
- 배포 기록 하나(`GET .../deliveries/{commitSha}`)의 `rollout` 필드는 같은 모양이다(`strategySwitch` 는 늘 null). 그 기록이 환경의 최신 기록이고 `GITOPS_APPLIED` 일 때만 채우고, 조회가 실패하면 null 이다(기록은 DB 만으로 답한다). 목록의 `rollout` 은 늘 null 이다.

### 진행·전환·중단

`POST /api/teams/{team}/apps/{app}/environments/{environment}/rollout/actions`

- 인가: `ADVANCE`·`PROMOTE_FULL` 은 `deploy:Advance`, `ABORT` 는 `deploy:Abort`. TRN 은 롤백과 같다. 시험 정책 기준 developer 는 진행 Alpha·Beta, 중단 모든 대상 환경, release-manager 는 모든 환경이다(정책 원본은 telos-gitops `iam/`).
- 요청: `{ "action": "ADVANCE" | "PROMOTE_FULL" | "ABORT" }`
- 동작(`RolloutActionUseCase`): 액션 계정이 없으면 503. 상태를 다시 읽어 허용 여부를 본다.

| action | Argo CD 액션 | 허용 상태 |
|---|---|---|
| `ADVANCE` | `resume` | 카나리 `PAUSED` |
| `PROMOTE_FULL` | `promote-full` | 카나리 `PAUSED`·`PROGRESSING`, 블루그린 `PAUSED` |
| `ABORT` | `abort` | 블루그린·카나리 `PAUSED`·`PROGRESSING` |

  Rollout 이름·네임스페이스·버전은 조회 결과에서만 얻어 `POST /api/v1/applications/{name}/resource/actions?namespace=&resourceName=&version=&kind=Rollout&group=argoproj.io`(본문 `"resume"` 같은 JSON 문자열)로 보낸다. 감사는 인가 판정 기록(`AccessGuard`)과 실행 로그(`Rollout 액션 실행 scope= action= before= after= requestedBy= requestId=`)다.
- 응답 200:

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `action` | string | 아니오 | 요청한 동작 |
| `phaseBefore`, `phaseAfter` | string | 예 | 실행 전·직후 상태. 직후 값은 아직 반영 전일 수 있다 |
| `rollbackSuggested` | boolean | 아니오 | `ABORT` 면 true. Git 은 그대로라 화면은 롤백 API 로 Git 을 맞추게 안내한다(자동 revert 하지 않는다, PD-D8) |
| `rollbackTargetCommitSha` | string | 예 | 롤백 대상(`RollbackPlanner`). 없으면 null |
| `rollbackTargetBuildNumber` | integer | 예 | 롤백 대상의 빌드 번호. 같은 커밋 재빌드를 중단했을 때 운영 중인 앞 빌드를 가른다. 화면은 롤백 요청의 `targetBuildNumber` 로 넘긴다. 빌드를 모르는 기록이거나 대상이 없으면 null |

- `RollbackPlanner` 규칙 추가: 지금 배포보다 나중에 관찰된 `GITOPS_APPLIED`·`DEGRADED`·재동기화 대기 `DEPLOYED` 기록이 있으면(Git 이 앞선 커밋을 가리킴, 정지·중단 직후) 지금 배포도 롤백 후보이고 지정이 없을 때의 대상이다. 그 앞섬 기록은 후보가 아니다. 그래서 이전 빌드로 되돌리는 롤백이 카나리로 나가다 중단돼도 제안 대상은 카나리 직전 운영 빌드다. 그 롤백이 다시 동기화되면 규칙이 끝난다.
- 오류: 400 `ROLLOUT_REQUEST_INVALID`(모르는 action), 403 `ACCESS_DENIED`, 404 `APP_NOT_FOUND`, 409 `ROLLOUT_STATE_CONFLICT`(지금 상태에서 할 수 없음, Rollout 없음, 액션이 403·404 로 거부됨), 502 `TOOL_API_FAILED`, 503 `TOOLS_DISABLED`(도구 연결이나 액션 계정이 없음).

### 배포 전략 변경

`PUT /api/teams/{team}/apps/{app}/strategy`

- 인가: `app:Configure`, TRN `app(<앱의 CI 자동 배포 환경>, team, app)`. 환경은 Application 라벨 `telos.io/deploy-env`(`DeployEnvPolicy`)이고, 앱이 없으면 설정 `ci-environment` 로 판정한 뒤 404 를 준다(다른 팀은 `NOT_FOUND`).
- 요청:

| 필드 | 타입 | 필수 | 규칙 |
|---|---|---|---|
| `strategy` | string | 예 | `ROLLING`, `BLUE_GREEN`, `CANARY` |
| `preset` | string | 아니오 | 카나리 단계 `STANDARD`(기본, 20% → 정지 → 50% → 정지 → 100%), `FAST`(50% → 정지 → 100%) |
| `manualGate` | boolean | 아니오 | 기본 true. 정지마다 포털 진행을 기다린다 |

- 동작(`ChangeDeliveryStrategyUseCase`): `apps/<app>/values-strategy.yaml` 을 통째로 쓴다(사람 파일 `values.yaml` 은 건드리지 않는다). 파일은 앱 공통이라 모든 환경에 걸린다.
  - 블루그린·카나리는 `values.yaml` 의 `workload.type` 이 `service`(없으면 차트 기본 service)일 때만.
  - 블루그린·카나리와 점진 → 롤링 1단계(detach)는 `app.yaml` 의 `chart.version` 이 0.5.0 이상(semver 숫자 비교, 0.10.0 > 0.5.0)일 때만. 버전이 없거나 semver 가 아니면 거부한다. `RollingUpdate` 를 바로 쓰는 요청은 검사하지 않는다.
  - 어느 환경이든 Rollout 이 `PAUSED`·`PROGRESSING` 이면 거부한다.
  - 점진 → 롤링 1단계(detach)는 환경마다 Rollout 이 소유한 ReplicaSet(ownerReferences kind `Rollout`) 중 안정 ReplicaSet(`<rollout>-<status.stableRS>`)이 아닌 것이 `spec.replicas > 0` 이면 409 `ROLLOUT_SCALE_DOWN_PENDING` 으로 거부한다(여러 환경 중 하나라도 남았으면 거부, detail 에 환경 이름과 남은 ReplicaSet 이름 최대 5개, 더 있으면 "외 N개". 예: `alpha-kr1: ReplicaSet a, b 외 3개`. "보통 30초 안에 정리된다" 안내는 FE 가 붙인다). detach 가 Service selector 에서 `rollouts-pod-template-hash` 를 빼서, 정리 지연(약 30초) 중인 중단된 카나리 RS·승격 직후 블루그린의 이전 active RS 의 Pod 가 운영 Service 에 잠깐 들어가기 때문이다(2026-12-06 nhncloud 실측). 이미 1단계가 쓰여 `UNCHANGED` 인 요청과 이미 detach 된 Rollout(2단계 직행)은 검사하지 않는다. 조회는 런타임 조회 SA(조립 모듈 `bridge/RuntimeRolloutReplicaSetsAdapter`, 앱 네임스페이스 `replicasets` list)로 한다. 런타임 조회가 꺼졌거나 그 환경에 조회 클러스터가 없거나 안정 해시를 모르면 거부하지 않고 `warnings[]` 에 `SCALE_DOWN_UNVERIFIED` 를 담는다. 조회가 실패하면(403 포함) 경고로 넘기지 않고 502 `TOOL_API_FAILED`(역할 `runtime`) 로 막는다. 조회 실패를 조용히 통과시키면 이 사전조건이 있으나 마나 하기 때문이다.
  - 한계: (a) 이 검사는 요청 시점 최선 노력 사전검사다. PR 모드(사람이 병합)에서는 병합 시점 상태를 보장하지 않는다. (b) 검사와 동기화 사이 경합(새 배포가 시작된 뒤 중단되는 경우)은 막지 못한다.
  - 점진 → 롤링은 1단계만 쓴다: `workload.strategy: <지금 점진 전략>`, `workload.progressive.detach: true`, 주석 `# telos-portal detach-requested-at: <시각>`. 2단계(`RollingUpdate`)는 배포 주기 조회 스케줄러(`ContinueStrategySwitchUseCase`)가 모든 환경이 1단계 리비전으로 Synced·Healthy 이고 앱 Service selector 에 `rollouts-pod-template-hash` 가 없을 때 쓴다. 10분 넘게 못 가면 로그 `code=STRATEGY_SWITCH_STALLED` 와 Rollout 상태의 `strategySwitch.stage` 로 남긴다.
  - 모든 환경이 CI 자동 배포 환경이면 기본 브랜치에 커밋, 아니면 브랜치 `telos/strategy/<app>-<strategy>-<requestId 7자>` 로 PR(2단계는 `telos/strategy/<app>-rolling`). 같은 값이면 쓰지 않는다(`UNCHANGED`).
  - 커밋했으면(전략 변경과 2단계 모두) 환경마다 Argo CD Application 을 hard refresh 한다: 라벨 선택자로 이름을 찾아 조회 계정으로 `GET /api/v1/applications/{name}?refresh=hard`(applications get 권한으로 충분하다, `AppRefreshOutPort`). 오래된 매니페스트·diff 캐시로 동기화가 HTTPRoute 를 건너뛰는 일을 막는다(2026-11-30 실측, `routeNotReady`). 최선 노력이라 실패는 경고 로그(`hard refresh 실패 scope=... summary=...`)만 남기고 응답은 그대로다. PR 은 병합 전이라 부르지 않는다.
  - 블루그린이면 환경마다 앱 네임스페이스 `app-<tenant>-<app>` 의 ResourceQuota 여유(hard - used)를 본다. 필요량은 지금 레플리카 × Pod 당 requests·limits(cpu·memory, 컨테이너 합), pods 는 레플리카 수다. 쿼터 hard 에 있는 키(`pods`, `requests.cpu`, `requests.memory`, `limits.cpu`, `limits.memory`, `cpu`, `memory`)만 계산한다. 부족하거나 확인하지 못하면 경고만 주고 진행한다(PD-D7). 조회는 런타임 조회 SA(조립 모듈 `bridge/RuntimeQuotaAdapter`)로 하고, 런타임 조회가 꺼졌거나 권한이 없으면(403) `UNVERIFIED` 다.
- 응답: 202, `Location: .../environments/{자동 배포 환경}/rollout`

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `strategy` | string | 아니오 | 요청한 전략 |
| `twoStep` | boolean | 아니오 | 점진 → 롤링 1단계를 썼다 |
| `mode` | string | 아니오 | `COMMIT`, `PULL_REQUEST`, `UNCHANGED` |
| `gitopsCommit`, `pullRequestUrl` | string | 예 | 커밋 SHA 또는 PR 주소 |
| `warnings[]` | array | 아니오 | 블루그린 쿼터 경고와 롤링 전환 전 정리 확인 못함 경고. `environment`, `kind`(`INSUFFICIENT`, `UNVERIFIED`, `SCALE_DOWN_UNVERIFIED`), `resource`, `required`, `available`, `reason` |

```json
{
  "strategy": "BLUE_GREEN", "twoStep": false, "mode": "COMMIT",
  "gitopsCommit": "b7c6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0b9c8", "pullRequestUrl": null,
  "warnings": [{ "environment": "alpha-kr1", "kind": "INSUFFICIENT", "resource": "pods", "required": "2", "available": "1", "reason": null }]
}
```

- 오류: 400 `ROLLOUT_REQUEST_INVALID`·`INVALID_IDENTIFIER`, 403 `ACCESS_DENIED`, 404 `APP_NOT_FOUND`·`ENVIRONMENT_NOT_FOUND`, 409 `ROLLOUT_IN_PROGRESS`·`ROLLOUT_SCALE_DOWN_PENDING`, 422 `STRATEGY_NOT_SUPPORTED`·`CHART_VERSION_UNSUPPORTED`(detail 에 현재 버전과 필요 버전), 502 `TOOL_API_FAILED`(`app.yaml` 읽기 실패 포함. 역할 `source-control`, `gitops-cd`, `runtime`), 503 `TOOLS_DISABLED`.

```mermaid
sequenceDiagram
    participant B as "Browser(FE)"
    participant A as "portal-api"
    participant AC as "Argo CD (조회 계정)"
    participant AX as "Argo CD (액션 계정)"
    participant GH as "GitHub (테넌트 GitOps 저장소)"
    participant K as "대상 클러스터 (런타임 조회 SA)"
    participant S as "DeliveryPollScheduler"

    B->>A: PUT .../strategy (CANARY)
    A->>AC: Application·Rollout 조회 (진행 중이면 409)
    A->>GH: values-strategy.yaml 커밋 또는 PR
    A->>AC: 커밋이면 GET Application ?refresh=hard (최선 노력)
    A-->>B: 202
    B->>A: GET .../rollout
    A->>AC: Rollout, HTTPRoute, ReplicaSet live
    A-->>B: phase PAUSED, canaryWeight 20
    B->>A: POST .../rollout/actions (ADVANCE)
    A->>AC: 상태 다시 읽기
    A->>AX: resource action resume
    A-->>B: 200
    B->>A: PUT .../strategy (ROLLING)
    A->>K: 점진 → 롤링이면 Rollout 소유 ReplicaSet 조회 (남았으면 409, 조회 실패는 502)
    A->>GH: 1단계 detach: true
    S->>AC: 1단계 리비전 Synced·Healthy, Service 해시 없음
    S->>GH: 2단계 RollingUpdate
    S->>AC: 커밋이면 GET Application ?refresh=hard (최선 노력)
```

## 저장소 연결

팀 GitOps 저장소에 `apps/<app>/` 를 만드는 PR 을 연다(`ConnectAppUseCase`). 팀 GitOps 저장소와 배포할 수 있는 환경은 Argo CD 의 테넌트 AppProject 에서 읽는다(포털은 플랫폼 카탈로그를 읽지 않는다). 상태는 저장하지 않고 PR, 앱 정의, Argo CD Application, Jenkins Job 을 그때 읽는다. 병합 뒤 CI Job, 소스 저장소 키, 앱 네임스페이스는 프로비저너 앱 대조가 만든다. 연결 요청과 상태 조회는 프로비저너 대조 드라이런(`TenantReconcilePreviewOutPort` bridge)을 부르지 않는다. 그 bridge 는 팀 등록 상태의 `RECONCILE` 단계만 쓴다.

### 저장소 연결 요청

`POST /api/teams/{team}/apps`

- 인가: 액션 `repo:Connect`(team-admin), TRN `trn:telos:mgmt:<team>:app/<app>` (`managementApp`, `app` 은 본문 값)
- 요청 본문:

| 필드 | 타입 | 필수 | 규칙 | 기본값 |
|---|---|---|---|---|
| `app` | string | 예 | RFC 1123 라벨(판정 전 검사), 40자 이하, `app-<team>-<app>` 가 63자 이하 | |
| `sourceRepository` | string | 예 | GitHub SSH(`git@github.com:o/n.git`), HTTPS(`https://github.com/o/n`), `owner/name`. 세그먼트 `^[A-Za-z0-9._-]{1,100}$` | |
| `environments` | array<string> | 아니오 | RFC 1123 라벨, 겹치지 않음, 팀 AppProject 의 환경 안. 첫 항목이 CI 자동 배포 대상 | 팀의 첫 환경 하나 |
| `workloadType` | string | 아니오 | `SERVICE`, `WORKER` | `SERVICE` |
| `containerPort` | integer | 아니오 | 1024~65535 | 8080 |
| `autoDeploy` | boolean | 아니오 | | true |

```json
{
  "app": "hello",
  "sourceRepository": "git@github.com:example-org/hello.git",
  "environments": ["alpha-kr1"],
  "workloadType": "SERVICE",
  "containerPort": 8080,
  "autoDeploy": true
}
```

- 동작: 연결 브랜치는 앱마다 하나 `telos/connect/<app>` 다. 닫힌 PR 의 브랜치가 남아 있으면 지우고 다시 만든다. PR 파일은 `apps/<app>/app.yaml`, `apps/<app>/values.yaml`, `apps/<app>/envs/<env>/values.yaml` 이다(`values-image.yaml` 은 CI 가 쓰므로 만들지 않는다).
- 응답: 202, 헤더 `Location: <요청 호스트 기준 절대 주소>/api/teams/{team}/apps/{app}/connection`

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `app` | string | 아니오 | |
| `branch` | string | 아니오 | `telos/connect/<app>` |
| `pullRequestUrl` | string | 아니오 | 연결 PR 주소 |

```json
{
  "app": "hello",
  "branch": "telos/connect/hello",
  "pullRequestUrl": "https://github.com/example-org/telos-gitops-team-sample/pull/7"
}
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | `app`(판정 전), `sourceRepository`, `environments` 형식 오류(판정 뒤) |
| 400 | `CONNECT_REQUEST_INVALID` | `workloadType` 값, 앱 이름 길이, 네임스페이스 길이, 환경 비었음·겹침, 팀에 없는 환경, 포트 범위 |
| 400 | `BAD_REQUEST` | 본문이 없거나 `app`·`sourceRepository` 가 빠졌다(MVC 본문 역직렬화 실패) |
| 409 | `GITOPS_REPOSITORY_MISSING` | Argo CD 에 팀 AppProject(GitOps 저장소)가 없다 |
| 409 | `APP_ALREADY_CONNECTED` | 팀 저장소에 그 앱이 이미 있다 |
| 409 | `CONNECT_IN_PROGRESS` | 같은 앱의 연결 PR 이 열려 있다. GitHub 가 422(연결 브랜치가 이미 있음)로 답해도 이 코드다. 다른 도구의 422 는 502 다 |
| 502 | `TOOL_API_FAILED` | 도구 호출 실패. detail 의 역할 이름은 실패한 도구의 것이다: 팀 프로젝트·앱 조회 `gitops-cd`, 앱 정의·PR `source-control` |
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다. 판정 뒤에 검사한다 |

```mermaid
sequenceDiagram
    participant B as "Browser(FE)"
    participant A as "portal-api ConnectController"
    participant G as "AccessGuard"
    participant U as "ConnectAppUseCase"
    participant AC as "Argo CD (gitops-cd)"
    participant GH as "GitHub (source-control, 테넌트 GitOps 저장소)"

    B->>A: POST /api/teams/{team}/apps
    A->>A: TenantId, AppName(body.app) 검사
    A->>G: require(repo:Connect, trn:telos:mgmt:team:app/app)
    G-->>A: 허용
    A->>A: GitRepository.parse, EnvironmentId, WorkloadType.parse
    A->>U: connect(ConnectCommand)
    U->>AC: 테넌트 AppProject (저장소, 환경)
    AC-->>U: project (없으면 409 GITOPS_REPOSITORY_MISSING)
    U->>U: 환경 확인, AppConnectionSpec 검증 (400 CONNECT_REQUEST_INVALID)
    U->>GH: apps/app 정의 있음? (409 APP_ALREADY_CONNECTED)
    U->>GH: telos/connect/app PR 목록 (열림이면 409 CONNECT_IN_PROGRESS)
    U->>GH: 남은 브랜치 삭제
    U->>GH: 브랜치 생성, 파일 커밋, PR 열기
    GH-->>U: PR 주소
    U-->>A: ConnectResult
    A-->>B: 202 Location .../apps/{app}/connection
    Note over GH,AC: "병합 뒤 ApplicationSet 이 환경별 Application 을 만들고, 프로비저너 앱 대조가 CI Job 을 만든다"
```

### 저장소 연결 상태

`GET /api/teams/{team}/apps/{app}/connection`

- 인가: 액션 `repo:Read`, TRN `managementApp`
- 요청 본문: 없음
- 응답: 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `app` | string | 아니오 | |
| `state` | string | 아니오 | 아래 상태 표 |
| `pullRequestUrl` | string | 예 | 가장 최근 연결 PR. 사람이 직접 만든 앱이면 null |
| `environments` | array<string> | 아니오 | 앱 정의가 있을 때 Argo CD 에 생긴 환경. 그 전에는 빈 배열 |
| `ciJob` | boolean | 아니오 | Jenkins Job 이 있다 |

```json
{
  "app": "hello",
  "state": "WAITING_RECONCILE",
  "pullRequestUrl": "https://github.com/example-org/telos-gitops-team-sample/pull/7",
  "environments": ["alpha-kr1"],
  "ciJob": false
}
```

| state | 판정 |
|---|---|
| `PULL_REQUEST_OPEN` | 앱 정의가 없고 최근 연결 PR 이 열려 있다 |
| `PULL_REQUEST_CLOSED` | 앱 정의가 없고 최근 연결 PR 이 병합되지 않고 닫혔다(다시 요청할 수 있다) |
| `WAITING_RECONCILE` | 앱 정의가 있고 Jenkins Job 이 아직 없다 |
| `READY` | 앱 정의와 Jenkins Job 이 있다 |

```mermaid
flowchart LR
    OPEN["PULL_REQUEST_OPEN"] -->|"병합"| WAIT["WAITING_RECONCILE"]
    OPEN -->|"닫힘"| CLOSED["PULL_REQUEST_CLOSED"]
    CLOSED -->|"다시 연결 요청"| OPEN
    WAIT -->|"프로비저너 앱 대조가 CI Job 생성"| READY["READY"]
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 404 | `CONNECTION_NOT_FOUND` | 팀 AppProject 가 없다, 또는 앱 정의가 없고 연결 PR 도 없다, 또는 앱 정의가 없는데 최근 PR 이 병합됐다 |
| 502 | `TOOL_API_FAILED` | 도구 호출 실패. 역할 이름은 실패한 도구의 것이다(`gitops-cd`, `source-control`, `ci-engine`) |
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다 |

## 운영 > 테넌트

리소스는 모두 `trn:telos:mgmt:*:platform/tenants` 다. 운영자 전용이고 팀 바인딩으로는 열리지 않는다(평가기가 platform 제품을 플랫폼 바인딩에서만 켠다).

### 테넌트 목록

`GET /api/platform/tenants`

- 인가: 액션 `platform:Read`, TRN `platform("tenants")`
- 동작: Argo CD 테넌트 AppProject 와 테넌트 Application 을 한 번씩 읽고, 플랫폼 카탈로그(GitHub) main 의 테넌트 파일과 열린 등록 PR(브랜치 `portal/register-tenant-<id>`)을 합친다. 팀마다 빌드 영역 Application `build-<id>` 를 한 번 조회한다. 카탈로그를 못 읽으면(포털 App 미설치, GitHub 실패) 목록을 실패시키지 않고 AppProject 행만 준다.
- 쪽 나누기: 테넌트 수가 적어 한 쪽으로 준다. `nextCursor` 는 늘 null 이고 `limit`·`cursor` 를 받지 않는다. 정렬은 팀 ID 오름차순.
- 요청 본문: 없음
- 응답: 200. 카탈로그를 읽지 못하면 헤더 `X-Telos-Catalog: UNAVAILABLE` 를 붙인다.

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `items[].tenant` | string | 아니오 | 팀 ID |
| `items[].gitopsRepository` | string | 예 | `owner/name`. 저장소를 쓰지 않거나 등록 중이면 null |
| `items[].environments` | array<string> | 아니오 | AppProject 기준 배포할 수 있는 환경 |
| `items[].apps` | integer | 아니오 | Argo CD 에 있는 앱 수 |
| `items[].state` | string | 아니오 | `REGISTERING`(등록 PR 열림, 카탈로그에 아직 없음), `PREPARING`, `READY`(`build-<id>` Healthy 이고 저장소를 쓰면 AppProject 있음) |
| `items[].pullRequestUrl` | string | 예 | `REGISTERING` 일 때만 값이 있다 |
| `nextCursor` | string | 예 | 늘 null |

```json
{
  "items": [
    {
      "tenant": "team-sample",
      "gitopsRepository": "example-org/telos-gitops-team-sample",
      "environments": ["alpha-kr1"],
      "apps": 2,
      "state": "READY",
      "pullRequestUrl": null
    },
    {
      "tenant": "team-new",
      "gitopsRepository": null,
      "environments": [],
      "apps": 0,
      "state": "REGISTERING",
      "pullRequestUrl": "https://github.com/example-org/telos-gitops/pull/31"
    }
  ],
  "nextCursor": null
}
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 502 | `TOOL_API_FAILED` | Argo CD 호출 실패(`gitops-cd`) |
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다 |

### 팀 등록 폼 선택지

`GET /api/platform/tenant-registration/options`

- 인가: 액션 `platform:Read`, TRN `platform("tenants")`
- 요청 본문: 없음
- 응답: 200. 도구를 부르지 않고 설정만 읽는다.

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `idMaxLength` | integer | 아니오 | 팀 ID 최대 길이(42) |
| `quotaPresets[].name` | string | 아니오 | 빌드 쿼터 프리셋 이름(`telos.portal.tenant-registration.quota-presets`) |
| `quotaPresets[].pods` | string | 아니오 | |
| `quotaPresets[].requestsCpu` | string | 아니오 | |
| `quotaPresets[].requestsMemory` | string | 아니오 | |
| `quotaPresets[].limitsMemory` | string | 아니오 | |
| `targetClusters` | array<string> | 아니오 | 대응표 `telos.portal.environments` 에서 논리 환경이 mgmt 가 아닌 CLUSTER_ID, 이름 오름차순 |

```json
{
  "idMaxLength": 42,
  "quotaPresets": [
    { "name": "small", "pods": "4", "requestsCpu": "2", "requestsMemory": "4Gi", "limitsMemory": "6Gi" }
  ],
  "targetClusters": ["alpha-kr1"]
}
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다(유스케이스 빈이 없다) |

### 팀 등록

`POST /api/platform/tenants`

- 인가: 액션 `platform:RegisterTenant`, TRN `platform("tenants")` (ADR 0032)
- 요청 본문: 빠진 값도 받아 유스케이스가 필드별로 검사한다.

| 필드 | 타입 | 필수 | 규칙 |
|---|---|---|---|
| `id` | string | 예 | `^[a-z]([-a-z0-9]{0,40}[a-z0-9])?$`, 42자 이하. `platform`, `telos-` 접두사는 예약(409) |
| `displayName` | string | 예 | 공백만은 안 된다, 64자(코드포인트) 이하, 줄바꿈·제어 문자 없음 |
| `quotaPreset` | string | 예 | 선택지의 프리셋 이름 |
| `targetClusters` | array<string> | 아니오 | 선택지의 `targetClusters` 안, 겹치지 않음. 비우면 테넌트 파일에 `deploy` 를 쓰지 않는다(프로필의 대상 클러스터 전부) |
| `gitopsRepository` | boolean | 예 | true 면 저장소는 `<카탈로그 저장소 소유자>/telos-gitops-<id>` 로 고정 |
| `teamAdmins` | array<string> | 예 | 1~5명, `^[a-z0-9][a-z0-9_.@-]{0,63}$`(Keycloak 사용자 이름), 겹치지 않음 |
| `reason` | string | 예 | 앞뒤 공백을 뺀 1~500자, 줄바꿈 밖 제어 문자 없음. PR 본문과 감사 기록에 들어간다 |

```json
{
  "id": "team-new",
  "displayName": "신규 팀",
  "quotaPreset": "small",
  "targetClusters": ["alpha-kr1"],
  "gitopsRepository": true,
  "teamAdmins": ["alice"],
  "reason": "신규 서비스 개발 팀 온보딩"
}
```

- 동작: 검사 순서는 입력 검사 → 예약 ID → 카탈로그 쓰기 가능(포털 App 설치) → 카탈로그 main 에 이미 있음 → 같은 팀 ID 등록 PR 열림 → 접두 충돌(카탈로그 main 과 열린 등록 PR 의 ID 둘 다) → PR 이다. 브랜치는 `portal/register-tenant-<id>`, 파일은 `tenants/<id>.yaml` 과 `iam/bindings/<id>.yaml` 이다. 닫힌 등록 PR 의 브랜치가 남아 있으면 지우고 다시 만든다. Keycloak 그룹, Harbor 프로젝트는 보지 않는다(병합 뒤 프로비저너가 멱등으로 맞춘다).
- 응답: 201, 헤더 `Location: <요청 호스트 기준 절대 주소>/api/platform/tenants/{tenant}/registration`

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `tenant` | string | 아니오 | 팀 ID |
| `pullRequest.number` | integer | 아니오 | 카탈로그 PR 번호 |
| `pullRequest.url` | string | 아니오 | |
| `pullRequest.state` | string | 아니오 | 등록 직후는 늘 `OPEN` |

```json
{
  "tenant": "team-new",
  "pullRequest": { "number": 31, "url": "https://github.com/example-org/telos-gitops/pull/31", "state": "OPEN" }
}
```

- 오류:

| 상태 | code | 언제 | 확장 필드 |
|---|---|---|---|
| 400 | `VALIDATION_FAILED` | 입력이 규칙에 맞지 않는다. 위반을 모두 모아 준다 | `errors: [{field, message}]`. `field` 예: `id`, `targetClusters[0]`, `teamAdmins[1]` |
| 409 | `TENANT_ID_RESERVED` | `platform` 이거나 `telos-` 로 시작한다 | |
| 409 | `TENANT_EXISTS` | 카탈로그 main 에 그 팀의 테넌트 파일(또는 바인딩 파일)이 있다 | |
| 409 | `REGISTRATION_IN_PROGRESS` | 같은 팀 ID 의 등록 PR 이 열려 있다 | `pullRequestUrl` |
| 409 | `TENANT_ID_CONFLICT` | 다른 팀 ID 와 접두가 겹친다(한쪽이 다른 쪽 + `-` 로 시작, ADR 0008) | `conflictingTenant` |
| 502 | `SCM_API_FAILED` | GitHub 호출 실패. 부분 생성된 브랜치는 지운다 | |
| 503 | `CATALOG_WRITE_UNAVAILABLE` | 포털 GitHub App 이 플랫폼 카탈로그 저장소에 없다 | |
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다 | |

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "입력 값이 규칙에 맞지 않습니다",
  "instance": "/api/platform/tenants",
  "code": "VALIDATION_FAILED",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "errors": [
    { "field": "id", "message": "팀 ID 는 소문자로 시작하고 소문자·숫자·하이픈만 쓰며 영숫자로 끝나야 합니다" },
    { "field": "teamAdmins", "message": "첫 team-admin 은 1명 이상이어야 합니다" }
  ]
}
```

```mermaid
sequenceDiagram
    participant B as "Browser(FE)"
    participant A as "portal-api PlatformTenantController"
    participant G as "AccessGuard"
    participant U as "RegisterTenantUseCase"
    participant GH as "GitHub (source-control, 플랫폼 카탈로그 저장소)"

    B->>A: POST /api/platform/tenants
    A->>G: require(platform:RegisterTenant, trn:telos:mgmt:*:platform/tenants)
    G-->>A: 허용
    A->>U: register(RegisterTenantCommand)
    U->>U: TenantRegistration.of (400 VALIDATION_FAILED)
    U->>U: 예약 ID (409 TENANT_ID_RESERVED)
    U->>GH: 포털 App 설치 확인 (503 CATALOG_WRITE_UNAVAILABLE)
    U->>GH: tenants/id.yaml 있음? (409 TENANT_EXISTS)
    U->>GH: 열린 portal/register-tenant-* PR (409 REGISTRATION_IN_PROGRESS)
    U->>GH: 카탈로그 테넌트 ID 목록
    U->>U: 접두 충돌 (409 TENANT_ID_CONFLICT)
    U->>GH: 남은 브랜치 삭제
    U->>GH: 브랜치 생성, tenants/id.yaml, iam/bindings/id.yaml 커밋, PR 열기
    GH-->>U: PR 번호, 주소
    U-->>A: RegistrationReceipt
    A-->>B: 201 Location /api/platform/tenants/{tenant}/registration
```

### 팀 등록 상태

`GET /api/platform/tenants/{tenant}/registration`

- 인가: 액션 `platform:Read`, TRN `platform("tenants")`
- 경로 변수: `tenant` RFC 1123 라벨(판정 전 검사)
- 동작(`TenantRegistrationStatusUseCase`): 상태를 저장하지 않고 원본을 그때 읽는다. 단계는 순서대로 판정하고, 앞 단계가 모두 `DONE`·`NOT_APPLICABLE` 일 때만 뒤 단계 원본을 읽는다(아니면 `PENDING`). 결과는 테넌트별로 30초 캐시한다(최대 200개).
- 요청 본문: 없음
- 응답: 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `tenant` | string | 아니오 | |
| `state` | string | 아니오 | `REGISTERING`(PR 열림), `PREPARING`, `READY`(`TEAM_ADMINS` 밖 모든 단계가 `DONE`·`NOT_APPLICABLE`), `FAILED`(PR 이 병합되지 않고 닫힘) |
| `pullRequest` | object | 예 | 등록 PR. 사람이 직접 등록한 팀이면 null |
| `pullRequest.number` | integer | 아니오 | |
| `pullRequest.url` | string | 아니오 | |
| `pullRequest.state` | string | 아니오 | `OPEN`, `MERGED`, `CLOSED` |
| `steps[].key` | string | 아니오 | 아래 단계 표 |
| `steps[].status` | string | 아니오 | `DONE`, `WAITING`, `ACTION_REQUIRED`, `FAILED`, `PENDING`, `NOT_APPLICABLE`, `UNKNOWN`, `MANUAL` |
| `steps[].detail` | string | 예 | 화면 문구. `PENDING` 이면 null |
| `steps[].actions[].kind` | string | 아니오 | `MANUAL`, `LINK`, `COMMAND`, `RECONCILE` |
| `steps[].actions[].label` | string | 아니오 | |
| `steps[].actions[].href` | string | 예 | `LINK` 일 때만 |
| `steps[].actions[].command` | string | 예 | `COMMAND` 일 때만 |

`RECONCILE` 액션은 화면이 `POST /api/platform/tenants/{tenant}/reconcile?dryRun=false` 를 부르는 버튼이다(provisioner 모듈 API).

| 단계(`key`) | 원본 | 판정 |
|---|---|---|
| `CATALOG_PR` | GitHub 카탈로그 PR, main 파일 | main 에 있거나 PR 병합 → `DONE`, PR 열림 → `ACTION_REQUIRED`(PR 링크), PR 닫힘 → `FAILED` |
| `BUILD_AREA` | Argo CD Application `build-<id>` | READY → `DONE`, 진행 중·없음 → `WAITING` |
| `DEPLOY_PROJECT` | Argo CD AppProject `tenant-<id>` | 저장소를 쓰지 않음 → `NOT_APPLICABLE`, 있음 → `DONE`, 없음 → `WAITING` |
| `GITOPS_REPOSITORY` | GitHub 포털 App 의 저장소 설치 | 저장소를 쓰지 않음 → `NOT_APPLICABLE`, 설치됨 → `DONE`, 아니면 `ACTION_REQUIRED`(저장소 생성, 프로비저너 App 설치, 포털 App 설치 안내. `PENDING` 에도 안내가 보인다) |
| `RECONCILE` | 프로비저너 테넌트 대조 드라이런(`ProvisionerReconcilePreviewAdapter` bridge) | 프로비저너가 없음 → `UNKNOWN`, 변경 없음 → `DONE`, 변경 있음 → `ACTION_REQUIRED`(`RECONCILE` 버튼, 로컬 명령), 단계 실패 → `FAILED`(`<step> <code>: <message>`), 드라이런 예외(원격 프로비저너에 닿지 않음 포함) → `FAILED`(로컬 명령) |
| `TEAM_ADMINS` | 없음 | 늘 `MANUAL`. 포털은 Keycloak 그룹 소속을 읽지 않는다 |

```json
{
  "tenant": "team-new",
  "state": "PREPARING",
  "pullRequest": { "number": 31, "url": "https://github.com/example-org/telos-gitops/pull/31", "state": "MERGED" },
  "steps": [
    { "key": "CATALOG_PR", "status": "DONE", "detail": "카탈로그 main 에 병합되었습니다", "actions": [] },
    { "key": "BUILD_AREA", "status": "WAITING", "detail": "Argo CD 동기화 대기 (병합 뒤 최대 3분)", "actions": [] },
    { "key": "DEPLOY_PROJECT", "status": "PENDING", "detail": null, "actions": [] },
    {
      "key": "GITOPS_REPOSITORY",
      "status": "PENDING",
      "detail": null,
      "actions": [
        { "kind": "MANUAL", "label": "저장소 telos-gitops-team-new 생성 (private, README 로 main 생성)", "href": null, "command": null },
        { "kind": "LINK", "label": "포털 App 설치", "href": "https://github.com/apps/<slug>/installations/new", "command": null }
      ]
    },
    { "key": "RECONCILE", "status": "PENDING", "detail": null, "actions": [] },
    {
      "key": "TEAM_ADMINS",
      "status": "MANUAL",
      "detail": "포털은 Keycloak 그룹 소속을 확인하지 못합니다. 운영자가 추가한 뒤 확인합니다",
      "actions": [{ "kind": "MANUAL", "label": "Keycloak 그룹 tenant-team-new 에 alice 추가", "href": null, "command": null }]
    }
  ]
}
```

`href` 의 설치 링크는 `TenantRegistrationSettings.installLink` 가 만든다: `https://github.com/apps/<App slug>/installations/new`.

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 404 | `TENANT_NOT_FOUND` | 카탈로그 main 에도 없고 등록 PR 도 없다 |
| 502 | `SCM_API_FAILED` | GitHub 호출 실패 |
| 502 | `TOOL_API_FAILED` | Argo CD 호출 실패(`gitops-cd`) |
| 503 | `CATALOG_WRITE_UNAVAILABLE` | 포털 GitHub App 이 카탈로그 저장소에 없다 |
| 503 | `TOOLS_DISABLED` | 도구 연결이 꺼져 있다 |

```mermaid
sequenceDiagram
    participant B as "Browser(FE)"
    participant A as "portal-api PlatformTenantController"
    participant U as "TenantRegistrationStatusUseCase"
    participant J as "RegistrationJudge"
    participant GH as "GitHub (source-control)"
    participant AC as "Argo CD (gitops-cd)"
    participant PV as "ProvisionerReconcilePreviewAdapter (portal-app bridge)"

    B->>A: GET /api/platform/tenants/{tenant}/registration
    A->>U: status(tenant)
    alt "30초 캐시 있음"
        U-->>A: 캐시된 RegistrationStatus
    else "캐시 없음"
        U->>GH: 포털 App 설치 확인 (503 CATALOG_WRITE_UNAVAILABLE)
        U->>GH: 최근 등록 PR, main 의 tenants/id.yaml
        GH-->>U: PR, 테넌트 파일 (둘 다 없으면 404 TENANT_NOT_FOUND)
        U->>GH: 병합 전이면 PR 브랜치의 파일, team-admin
        U->>J: catalogPr
        U->>AC: build-id Application (앞 단계 끝났을 때만)
        U->>AC: AppProject tenant-id (앞 단계 끝났을 때만)
        U->>GH: 테넌트 저장소에 포털 App 설치 (앞 단계 끝났을 때만)
        U->>PV: available, preview(tenant) 드라이런 (앞 단계 끝났을 때만)
        PV-->>U: changed, failure
        U->>J: teamAdmins, result(proposal)
        J-->>U: RegistrationStatus
    end
    U-->>A: RegistrationStatus
    A-->>B: 200
```

```mermaid
flowchart LR
    REG["REGISTERING"] -->|"PR 병합"| PREP["PREPARING"]
    REG -->|"PR 닫힘"| FAIL["FAILED"]
    PREP -->|"TEAM_ADMINS 밖 모든 단계 DONE 또는 NOT_APPLICABLE"| READY["READY"]
    FAIL -->|"같은 팀 ID 로 다시 등록"| REG
```

## 소스

- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/app/restIn/AppListController.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/app/restIn/AppResponses.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/build/restIn/BuildController.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/build/restIn/BuildLogStreamer.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/build/restIn/BuildResponses.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/image/restIn/ImageController.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/image/restIn/ImageResponses.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/history/restIn/DeliveryHistoryController.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/history/restIn/DeliveryResponses.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/history/restIn/DeliveryCursorCodec.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/rollback/restIn/RollbackController.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/rollback/restIn/RollbackRequest.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/rollback/restIn/RollbackResponse.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/rollout/restIn/RolloutController.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/rollout/restIn/RolloutActionRequest.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/rollout/restIn/RolloutResponses.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/strategy/restIn/StrategyController.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/strategy/restIn/StrategyRequest.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/strategy/restIn/StrategyResponses.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/domain/model/Rollout.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/domain/model/BlueGreenQuota.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/application/port/outbound/workload/RolloutReplicaSetsOutPort.kt`
- `portal-app/src/main/kotlin/io/telos/portal/bridge/RuntimeRolloutReplicaSetsAdapter.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/domain/model/ChartVersion.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/application/service/support/RollbackPlanner.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/connect/restIn/ConnectController.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/connect/restIn/ConnectRequest.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/connect/restIn/ConnectResponses.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/platform/restIn/PlatformTenantController.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/platform/restIn/RegistrationRequest.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/platform/restIn/RegistrationResponses.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/platform/restIn/TenantResponse.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/adapter/common/web/DeliveryExceptionHandler.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/domain/exception/DeliveryErrorCode.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/domain/model/DeliveryRecord.kt`
- `delivery/src/main/kotlin/io/telos/portal/delivery/application/service/support/DeliveryReconciler.kt`
- `portal-app/src/main/kotlin/io/telos/portal/bridge/ProvisionerReconcilePreviewAdapter.kt`
- `portal-app/src/main/kotlin/io/telos/portal/bridge/RuntimeQuotaAdapter.kt`
