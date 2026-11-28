# runtime API

앱 상세 > 런타임 화면의 API 다. 대상 클러스터의 앱 네임스페이스(`app-<tenant>-<app>`, ADR 0008) 하나에서 Deployment·ReplicaSet·Pod·이벤트를 읽고, Pod 로그를 SSE 로 흘려 준다. 쓰기(재시작, exec)는 없다(design.md §3.11.1). 컨트롤러와 로그 스트리머는 인가 평가기가 있을 때(`@AuthzPolicyEnabled`) 뜨고, 조회 유스케이스·클러스터 어댑터는 `telos.portal.runtime.kubeconfig` 가 비어 있지 않을 때(`@RuntimeEnabled`)만 뜬다. 유스케이스가 없으면 두 엔드포인트 모두 503 `TOOLS_DISABLED` 다. 소스는 `runtime/src/main/kotlin/io/telos/portal/runtime/` 이다.

인증·CSRF·오류 본문·traceId·SSE 공통 규칙은 [공통 규약](README.md)을 따른다.

## 엔드포인트 요약

| 메서드 | 경로 | 액션(TRN) | 성공 | 설명 |
|---|---|---|---|---|
| GET | `/api/teams/{team}/apps/{app}/environments/{environment}/runtime` | `runtime:Read` (`trn:telos:<env>:<team>:app/<app>`) | 200 | Deployment·ReplicaSet·Pod·이벤트 |
| GET | `/api/teams/{team}/apps/{app}/environments/{environment}/runtime/pods/{pod}/log` | `runtime:ReadLogs` (같은 TRN) | 200 `text/event-stream` | Pod 로그 SSE |

## 대상 클러스터 연결 (조회 SA)

포털은 대상 클러스터마다 조회 전용 클라이언트 하나를 둔다(`RuntimeConfig`, `RuntimeClusters`). 쓰기 메서드는 없다(`RuntimeClusterOutPort`, design.md §3.11.4).

| 설정 키 | 값 | 설명 |
|---|---|---|
| `telos.portal.runtime.kubeconfig` | 파일 경로 | 포털 런타임 조회 SA 토큰으로 만든 전용 kubeconfig. 비밀값이라 설정 파일에 값을 두지 않고 경로만 둔다. 비어 있으면 런타임 조회 전체가 꺼진다 |
| `telos.portal.runtime.clusters` | `CLUSTER_ID → 컨텍스트 이름` | 경로의 `{environment}` 가 이 키다. 값이 `in-cluster` 면 kubeconfig 대신 포털 Pod 의 서비스 계정으로 읽는다 |

배포 프로필별 값(`portal-app/src/main/resources/`):

| 프로필 | kubeconfig | clusters |
|---|---|---|
| `portal-mgmt-kr1` (nhncloud) | `/secrets/runtime-kubeconfig-alpha-kr1` (OpenBao KV `platform/portal/runtime/alpha-kr1`, ExternalSecret 이 `/secrets` 에 파일로 넣는다) | `alpha-kr1: telos-nhncloud-alpha-kr1`, `mgmt-kr1: in-cluster` |
| `portal-mgmt` (로컬 프로필) | `/secrets/runtime-kubeconfig-alpha` | `alpha: telos-local-alpha` |
| `portal-local` (로컬 개발) | 환경 변수 `TELOS_PORTAL_RUNTIME_KUBECONFIG` (`make portal-dev` 가 SA 의 짧은 토큰으로 만든다) | `portal-dev-*` 프로필이 정한다 |

- 조회 SA 는 `telos-portal/telos-portal-runtime` 이고 팀 앱 네임스페이스의 `pods`, `pods/log`, `events`, `deployments`, `replicasets` 만 읽는다(`ClusterReader` KDoc, design.md §3.13.6). 실제 Role 정의는 이 저장소에 없다 (코드 미확인).
- `in-cluster` 클러스터(Management 자신)는 `platform` 앱 네임스페이스 Role 만 받는다(설정 주석, telos-gitops `clusters/<id>/portal`).
- `in-cluster` 클라이언트를 만들지 못하면(SA 토큰 미마운트) 그 클러스터만 빼고 기동한다. 그 클러스터 요청은 404 `ENVIRONMENT_NOT_FOUND` 다.
- 클러스터 API 오류는 역할 이름 `target-cluster` 와 HTTP 상태만 응답에 싣는다. 로그에도 원문 대신 상태와 예외 클래스만 남긴다.

## 공통: 경로 변수와 인가 순서

