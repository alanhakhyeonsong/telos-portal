# observe API

앱 상세 > 관측 화면과 운영 > 플랫폼 알림의 API 다. 지표(Prometheus), 로그(Loki), 트레이스(Tempo)를 앱 범위로 좁혀 조회하고, Alertmanager 웹훅으로 받아 저장한 알림을 목록으로 준다. 알림 수신 웹훅 `POST /hooks/observe/alertmanager` 는 [기계 API](hooks.md#alertmanager-알림-수신)에 있다.

켜지는 조건은 둘이다.

- `@ObserveEnabled`: `telos.portal.observe.enabled=true`. 컨트롤러, `ObserveAccess`, 알림 저장·목록·정리가 뜬다(포털 DB 필요).
- `@ObserveQueryEnabled`: 위 조건 + `telos.portal.observe.prometheus-url` 이 비어 있지 않음. 지표·로그·트레이스·배포 전후 비교 유스케이스와 백엔드 클라이언트가 뜬다. `loki-url`, `tempo-url` 도 함께 두어야 하고 하나라도 비면 기동이 실패한다(`ObserveBackendConfig`). 이 조건이 꺼져 있으면 조회 API 는 503 `OBSERVE_DISABLED` 이고 알림 목록(`/alerts`, `/api/platform/alerts`)은 그대로 동작한다.

배포 프로필(`application-portal-deploy.yml`)의 백엔드는 Management 클러스터 안 Service 이고 인증이 없다. 범위 라벨은 포털이 붙인다. 소스는 `observe/src/main/kotlin/io/telos/portal/observe/` 이다.

인증·CSRF·오류 본문·커서 목록·traceId 공통 규칙은 [공통 규약](README.md)을 따른다.

## 엔드포인트 요약

앞 경로 `P` = `/api/teams/{team}/apps/{app}/environments/{environment}/observe`

| 메서드 | 경로 | 액션(TRN) | 성공 | 설명 |
|---|---|---|---|---|
| GET | `P/panels` | `observe:ReadMetrics` (`trn:telos:<env>:<team>:app/<app>`) | 200 | 그릴 패널 목록과 쓸 수 있는지 |
| GET | `P/metrics/{panel}` | `observe:ReadMetrics` | 200 | 패널 하나의 시계열 |
| GET | `P/deliveries/{commitSha}/comparison` | `observe:ReadMetrics` + `deploy:Read` | 200 | 배포 기록 하나의 전후 비교 |
| GET | `P/logs` | `observe:ReadLogs` | 200 | 로그 검색 (커서) |
| GET | `P/traces` | `observe:ReadTraces` | 200 | 트레이스 목록 (최대 50) |
| GET | `P/traces/{traceId}` | `observe:ReadTraces` | 200 | 트레이스 하나 |
| GET | `P/alerts` | `observe:ReadMetrics` | 200 | 앱 알림 (커서) |
| GET | `/api/platform/alerts` | `platform:Read` (`trn:telos:mgmt:*:platform/alerts`) | 200 | 플랫폼 알림 (커서) |

## 공통: 범위와 인가 (`ObserveAccess`)

| 이름 | 타입 | 규칙 | 위반 시 |
|---|---|---|---|
| `team` | string | RFC 1123 라벨, 42자 이하 `^[a-z0-9]([-a-z0-9]{0,40}[a-z0-9])?$` (ADR 0032) | 400 `INVALID_IDENTIFIER` |
| `app` | string | 같은 라벨 규칙 | 400 `INVALID_IDENTIFIER` |
| `environment` | string | 같은 라벨 규칙. CLUSTER_ID 이고 관측 데이터의 `cluster` 라벨 값과 같다 | 400 `INVALID_IDENTIFIER` |
| (계산) 네임스페이스 `app-<team>-<app>` | string | 라벨 규칙(63자) | 400 `INVALID_IDENTIFIER` |

1. 경로 변수를 VO(`TenantId`, `AppName`, `EnvironmentId`, `ObserveScope`)로 검사한다.
2. `ResourceNames.app(environment, team, app)` 으로 TRN `trn:telos:<논리 환경>:<team>:app/<app>` 을 만든다. 대응표(`telos.portal.environments`)에 없는 환경은 404 `ENVIRONMENT_NOT_FOUND`.
3. `AccessGuard.require(user, action, trn)`. 다른 팀 404 `NOT_FOUND`, 권한 없음 403 `ACCESS_DENIED`. 판정은 감사 기록에 남는다.
4. 조회 유스케이스가 없으면 503 `OBSERVE_DISABLED`(지표·비교·로그·트레이스만).

범위는 서버가 정한다. 사용자는 질의문(PromQL·LogQL·TraceQL)을 보내지 못하고 패널 ID·필터 값만 고른다. 질의에 들어가는 범위 라벨은 `cluster="<environment>"`, `namespace="app-<team>-<app>"` 이다(ADR 0008).

### 질의문을 만드는 방식과 입력 주입 방지

| 백엔드 | 호출 | 질의문 | 사용자 입력이 들어가는 곳 |
|---|---|---|---|
| Prometheus | `GET /api/v1/query_range`, `GET /api/v1/query` | 고정 템플릿(`Panel`, `ComparisonSignals`)에 범위 라벨 `{cluster="…",namespace="…"}` 을 붙인다 | 없음. 범위 라벨 값은 VO 를 통과한 소문자·숫자·`-` 뿐이라 이스케이프할 문자가 없다. rate 범위·step 은 서버가 계산한 정수다 |
| Loki | `GET /loki/api/v1/query_range` (`direction=backward`) | `{cluster="…",namespace="…"}` 뒤에 `\| pod=` `\| trace_id=` `\| detected_level=` `\|= "<키워드>"` | Pod 는 VO(subdomain), traceId 는 VO(16진수 32자), 수준은 허용 목록, 키워드는 200자 이하·제어 문자 거부 뒤 `LogFilter.quote` 로 큰따옴표 문자열(역슬래시·큰따옴표 이스케이프)로만 넣는다 |
| Tempo | `GET /api/search?q=<TraceQL>`, `GET /api/v2/traces/{traceId}` | `{resource.cluster="…" && resource.namespace="…" && resource.service.namespace="<team>" [&& duration >= Nms] [&& status = error]}` | `minDurationMs` 는 0~3,600,000 정수, `errorsOnly` 는 불리언. 문자열 입력 없음. traceId 는 VO |

- 질의 문자열은 URL 인코딩(`JsonHttp.encode`)해서 보낸다.
- 백엔드 호출 상한(`BackendCalls`, 백엔드 어댑터마다): 동시 8건, 자리가 없으면 2초 기다린 뒤 503 `TOOLS_BUSY`. 클라이언트 타임아웃은 10초(세 클라이언트의 `DEFAULT_TIMEOUT_SECONDS`). 실패는 502 `TOOL_API_FAILED`, detail 은 `observability 호출에 실패했습니다 (HTTP <상태>)` 이고 원문은 싣지 않는다. 200 인데 해석하지 못한 응답도 `TOOL_API_FAILED`(상태 없음)다.
- Prometheus 구간 질의 결과는 30초 메모리 캐시다(키: 질의문·from·to·step, 500 항목). 인가는 캐시 앞에서 끝난다.

### 기간 (`TimeRange`)

지표·로그·트레이스의 `from`·`to` 는 같은 규칙이다.

| 쿼리 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `from` | string(ISO-8601 date-time) | `to` 보다 앞, 지금-30일 이후 | `to` - 1시간 |
| `to` | string(ISO-8601 date-time) | 지금+5분 이내(시계 차이 허용). 지금보다 뒤면 지금으로 자른다 | 지금 |

- 기간 최대 7일. 어기면 400 `INVALID_TIME_RANGE`(역전, 7일 초과, 30일 이전, 미래 끝, 시작이 미래). 형식이 틀리면 400 `BAD_REQUEST`(MVC).
- `step`(초)은 사용자가 정하지 않는다. `max(15, ceil(기간초 / 300))` 로 점 수를 300 이하로 둔다.
- 지표는 시작·끝을 step 경계로 내린 값으로 질의한다(같은 화면의 반복 조회가 같은 질의가 되어 캐시에 맞는다). 로그·트레이스는 내리지 않은 요청 값(끝은 지금으로 자름)을 쓴다.
- rate·increase 범위는 `max(60초, step)` 이다(수집 주기 30초의 두 배 이상).

## 패널 목록
`GET P/panels`

- 인가: 액션 `observe:ReadMetrics`, TRN `trn:telos:<env>:<team>:app/<app>` (`ResourceNames.app`)
- 경로 변수: 공통 표. 쿼리 없음
- 요청 본문: 없음
- 동작: `count(last_over_time(http_server_requests_seconds_count{<범위>}[1h]))` 를 지금 시각으로 한 번 묻는다. 값이 0 보다 크면 앱 지표가 있다. 없으면 `APP` 패널은 `available=false`, `reason=APP_METRICS_ABSENT`. `RESOURCE` 패널은 늘 쓸 수 있다.
- 응답: 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `items` | array<Panel> | 아니오 | 아래 고정 순서 |
| `items[].id` | string | 아니오 | 패널 ID |
| `items[].title` | string | 아니오 | 화면 제목 |
| `items[].unit` | string | 아니오 | 단위 |
| `items[].kind` | string | 아니오 | `APP`, `RESOURCE` |
| `items[].available` | boolean | 아니오 | |
| `items[].reason` | string | 예 | `APP_METRICS_ABSENT`. 쓸 수 있으면 null |

고정 패널(`Panel`)

| id | title | unit | kind | 계열 이름 |
|---|---|---|---|---|
| `requests` | 요청 수 | `req/s` | APP | `outcome` 라벨 값 |
| `error-rate` | 5xx 비율 | `ratio` | APP | `5xx` |
| `latency` | 지연 | `s` | APP | `p95`, `avg` (p95 는 앱이 히스토그램 버킷을 낼 때만 값이 있다) |
| `cpu` | CPU | `cores` | RESOURCE | `pod` 라벨 값, `requests`, `limits` |
| `memory` | 메모리 | `bytes` | RESOURCE | `pod` 라벨 값, `requests`, `limits` |
| `restarts` | 재시작 | `count` | RESOURCE | `pod` 라벨 값 |

앱 패널 질의는 프로브 URI(`uri!~"/healthz|/readyz"`)를 뺀다.

```json
{
  "items": [
    { "id": "requests", "title": "요청 수", "unit": "req/s", "kind": "APP", "available": false, "reason": "APP_METRICS_ABSENT" },
    { "id": "cpu", "title": "CPU", "unit": "cores", "kind": "RESOURCE", "available": true, "reason": null }
  ]
}
```

- 오류: [공통 오류](#공통-오류) 중 400 `INVALID_IDENTIFIER`, 401, 403, 404 `NOT_FOUND`·`ENVIRONMENT_NOT_FOUND`, 502 `TOOL_API_FAILED`, 503 `OBSERVE_DISABLED`·`TOOLS_BUSY`.

## 지표 패널 조회
`GET P/metrics/{panel}`

- 인가: 액션 `observe:ReadMetrics`, TRN `trn:telos:<env>:<team>:app/<app>`
- 경로 변수·쿼리:

| 이름 | 위치 | 타입 | 규칙 | 기본값 |
|---|---|---|---|---|
| `panel` | 경로 | string | 위 고정 패널 ID 중 하나. 아니면 404 `PANEL_NOT_FOUND` | |
| `from`, `to` | 쿼리 | string(ISO-8601) | [기간](#기간-timerange) | 최근 1시간 |

- 요청 본문: 없음
- 응답: 200. `available=false` 인 패널도 조회할 수 있고 값이 없으면 `series` 가 빈 배열이다.

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `panel` | string | 아니오 | 패널 ID |
| `unit` | string | 아니오 | |
| `stepSeconds` | integer | 아니오 | 서버가 정한 한 칸(초) |
| `series` | array<Series> | 아니오 | 패널 질의마다 계열 0개 이상 |
| `series[].name` | string | 아니오 | 위 표의 계열 이름 |
| `series[].points` | array<array<number>> | 아니오 | `[epoch 초, 값]`. 값이 없으면 null |

```json
{
  "panel": "cpu",
  "unit": "cores",
  "stepSeconds": 15,
  "series": [
    { "name": "hello-7d9c5b6f4-abcde", "points": [[1795831200, 0.012], [1795831215, 0.013]] },
    { "name": "requests", "points": [[1795831200, 0.2], [1795831215, 0.2]] }
  ]
}
```

- 오류: 공통 오류 + 400 `INVALID_TIME_RANGE`, 404 `PANEL_NOT_FOUND`.

### 시퀀스: 지표 패널 조회

```mermaid
sequenceDiagram
    participant B as "Browser (FE)"
    participant C as "portal-api ObserveController"
    participant A as "ObserveAccess / AccessGuard"
    participant U as "ObserveMetricsUseCase"
    participant M as "PrometheusMetricsAdapter"
    participant P as "Prometheus"

    B->>C: GET .../observe/metrics/cpu?from=&to=
    C->>A: scope(team, app, env, observe:ReadMetrics)
    A->>A: VO 검사, TRN 생성, 판정 (감사 기록)
    A-->>C: ObserveScope
    C->>C: TimeRange.of(from, to, now): 7일·30일·step
    C->>U: metric(MetricQuery)
    U->>U: Panel.byId, 고정 템플릿 + 범위 라벨
    loop 패널 질의마다 (cpu 는 pod·requests·limits 셋)
        U->>M: range(promql, range)
        alt 30초 캐시 있음
            M-->>U: 캐시된 계열
        else 캐시 없음
            M->>P: GET /api/v1/query_range (동시 8건 상한)
            P-->>M: matrix
            M-->>U: 계열 (캐시 저장)
        end
    end
    U-->>C: PanelResult
    C-->>B: 200 MetricResponse
```

## 배포 전후 비교
`GET P/deliveries/{commitSha}/comparison`

- 인가: 액션 `observe:ReadMetrics` 와 `deploy:Read`, 같은 TRN `trn:telos:<env>:<team>:app/<app>`. 둘 다 통과해야 한다.
- 경로 변수·쿼리:

| 이름 | 위치 | 타입 | 규칙 | 기본값 |
|---|---|---|---|---|
| `commitSha` | 경로 | string | `^[0-9a-f]{40}$`. 아니면 400 `INVALID_IDENTIFIER` | |
| `window` | 쿼리 | string | `10m`, `30m`, `60m`. 아니면 400 `INVALID_FILTER` | `30m` |

- 요청 본문: 없음
- 동작(`DeliveryComparisonUseCase`):
  1. 포털 DB `delivery_record` 에서 (팀, 앱, 환경, 커밋)의 `deployed_at` 을 읽는다(delivery 모듈 테이블을 읽기만 한다). 기록이 없으면 404 `DELIVERY_NOT_FOUND`, 배포 시각이 없으면 409 `NOT_DEPLOYED`.
  2. 배포 시각 d, 창 w 에 대해 신호마다 Prometheus instant 질의를 두 번 한다. 앞: 범위 `[w]` 를 d 에서 평가. 뒤: 범위 `[min(d+w, 지금) - d]` 를 그 끝 시각에서 평가. 뒤 구간이 1분 미만이면 뒤 값은 null.
  3. 포털 DB `observe_alert` 에서 `[d-w, d+w)` 에 울리고 있던 앱 알림을 최대 50건 읽는다.
- 응답: 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `deployedAt` | string(ISO-8601) | 아니오 | 배포 시각 |
| `windowMinutes` | integer | 아니오 | 10, 30, 60 |
| `afterComplete` | boolean | 아니오 | 뒤 구간이 다 지났는지. false 면 지금까지만 본 값이다 |
| `signals` | array<Signal> | 아니오 | 아래 고정 6개 |
| `signals[].id` | string | 아니오 | `requests`, `error-rate`, `latency`, `restarts`, `cpu`, `memory` |
| `signals[].unit` | string | 아니오 | `req/s`, `ratio`, `s`, `count`, `cores`, `bytes` |
| `signals[].before` | number | 예 | 앞 구간 값. 지표가 없으면 null |
| `signals[].after` | number | 예 | 뒤 구간 값. 지표가 없거나 1분이 안 지났으면 null |
| `alerts` | array<Alert> | 아니오 | [알림 필드](#앱-알림-목록)와 같다. 정렬은 `startsAt` 내림차순 |

`latency` 는 p95 가 있으면 p95, 없으면(히스토그램 버킷 없음) 평균이다. `memory` 는 구간 평균(`avg_over_time(...[w:1m])`)이다.

```json
{
  "deployedAt": "2026-11-28T01:20:00Z",
  "windowMinutes": 30,
  "afterComplete": true,
  "signals": [
    { "id": "requests", "unit": "req/s", "before": 3.1, "after": 3.4 },
    { "id": "error-rate", "unit": "ratio", "before": 0.0, "after": 0.02 },
    { "id": "latency", "unit": "s", "before": 0.041, "after": 0.058 },
    { "id": "restarts", "unit": "count", "before": 0.0, "after": 1.0 },
    { "id": "cpu", "unit": "cores", "before": 0.02, "after": 0.03 },
    { "id": "memory", "unit": "bytes", "before": 268435456.0, "after": 281018368.0 }
  ],
  "alerts": []
}
```

- 오류: 공통 오류 + 400 `INVALID_FILTER`(window), 404 `DELIVERY_NOT_FOUND`, 409 `NOT_DEPLOYED`.

### 시퀀스: 배포 전후 비교

```mermaid
sequenceDiagram
    participant B as "Browser (FE)"
    participant C as "portal-api ObserveController"
    participant A as "ObserveAccess / AccessGuard"
    participant U as "DeliveryComparisonUseCase"
    participant D as "PostgreSQL"
    participant P as "Prometheus"

    B->>C: GET .../observe/deliveries/{commitSha}/comparison?window=30m
    C->>A: scope(observe:ReadMetrics)
    C->>A: require(deploy:Read)
    C->>C: window 검사 (10m, 30m, 60m)
    C->>U: compare(ComparisonQuery)
    U->>D: select deployed_at from delivery_record
    alt 기록 없음
        U-->>B: 404 DELIVERY_NOT_FOUND
    else deployed_at 없음
        U-->>B: 409 NOT_DEPLOYED
    end
    loop 신호 6개
        U->>P: GET /api/v1/query (범위 [w], 시각 d)
        P-->>U: before
        opt 뒤 구간 1분 이상
            U->>P: GET /api/v1/query (범위 [뒤 구간], 시각 min(d+w, 지금))
            P-->>U: after
        end
    end
    U->>D: select from observe_alert ([d-w, d+w), 최대 50)
    U-->>C: ComparisonResult
    C-->>B: 200 ComparisonResponse
```

## 로그 검색
`GET P/logs`

- 인가: 액션 `observe:ReadLogs`, TRN `trn:telos:<env>:<team>:app/<app>`
- 쿼리:

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `from`, `to` | string(ISO-8601) | [기간](#기간-timerange) | 최근 1시간 |
| `pod` | string | RFC 1123 subdomain. 아니면 400 `INVALID_IDENTIFIER` | 없음 |
| `level` | string | `trace`, `debug`, `info`, `warn`, `error`, `fatal` (대소문자 무관, 소문자로 바꾼다). 아니면 400 `INVALID_FILTER` | 없음 |
| `q` | string | 키워드(포함 검색). 200자 이하, 제어 문자 금지. 아니면 400 `INVALID_FILTER` | 없음 |
| `traceId` | string | 소문자 16진수 32자, 모두 0 금지. 아니면 400 `INVALID_FILTER` | 없음 |
| `limit` | integer | 1~500. 아니면 400 `INVALID_PAGE_REQUEST` | 100 |
| `cursor` | string | 앞 쪽 `nextCursor` 그대로. 해석 실패는 400 `INVALID_PAGE_REQUEST` | 없음 |

빈 문자열 필터는 없는 것으로 본다. `level` 은 Loki `detected_level`, `pod`·`traceId` 는 structured metadata 로 거른다.

- 정렬: 최신순(Loki `direction=backward`). 하나 더 읽어 다음 쪽을 판정한다.
- 커서: 마지막 줄 시각(나노초)이고 다음 쪽은 그보다 앞선 줄이다. 커서는 요청 기간 끝을 넘지 못한다(7일 상한을 커서로 늘리지 못한다). 같은 나노초 줄이 쪽 경계에 걸리면 뒤 줄이 빠질 수 있다.
- 공통 `limit` 규칙(기본 20, 최대 100)과 다르다. 이 API 는 기본 100, 최대 500 이다.
- 요청 본문: 없음
- 응답: 200 `CursorPage<LogLine>`

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `items` | array<LogLine> | 아니오 | |
| `items[].time` | string(ISO-8601) | 아니오 | 나노초 정밀도 |
| `items[].pod` | string | 예 | |
| `items[].container` | string | 예 | |
| `items[].level` | string | 예 | `detected_level` (소문자) |
| `items[].traceId` | string | 예 | |
| `items[].message` | string | 아니오 | 줄이 JSON 이고 문자열 `message` 필드가 있으면 그 값, 아니면 줄 그대로. 8 KiB(8,192 문자)에서 자른다 |
| `items[].truncated` | boolean | 아니오 | 잘렸는지 |
| `nextCursor` | string | 예 | 마지막 쪽이면 null |

```json
{
  "items": [
    {
      "time": "2026-11-28T01:22:03.120456789Z",
      "pod": "hello-7d9c5b6f4-abcde",
      "container": "app",
      "level": "error",
      "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
      "message": "요청 처리 실패",
      "truncated": false
    }
  ],
  "nextCursor": "MTc5NTgzMTMyMzEyMDQ1Njc4OQ"
}
```

- 오류: 공통 오류 + 400 `INVALID_TIME_RANGE`·`INVALID_FILTER`·`INVALID_PAGE_REQUEST`.

## 트레이스 목록
`GET P/traces`

- 인가: 액션 `observe:ReadTraces`, TRN `trn:telos:<env>:<team>:app/<app>`
- 쿼리:

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `from`, `to` | string(ISO-8601) | [기간](#기간-timerange) | 최근 1시간 |
| `minDurationMs` | integer | 0~3,600,000. 아니면 400 `INVALID_FILTER` | 없음 |
| `errorsOnly` | boolean | `true` 면 `status = error` 만 | `false` |
| `limit` | integer | 1~50. 아니면 400 `INVALID_PAGE_REQUEST` | 50 |

- 범위: resource 속성 `cluster`, `namespace`(Alloy 가 붙인다), `service.namespace`(= 팀, 표준 앱 차트 `OTEL_RESOURCE_ATTRIBUTES`).
- 정렬: 시작 시각 내림차순. 커서는 없다.
- 요청 본문: 없음
- 응답: 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `items` | array<TraceSummary> | 아니오 | |
| `items[].traceId` | string | 아니오 | |
| `items[].rootName` | string | 예 | 루트 스팬 이름. 루트 서비스가 이 앱(`service.name` = `{app}`)이 아니면 null(다른 팀일 수 있다) |
| `items[].start` | string(ISO-8601) | 아니오 | |
| `items[].durationMs` | integer | 예 | |

```json
{
  "items": [
    { "traceId": "4bf92f3577b34da6a3ce929d0e0e4736", "rootName": "GET /hello", "start": "2026-11-28T01:22:03.100Z", "durationMs": 58 }
  ]
}
```

- 오류: 공통 오류 + 400 `INVALID_TIME_RANGE`·`INVALID_FILTER`·`INVALID_PAGE_REQUEST`.

## 트레이스 상세
`GET P/traces/{traceId}`

- 인가: 액션 `observe:ReadTraces`, TRN `trn:telos:<env>:<team>:app/<app>`
- 경로 변수: `traceId` string, 소문자 16진수 32자(모두 0 금지). 아니면 400 `INVALID_FILTER`. 기간 쿼리는 없다.
- 요청 본문: 없음
- 동작: Tempo `GET /api/v2/traces/{traceId}` 로 전체를 받아 범위(`cluster`, `namespace`, `service.namespace` 셋이 모두 맞음) 안 스팬만 보인다. 범위 밖 스팬은 개수만 준다. 범위 안 스팬이 없거나 Tempo 가 404 면 404 `TRACE_NOT_FOUND`(다른 팀 트레이스와 없는 트레이스를 구분하지 않는다).
- 응답: 200

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `traceId` | string | 아니오 | |
| `spans` | array<Span> | 아니오 | 시작 시각 오름차순 |
| `spans[].spanId` | string | 아니오 | 소문자 16진수 |
| `spans[].parentSpanId` | string | 예 | |
| `spans[].name` | string | 아니오 | |
| `spans[].service` | string | 예 | resource `service.name` |
| `spans[].start` | string(ISO-8601) | 아니오 | |
| `spans[].durationMs` | number | 아니오 | 소수 밀리초 |
| `spans[].error` | boolean | 아니오 | |
| `spans[].attributes` | object(string → string) | 아니오 | 허용 목록만: `method`, `uri`, `status`, `outcome`, `exception`, `error`, `http.method`, `http.route`, `http.status_code`, `http.request.method`, `http.response.status_code`, `db.system`, `db.operation`, `db.operation.name`, `rpc.service`, `rpc.method`, `server.address`, `server.port`, `peer.service`. URL 전체(`http.url`, `url.full`)는 질의 문자열에 비밀값이 들 수 있어 뺀다 |
| `hiddenSpans` | integer | 아니오 | 범위 밖(다른 팀·도구) 스팬 수 |

```json
{
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "spans": [
    {
      "spanId": "00f067aa0ba902b7",
      "parentSpanId": null,
      "name": "GET /hello",
      "service": "hello",
      "start": "2026-11-28T01:22:03.100Z",
      "durationMs": 57.8,
      "error": false,
      "attributes": { "http.route": "/hello", "http.response.status_code": "200" }
    }
  ],
  "hiddenSpans": 2
}
```

- 오류: 공통 오류 + 400 `INVALID_FILTER`, 404 `TRACE_NOT_FOUND`.

## 앱 알림 목록
`GET P/alerts`

- 인가: 액션 `observe:ReadMetrics`, TRN `trn:telos:<env>:<team>:app/<app>`. `@ObserveQueryEnabled` 와 관계없이 동작한다(포털 DB 만 읽는다).
- 쿼리:

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `state` | string | `FIRING`, `RESOLVED` (대문자 정확히). 아니면 400 `INVALID_FILTER` | 없음(전부) |
| `from` | string(ISO-8601) | 이 시각 뒤에도 울리고 있던 알림(`endsAt` 이 없거나 `from` 보다 뒤) | 없음 |
| `to` | string(ISO-8601) | 이 시각 전에 시작한 알림(`startsAt < to`) | 없음 |
| `limit` | integer | 공통 규칙 1~100 | 20 |
| `cursor` | string | `nextCursor` 그대로. (startsAt, fingerprint) | 없음 |

`from`·`to` 에는 `TimeRange` 규칙(7일·30일)이 걸리지 않는다. 역전 검사도 없다(결과가 빌 뿐이다).

- 범위: `cluster = {environment}` 이고 `namespace = app-<team>-<app>` 인 알림(정확히 비교).
- 정렬: `startsAt` 내림차순, 같으면 `fingerprint` 내림차순. 하나 더 읽어 다음 쪽을 판정한다.
- 요청 본문: 없음
- 응답: 200 `CursorPage<Alert>`

| 필드 | 타입 | null 가능 | 설명 |
|---|---|---|---|
| `items[].fingerprint` | string | 아니오 | Alertmanager fingerprint(16진수 16자) |
| `items[].alertname` | string | 아니오 | |
| `items[].severity` | string | 예 | 라벨 `severity` |
| `items[].state` | string | 아니오 | `FIRING`, `RESOLVED` |
| `items[].startsAt` | string(ISO-8601) | 아니오 | |
| `items[].endsAt` | string(ISO-8601) | 예 | 울리는 중이면 null |
| `items[].summary` | string | 예 | annotation `summary` (1,000자에서 자름) |
| `items[].cluster` | string | 예 | 라벨 `cluster` (CLUSTER_ID) |
| `items[].namespace` | string | 예 | 라벨 `namespace` |
| `nextCursor` | string | 예 | 마지막 쪽이면 null |

```json
{
  "items": [
    {
      "fingerprint": "3f2c1a9b8d7e6f50",
      "alertname": "KubePodCrashLooping",
      "severity": "warning",
      "state": "FIRING",
      "startsAt": "2026-11-28T01:25:00Z",
      "endsAt": null,
      "summary": "Pod is crash looping.",
      "cluster": "alpha-kr1",
      "namespace": "app-team-sample-hello"
    }
  ],
  "nextCursor": null
}
```

- 오류: 400 `INVALID_IDENTIFIER`·`INVALID_FILTER`·`INVALID_PAGE_REQUEST`, 400 `BAD_REQUEST`(시각 형식), 401, 403, 404 `NOT_FOUND`·`ENVIRONMENT_NOT_FOUND`.

## 플랫폼 알림 목록
`GET /api/platform/alerts`

- 인가: 액션 `platform:Read`, TRN `trn:telos:mgmt:*:platform/alerts` (`ResourceNames.platform("alerts")`). 운영 영역이라 팀 경로가 없다.
- 쿼리:

| 이름 | 타입 | 규칙 | 기본값 |
|---|---|---|---|
| `cluster` | string | RFC 1123 라벨(CLUSTER_ID). 아니면 400 `INVALID_IDENTIFIER`. 대응표 검사는 하지 않는다 | 없음(전체 클러스터) |
| `state` | string | `FIRING`, `RESOLVED`. 아니면 400 `INVALID_FILTER` | 없음 |
| `limit` | integer | 공통 규칙 1~100 | 20 |
| `cursor` | string | `nextCursor` 그대로 | 없음 |

- 범위: `namespace` 가 없거나 `app-` 으로 시작하지 않는 알림. 기간 필터는 없다.
- 정렬·응답: [앱 알림 목록](#앱-알림-목록)과 같다.
- 오류: 400 `INVALID_IDENTIFIER`·`INVALID_FILTER`·`INVALID_PAGE_REQUEST`, 401, 403 `ACCESS_DENIED`(운영 역할 없음).

## 공통 오류

| 상태 | code | 언제 |
|---|---|---|
| 400 | `INVALID_IDENTIFIER` | 팀·앱·환경·Pod·커밋·cluster 형식, 네임스페이스 길이 |
| 400 | `INVALID_TIME_RANGE` | 기간 역전, 7일 초과, 30일 이전, 미래 |
| 400 | `INVALID_FILTER` | 키워드 길이·제어 문자, 수준, traceId, window, minDurationMs, state |
| 400 | `INVALID_PAGE_REQUEST` | limit 범위, cursor 해석 실패 |
| 400 | `BAD_REQUEST` | 시각·숫자·불리언 형식(MVC) |
| 401 | `UNAUTHENTICATED`, `INVALID_IDENTITY` | |
| 403 | `ACCESS_DENIED` | 자기 팀인데 액션이 없다 |
| 404 | `NOT_FOUND` | 다른 팀 앱 |
| 404 | `ENVIRONMENT_NOT_FOUND` | 대응표에 없는 환경 |
| 404 | `PANEL_NOT_FOUND`, `TRACE_NOT_FOUND`, `DELIVERY_NOT_FOUND` | 각 엔드포인트 |
| 409 | `NOT_DEPLOYED` | 배포 시각이 없는 기록 |
| 502 | `TOOL_API_FAILED` | Prometheus·Loki·Tempo 호출 실패, 응답 해석 실패. detail `observability 호출에 실패했습니다 (HTTP <상태>)` |
| 503 | `OBSERVE_DISABLED` | 백엔드 주소(`prometheus-url`)가 없다 |
| 503 | `TOOLS_BUSY` | 백엔드 동시 호출 상한(8)에서 2초 기다려도 자리가 없다 |

## CLAUDE.md 와 다른 점

- CLAUDE.md §5-1 오류 코드 표의 `TOOLS_BUSY` 설명은 "로그 스트림 상한"뿐이다. 이 모듈에서는 관측 백엔드 동시 호출 상한에도 쓴다.
- 같은 절 "목록" 의 `limit` 기본 20·최대 100 과 달리 로그 검색은 기본 100·최대 500, 트레이스 목록은 기본·최대 50(커서 없음)이다.

## 소스

- `observe/src/main/kotlin/io/telos/portal/observe/adapter/observe/restIn/ObserveController.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/observe/restIn/PlatformAlertController.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/observe/restIn/ObserveAccess.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/observe/restIn/ObserveResponses.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/observe/restIn/AlertCursors.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/common/web/ObserveExceptionHandler.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/common/support/BackendCalls.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/common/config/ObserveBackendConfig.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/metrics/prometheusOut/PrometheusMetricsAdapter.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/logs/lokiOut/LokiLogsAdapter.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/traces/tempoOut/TempoTracesAdapter.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/delivery/jdbcOut/JdbcDeliveryTimeAdapter.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/adapter/alert/jdbcOut/JdbcAlertStoreAdapter.kt`
- `observe/src/main/kotlin/io/telos/portal/observe/application/service/` (`ObserveMetricsUseCase`, `DeliveryComparisonUseCase`, `ObserveLogsUseCase`, `ObserveTracesUseCase`, `AlertQueryUseCase`, `support/ComparisonSignals`)
- `observe/src/main/kotlin/io/telos/portal/observe/domain/model/` (`Panels.kt`, `TimeRange.kt`, `LogFilter.kt`, `Identifiers.kt`, `Alert.kt`)
- `observe/src/main/kotlin/io/telos/portal/observe/ObserveEnabled.kt`, `ObserveQueryEnabled.kt`
- `core/common-prometheus/`, `core/common-loki/`, `core/common-tempo/` (클라이언트)