| 이름 | 타입 | 규칙 | 위반 시 |
|---|---|---|---|
| `team` | string | RFC 1123 라벨, 42자 이하 `^[a-z0-9]([-a-z0-9]{0,40}[a-z0-9])?$` (ADR 0032) | 400 `INVALID_IDENTIFIER` |
| `app` | string | 같은 라벨 규칙 | 400 `INVALID_IDENTIFIER` |
| `environment` | string | 같은 라벨 규칙. 클러스터 ID(CLUSTER_ID) | 400 `INVALID_IDENTIFIER` |
| (계산) 네임스페이스 `app-<team>-<app>` | string | 라벨 규칙(63자). 넘으면 거부 | 400 `INVALID_IDENTIFIER` |

처리 순서(`RuntimeController`):

1. 경로 변수를 VO(`TenantId`, `AppName`, `EnvironmentId`, `RuntimeScope`)로 검사한다.
2. `ResourceNames.app(environment, team, app)` 으로 TRN 을 만든다. 환경이 CLUSTER_ID → 논리 환경 대응표(`telos.portal.environments`)에 없으면 404 `ENVIRONMENT_NOT_FOUND`(인가 모듈).
3. `AccessGuard.require` 로 판정한다. 다른 팀은 404 `NOT_FOUND`, 권한 없음은 403 `ACCESS_DENIED`. 판정은 감사 기록에 남는다(로그는 요청마다 감사).
4. 유스케이스가 없으면 503 `TOOLS_DISABLED`.
5. 대응표에는 있지만 `telos.portal.runtime.clusters` 에 연결이 없는 환경이면 404 `ENVIRONMENT_NOT_FOUND`(런타임 모듈).

로그 엔드포인트는 1 에서 `RuntimeScope`(team, app, environment)만 검사하고, `pod`·`container`·`tail` 검사는 3·4(인가, `TOOLS_DISABLED` 확인) 뒤에 한다. 그래서 권한 없는 사용자가 `tail=0` 이나 틀린 `pod` 를 보내면 400 이 아니라 403 을 받는다.

## 런타임 상태 조회
`GET /api/teams/{team}/apps/{app}/environments/{environment}/runtime`

- 인가: 액션 `runtime:Read`, TRN `trn:telos:<논리 환경>:<team>:app/<app>` (`ResourceNames.app`)
- 경로 변수: 위 공통 표. 쿼리 없음
- 요청 본문: 없음
- 응답: 200, 본문 `RuntimeResponse`. 네임스페이스가 없으면 네 목록이 모두 빈 배열이다(`RuntimeClusterOutPort` KDoc). 목록은 커서 없이 전부 준다.

`RuntimeResponse`

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `deployments` | array<Deployment> | 아니오 | |
| `replicaSets` | array<ReplicaSet> | 아니오 | |
| `pods` | array<Pod> | 아니오 | |
| `events` | array<Event> | 아니오 | core/v1 이벤트, `lastSeen` 최근 것부터 |

Deployment

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `name` | string | 아니오 | |
| `replicas` | integer | 아니오 | `spec.replicas`, 없으면 0 |
| `readyReplicas` | integer | 아니오 | 없으면 0 |
| `updatedReplicas` | integer | 아니오 | 없으면 0 |
| `availableReplicas` | integer | 아니오 | 없으면 0 |
| `images` | array<string> | 아니오 | Pod 템플릿 컨테이너 이미지 |
| `revision` | string | 예 | 주석 `deployment.kubernetes.io/revision` |
| `conditions` | array<Condition> | 아니오 | `type`, `status`(string), `reason`·`message`(string, null 가능). Kubernetes 원문 |

ReplicaSet

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `name` | string | 아니오 | |
| `owner` | string | 예 | 첫 ownerReference 이름(보통 Deployment) |
| `revision` | string | 예 | 주석 `deployment.kubernetes.io/revision` |
| `replicas` | integer | 아니오 | |
| `readyReplicas` | integer | 아니오 | |
| `images` | array<string> | 아니오 | |
| `createdAt` | string(ISO-8601) | 예 | |

Pod

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `name` | string | 아니오 | |
| `phase` | string | 예 | Kubernetes 원문(`Pending`, `Running`, `Succeeded`, `Failed`, `Unknown`) |
| `node` | string | 예 | |
| `startedAt` | string(ISO-8601) | 예 | |
| `owner` | string | 예 | 첫 ownerReference 이름(보통 ReplicaSet) |
| `ready` | boolean | 아니오 | 컨테이너 상태가 하나 이상 있고 모두 ready |
| `restarts` | integer | 아니오 | 컨테이너 재시작 합 |
| `containers` | array<Container> | 아니오 | |

Container

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `name` | string | 아니오 | |
| `image` | string | 예 | |
| `ready` | boolean | 아니오 | |
| `restartCount` | integer | 아니오 | |
| `state` | string | 아니오 | `RUNNING`, `WAITING`, `TERMINATED`, `UNKNOWN` |
| `reason` | string | 예 | Kubernetes 원문(`CrashLoopBackOff`, `OOMKilled` 등). waiting → terminated → 직전 terminated 순으로 고른다 |

Event

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `type` | string | 예 | Kubernetes 원문(`Normal`, `Warning`) |
| `reason` | string | 예 | |
| `message` | string | 예 | |
| `objectKind` | string | 예 | involvedObject.kind |
| `objectName` | string | 예 | involvedObject.name |
| `count` | integer | 아니오 | 없으면 1 |
| `lastSeen` | string(ISO-8601) | 예 | `lastTimestamp` → `eventTime` → 생성 시각 순 |

```json
{
  "deployments": [
    {
      "name": "hello",
      "replicas": 2,
      "readyReplicas": 2,
      "updatedReplicas": 2,
      "availableReplicas": 2,
      "images": ["harbor.example.internal/team-sample/hello@sha256:9b1c0e…"],
      "revision": "4",
      "conditions": [{ "type": "Available", "status": "True", "reason": "MinimumReplicasAvailable", "message": "Deployment has minimum availability." }]
    }
  ],
  "replicaSets": [
    { "name": "hello-7d9c5b6f4", "owner": "hello", "revision": "4", "replicas": 2, "readyReplicas": 2, "images": ["harbor.example.internal/team-sample/hello@sha256:9b1c0e…"], "createdAt": "2026-11-28T01:20:00Z" }
  ],
  "pods": [
    {
      "name": "hello-7d9c5b6f4-abcde",
      "phase": "Running",
      "node": "alpha-kr1-node-0",
      "startedAt": "2026-11-28T01:20:05Z",
      "owner": "hello-7d9c5b6f4",
      "ready": true,
      "restarts": 0,
      "containers": [{ "name": "app", "image": "harbor.example.internal/team-sample/hello@sha256:9b1c0e…", "ready": true, "restartCount": 0, "state": "RUNNING", "reason": null }]
    }
  ],
  "events": [
    { "type": "Normal", "reason": "Pulled", "message": "Container image already present on machine", "objectKind": "Pod", "objectName": "hello-7d9c5b6f4-abcde", "count": 1, "lastSeen": "2026-11-28T01:20:04Z" }
  ]
}
```

- 오류:

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | 팀·앱·환경 형식, 네임스페이스 길이 |
| 400 | `INVALID_RESOURCE` | TRN 형식 재검사 실패(VO 를 통과하면 생기지 않는다) |
| 401 | `UNAUTHENTICATED`, `INVALID_IDENTITY` | 로그인 없음, 신원 불완전 |
| 403 | `ACCESS_DENIED` | 자기 팀인데 `runtime:Read` 가 없다 |
| 404 | `NOT_FOUND` | 다른 팀 앱 |
| 404 | `ENVIRONMENT_NOT_FOUND` | 대응표에 없는 환경(인가 모듈, detail "환경을 찾을 수 없습니다"), 또는 런타임 연결이 없는 환경(런타임 모듈, detail "조회할 수 없는 환경입니다") |
| 502 | `TOOL_API_FAILED` | 대상 클러스터 API 실패. detail `target-cluster 호출에 실패했습니다 (HTTP <상태>)` |
| 503 | `TOOLS_DISABLED` | `telos.portal.runtime.kubeconfig` 가 비어 런타임 조회가 꺼짐 |

## Pod 로그 스트림
`GET /api/teams/{team}/apps/{app}/environments/{environment}/runtime/pods/{pod}/log`

- 인가: 액션 `runtime:ReadLogs`, TRN `trn:telos:<논리 환경>:<team>:app/<app>` (`ResourceNames.app`). 요청마다 감사 기록이 남고 로그 내용은 저장하지 않는다.
- 응답 형식: `produces = text/event-stream`
- 경로 변수·쿼리:

| 이름 | 위치 | 타입 | 규칙 | 기본값 |
|---|---|---|---|---|
| `team`, `app`, `environment` | 경로 | string | 공통 표 | |
| `pod` | 경로 | string | RFC 1123 subdomain `^[a-z0-9]([-a-z0-9.]{0,251}[a-z0-9])?$`. 앱 네임스페이스 안에서만 찾는다 | |
| `container` | 쿼리 | string | RFC 1123 라벨 | 없음(Kubernetes 기본 컨테이너 선택) |
| `tail` | 쿼리 | integer | 1~2000. 밖이면 400 `INVALID_IDENTIFIER` | 200 |
| `follow` | 쿼리 | boolean | `true` 면 끊을 때까지 이어 받는다. `false` 면 tail 만큼 한 번 읽고 끝 | `true` |

- 요청 본문: 없음
- 요청 헤더 `Last-Event-ID`: 받지 않는다. 이 스트림은 이어 받기를 지원하지 않는다(아래 "CLAUDE.md 와 다른 점").

### 이벤트

| 이벤트 이름 | `id` | data (JSON) | 설명 |
|---|---|---|---|
| `log` | 없음 | `{"lines": array<string>}` | 줄 묶음. 줄바꿈 문자는 빠진다 |
| `end` | 없음 | `{"reason": string}` | 스트림 끝. 보낸 뒤 서버가 연결을 닫는다 |

`end.reason`

| 값 | 언제 |
|---|---|
| `COMPLETED` | 로그가 끝났다(`follow=false` 로 tail 을 다 읽음, 컨테이너 종료, API 서버 바이트 상한 2 MiB 에 닿아 API 서버가 스트림을 닫음) |
| `LINE_LIMIT` | 이 스트림에서 20,000 줄을 보냈다 |
| `BYTE_LIMIT` | 4 MiB 를 보냈다(문자 수 + 줄마다 1 로 센다). API 서버 상한(2 MiB)이 먼저 닿는 경우가 많다 (코드 해석) |
| `TIME_LIMIT` | 스트림을 연 지 10분이 지난 뒤 줄이 하나 더 왔다 |

```text
event:log
data:{"lines":["2026-11-28T01:20:06.120Z INFO  Started HelloApplication in 3.2 seconds","2026-11-28T01:20:07.004Z INFO  GET /hello 200"]}

event:end
data:{"reason":"LINE_LIMIT"}
```

### 상한과 묶음 (`PodLogStreamer`)

| 항목 | 값 | 닿으면 |
|---|---|---|
| 동시 스트림 (포털 인스턴스 하나 기준, D6) | 20 | 스트림을 열기 전에 503 `TOOLS_BUSY` |
| 스트림 하나의 줄 수 | 20,000 | `end` (`LINE_LIMIT`) |
| 스트림 하나의 전송량 | 4 MiB | `end` (`BYTE_LIMIT`) |
| 스트림 하나의 시간 | 10분 | `end` (`TIME_LIMIT`) |
| API 서버 `limitBytes` | 2 MiB (`PodLogUseCase`) | API 서버가 자른다 → `COMPLETED` |
| SseEmitter 타임아웃 | 10분 30초 | 연결을 닫는다(`end` 없이) |
| 묶음 크기 | 200 줄 | 그때 보낸다 |
| 묶음 지연 | 500ms | 지나면 보낸다 |

- 묶음은 200 줄이 되거나, 더 읽을 것이 없거나(`reader.ready()` 가 false), 직전 전송에서 500ms 가 지나면 보낸다. 조용한 Pod 의 줄도 바로 화면에 나간다.
- `TIME_LIMIT` 판정은 줄을 받을 때만 한다. 10분 동안 줄이 더 오지 않으면 SseEmitter 타임아웃(10분 30초)이 로그를 닫고 `end` 없이 연결이 끝난다 (코드 해석).
- 스트림 도중 화면이 끊으면 로그 연결을 닫고 허가 수를 돌려준다. 스트림 도중 예기치 않은 예외는 `end` 없이 연결을 오류로 닫는다(로그에는 예외 클래스만).
- 상한은 포털 Pod 하나 안의 세마포어다. 여러 Pod 로 늘리면 전체 상한은 Pod 수만큼 커진다 (코드 해석).

### 오류 (스트림을 열기 전, problem+json)

로그 열기는 요청 스레드에서 한다. Pod 가 없거나 클러스터가 실패하면 SSE 를 열기 전에 problem+json 으로 답한다.

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | 팀·앱·환경·Pod·컨테이너 형식, `tail` 범위 밖 |
| 400 | `BAD_REQUEST` | `tail`·`follow` 가 숫자·불리언이 아니다(MVC) |
| 401 | `UNAUTHENTICATED`, `INVALID_IDENTITY` | |
| 403 | `ACCESS_DENIED` | 자기 팀인데 `runtime:ReadLogs` 가 없다 |
| 404 | `NOT_FOUND` | 다른 팀 앱 |
| 404 | `ENVIRONMENT_NOT_FOUND` | 대응표 또는 런타임 연결에 없는 환경 |
| 404 | `POD_NOT_FOUND` | 앱 네임스페이스에 그 Pod 가 없다(다른 네임스페이스 Pod 도 같다). 지정한 컨테이너가 없어 API 서버가 404 를 줄 때도 같다 |
| 502 | `TOOL_API_FAILED` | 대상 클러스터 API 실패 |
| 503 | `TOOLS_BUSY` | 동시 스트림 20 개를 넘었다 |
| 503 | `TOOLS_DISABLED` | 런타임 조회가 꺼짐 |

### 시퀀스: 로그 SSE 스트림

```mermaid
sequenceDiagram
    participant B as "Browser (FE)"
    participant C as "portal-api RuntimeController"
    participant G as "AccessGuard"
    participant S as "PodLogStreamer"
    participant U as "PodLogUseCase"
    participant K as "Kubernetes API (대상 클러스터)"

    B->>C: GET .../runtime/pods/{pod}/log?tail=200&follow=true
    C->>C: RuntimeScope 검사 (team, app, environment)
    C->>G: require(runtime:ReadLogs, trn:telos:<env>:<team>:app/<app>)
    G-->>C: 허용 (감사 기록)
    C->>C: pod, container, tail 1~2000 검사
    C->>S: stream(open)
    S->>S: 세마포어 tryAcquire (20)
    alt 상한 초과
        S-->>B: 503 TOOLS_BUSY (problem+json)
    end
    S->>U: open(PodLogQuery)
    U->>K: GET pods/{pod} (네임스페이스 app-<team>-<app>)
    alt Pod 없음
        K-->>U: 없음
        U-->>B: 404 POD_NOT_FOUND (problem+json, 허가 반환)
    end
    U->>K: GET pods/{pod}/log?follow&tailLines&limitBytes=2MiB
    K-->>S: 로그 스트림
    S-->>B: 200 text/event-stream
    loop 줄 읽기 (가상 스레드)
        K-->>S: 줄
        S-->>B: event:log {"lines":[...]} (200줄, 읽을 것 없음, 500ms)
    end
    S-->>B: event:end {"reason":"COMPLETED | LINE_LIMIT | BYTE_LIMIT | TIME_LIMIT"}
    S->>K: 로그 연결 닫기
    S->>S: 허가 반환
```

## CLAUDE.md 와 다른 점

- CLAUDE.md §5-1 "스트림 (SSE)" 은 `id` 가 다음 위치이고 화면이 `Last-Event-ID` 로 이어 받으며 `end` 이벤트에 `reason`, `next` 가 있다고 쓴다. 이것은 빌드 로그(`delivery` `BuildLogStreamer`)의 동작이다. Pod 로그 스트림은 `id` 를 싣지 않고 `Last-Event-ID` 를 읽지 않으며 `end` 는 `reason` 만 있다. 다시 열면 `tail` 기준으로 처음부터 받는다.

## 소스

- `runtime/src/main/kotlin/io/telos/portal/runtime/adapter/status/restIn/RuntimeController.kt`
- `runtime/src/main/kotlin/io/telos/portal/runtime/adapter/status/restIn/RuntimeResponses.kt`
- `runtime/src/main/kotlin/io/telos/portal/runtime/adapter/status/restIn/PodLogStreamer.kt`
- `runtime/src/main/kotlin/io/telos/portal/runtime/adapter/common/web/RuntimeExceptionHandler.kt`
- `runtime/src/main/kotlin/io/telos/portal/runtime/adapter/common/config/RuntimeConfig.kt`
- `runtime/src/main/kotlin/io/telos/portal/runtime/adapter/cluster/kubernetesOut/KubernetesRuntimeAdapter.kt`
- `runtime/src/main/kotlin/io/telos/portal/runtime/application/service/PodLogUseCase.kt`
- `runtime/src/main/kotlin/io/telos/portal/runtime/application/port/inbound/logs/PodLogQuery.kt`
- `runtime/src/main/kotlin/io/telos/portal/runtime/domain/model/Identifiers.kt`
- `runtime/src/main/kotlin/io/telos/portal/runtime/domain/exception/DomainException.kt`
- `runtime/src/main/kotlin/io/telos/portal/runtime/RuntimeEnabled.kt`
- `core/common-kubernetes/src/main/kotlin/io/telos/portal/common/kubernetes/ClusterReader.kt`
- `portal-app/src/main/resources/application-portal-mgmt-kr1.yml`, `application-portal-mgmt.yml`, `application-portal-local.yml`
