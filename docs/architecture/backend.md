# Portal BE 아키텍처

포털 BE(`portal-api`)의 모듈 구성, 요청 처리 경로, 외부 도구 연계, 저장소, 백그라운드 작업을 한곳에 정리한다. 설계 결정의 원본은 `telos-platform/docs/design.md` §3.11(포털), §3.13(인가), §3.14.1(프로비저너)과 ADR 0018·0022·0023·0031·0032 다. 이 문서는 그 결정이 코드에 어떻게 놓였는지를 설명한다.

- 기준 시점: 2026-11-28 (`main`)
- 관련 문서: [배포 대상 모듈](deployment.md), [API 명세](../api/README.md)

## 1. 목적 (Goal)

- 사용자 단일 진입점인 포털 화면(`portal-web`)이 부르는 API 를 제공한다(BFF).
- 배포 경로(커밋 → 빌드 → GitOps → 동기화) 밖에 있다. 포털이 멈춰도 배포는 돈다. 포털 API 는 대상 클러스터에 쓰지 않고, 쓰기는 Jenkins Job 실행, GitOps 커밋·PR 로만 한다.
- 예외는 프로비저너 하나다. 팀·앱 단위 도구 설정을 대조해 적용한다. 쓸 수 있는 범위는 머신 신원 권한과 ValidatingAdmissionPolicy `telos-provisioner-scope` 가 정한다.

## 2. 배경 (Context)

| 항목 | 값 |
|---|---|
| 언어·런타임 | Kotlin 2.3, JDK 25 (Temurin 25 JRE 이미지) |
| 프레임워크 | Spring Boot 4.1, Spring MVC + 가상 스레드 (WebFlux 를 쓰지 않는다) |
| 인증 | Keycloak OIDC (code + PKCE), BFF 세션 쿠키 `TELOS_SESSION` (Spring Session JDBC, 8시간) |
| 인가 | 정책 파일(`/policy`, 원본 `telos-gitops/iam/`) + CEL 판정, TRN 리소스 이름 (ADR 0031) |
| 저장소 | PostgreSQL (`portal` DB, Flyway 는 `portal-app` 이 소유) |
| 관측 | 구조화 로그(logstash JSON), OTLP 트레이스·지표, 응답 헤더 `X-Trace-Id` |
| 빌드 | Gradle 여러 모듈, 컨벤션 플러그인(`build-logic`), 버전 카탈로그 `gradle/libs.versions.toml` |

## 3. 설계 (Design)

### 3.1 Gradle 모듈

모듈은 세 종류다. 실행 모듈 하나가 도메인 모듈을 조립하고, 도메인 모듈은 도구 클라이언트를 어댑터로 감싼다.

| 종류 | 모듈 | 역할 |
|---|---|---|
| 실행 | `portal-app` | 실행 jar(`app.jar`). 보안 필터 체인, 오류 본문, 추적 ID, 프로브, 사설 CA 신뢰(`ExtraTrust`), 모듈 사이 브리지(`io.telos.portal.bridge`), Flyway 마이그레이션 |
| 도메인 | `authz` | 로그인 신원 해석(`/api/me`), 권한 조회, 인가 판정과 감사 기록. 다른 모듈이 쓰는 정책 집행 지점 `AccessGuard` (공유 모듈) |
| 도메인 | `delivery` | 앱 목록, 빌드, 이미지, 배포 기록(주기 조회·이벤트 수신), 롤백, 저장소 연결, 테넌트 목록과 팀 등록(카탈로그 PR) |
| 도메인 | `runtime` | 앱 네임스페이스의 Deployment·ReplicaSet·Pod·이벤트, Pod 로그 SSE |
| 도메인 | `observe` | 지표·로그·트레이스 조회, 배포 전후 비교, Alertmanager 알림 수신·저장 |
| 도메인 | `provisioner` | 팀·앱 단위 도구 설정 대조와 적용 (Jenkins, Harbor, Keycloak, GitHub, Kubernetes, GitOps 저장소) |
| 공통 | `core/common-web` | API 공통 규약: problem+json(`ApiProblems`), 커서 목록(`CursorPage`, `Cursors`, `PageRequests`), 추적 ID(`TraceIds`) |
| 공통 | `core/common-<도구>` | 도구 API 클라이언트: http, openbao, github, harbor, keycloak, kubernetes, git, jenkins, argocd, prometheus, loki, tempo. 도메인 모듈을 모른다 |
| 시험 | `core/test-architecture` | 도메인 모듈 공통 ArchUnit 규칙 `HexagonalArchitectureRules` |

```mermaid
flowchart LR
    subgraph exec ["실행 모듈"]
        app["portal-app"]
    end
    subgraph biz ["도메인 모듈"]
        authz["authz"]
        delivery["delivery"]
        runtime["runtime"]
        observe["observe"]
        prov["provisioner"]
    end
    subgraph common ["core/common-*"]
        web["common-web"]
        http["common-http"]
        tools["common-jenkins / argocd / github / harbor / keycloak"]
        obs["common-prometheus / loki / tempo"]
        infra["common-openbao / kubernetes / git"]
    end
    app --> authz
    app --> delivery
    app --> runtime
    app --> observe
    app --> prov
    delivery -->|"AccessGuard"| authz
    runtime -->|"AccessGuard"| authz
    observe -->|"AccessGuard"| authz
    prov -->|"AccessGuard"| authz
    delivery --> tools
    observe --> obs
    prov --> tools
    prov --> infra
    runtime --> infra
    tools --> http
    obs --> http
    biz --> web
```

- 도메인 모듈끼리는 직접 의존하지 않는다. 예외는 공유 모듈 `authz` 다(정책 집행 지점).
- 한 모듈의 OutPort 를 다른 모듈의 InPort 로 잇는 일은 `portal-app` 의 `io.telos.portal.bridge` 가 한다.
  - `ProvisionerReconcilePreviewAdapter`: 팀 등록(delivery)이 프로비저너 대조 드라이런을 부른다.
  - `RuntimeQuotaAdapter`: 배포 전략 변경(delivery)의 블루그린 쿼터 경고가 runtime 모듈의 대상 클러스터 조회 클라이언트(`RuntimeClusters`)로 앱 네임스페이스 ResourceQuota·워크로드를 읽는다(ADR 0035, PD-D7). runtime 에 InPort 를 새로 두지 않고 조회 클라이언트만 빌린다. 런타임 조회가 꺼진 실행에는 빈이 없고 delivery 는 "확인 못함" 경고로 진행한다.
  - `RemoteProvisionerAdapter`: portal-api 가 클러스터 안 프로비저너(`portal-provisioner`)를 HTTP 로 부른다. provisioner 모듈의 대조 InPort 를 구현한다.

### 3.2 도메인 모듈 내부 (헥사고날)

```mermaid
flowchart LR
    subgraph adapter ["adapter"]
        inA["기능/restIn (Controller, Requests, Responses)"]
        outA["기능/기술Out (OutPort 구현)"]
        cfg["common/config, common/web, common/schedule"]
    end
    subgraph application ["application"]
        inP["port/inbound/기능 (InPort, Command, Query, Result)"]
        uc["service (UseCase)"]
        step["service/step, service/support"]
        outP["port/outbound/기능 (OutPort, 모델)"]
    end
    subgraph domain ["domain"]
        model["model (VO, 도메인 결과)"]
        ex["exception (sealed DomainException)"]
    end
    inA -->|"InPort 호출"| inP
    uc -->|"구현"| inP
    uc --> step
    uc --> outP
    outA -->|"구현"| outP
    application --> domain
    adapter --> domain
```

- 레이어 방향(adapter → application → domain), 이름(InPort, OutPort, UseCase), 포트 위치, 필드 주입 금지, 순환 금지는 ArchUnit 이 빌드에서 강제한다. 상세는 [CLAUDE.md](../../CLAUDE.md) §3·§3-1·§4.
- 컨트롤러는 InPort 를 `ObjectProvider` 로 받는다. 모듈이 꺼진 실행에서는 InPort 가 없어 503(`TOOLS_DISABLED`, `PROVISIONER_DISABLED`)으로 답한다.

### 3.3 모듈 활성 조건

같은 jar 가 프로필에 따라 다른 모듈 조합으로 뜬다. 조건은 모듈마다 메타 어노테이션 하나로 묶여 있다.

| 어노테이션 | 켜지는 조건 | 켜는 것 |
|---|---|---|
| `@AuthzPolicyEnabled` | `telos.portal.authz.policy-dir` 있음 | 정책 적재(30초마다), 판정, 감사, `X-Telos-Policy-Revision` 헤더. 사용자 API 컨트롤러(runtime, observe, provisioner 대조)와 `@DeliveryEnabled` 의 전제 |
| `@DeliveryEnabled` | `telos.portal.delivery.enabled=true` (`@AuthzPolicyEnabled` 필요) | delivery 컨트롤러, 배포 기록 조회(DB 만), 기록 보존 정리 |
| `@DeliveryPollEnabled` | `telos.portal.delivery.poll.enabled=true` | 도구 클라이언트와 도구를 부르는 유스케이스(앱 목록, 빌드, 이미지, 롤백, 저장소 연결, 테넌트), 주기 조회(기본 60초), `/hooks/delivery` 처리. 없으면 그 API 는 503 `TOOLS_DISABLED` |
| `@RuntimeEnabled` | `telos.portal.runtime.kubeconfig` 있음 | 런타임 조회 유스케이스, 대상 클러스터 어댑터. 없으면 runtime API 는 503 `TOOLS_DISABLED` |
| `@ObserveEnabled` | `telos.portal.observe.enabled=true` | 관측 컨트롤러, 알림 수신·저장·보존, 알림 목록(DB 만) |
| `@ObserveQueryEnabled` | 위 + `telos.portal.observe.prometheus-url` 있음 | 지표·로그·트레이스 조회 |
| `@ProvisionerEnabled` | `telos.provisioner.openbao-url` 있음 | 프로비저너 대조 |
| `@ProvisionerAdminApiEnabled` | 위 + `telos.provisioner.admin-api-enabled=true` | 관리 API `/internal/provisioner/**` |
| (`RemoteProvisionerAdapter`) | `telos.portal.provisioner.remote-url` 있음 | 원격 프로비저너 호출. 같은 실행에 `openbao-url` 이 함께 있으면 기동에서 멈춘다 |
| (BFF 체인) | `spring.security.oauth2.client.registration.keycloak.client-id` 있음 | 로그인, `/api/**` |

배포 워크로드별 조합은 [배포 대상 모듈](deployment.md#3-워크로드별-활성-모듈)에 있다.

### 3.4 보안 필터 체인

`portal-app/.../web/SecurityConfig.kt` 가 경로별로 체인을 나눈다. 앞 순서가 먼저 경로를 잡는다.

| 순서 | 체인 | 경로 | 인증 | 세션·CSRF |
|---|---|---|---|---|
| 0 | `hooksChain` | `/hooks/**` | 출처별 토큰(`HookTokenFilter`). 출처는 자기 경로만 | 없음 |
| 1 | `provisionerAdminChain` | `/internal/provisioner/**` | 로컬: 없음(127.0.0.1 바인딩). 클러스터: SA 토큰 TokenReview(`ProvisionerCallerFilter`, audience `telos-provisioner`, 허용 subject 목록) | 없음 |
| 2 | `bffChain` | 그 밖 | Keycloak OIDC. `/api/**` 는 로그인 필요(미인증 401, 리다이렉트 없음). `/login/**`, `/oauth2/**`, `/error`, `/healthz`, `/readyz` 는 열림. `/v3/api-docs`, `/swagger-ui` 는 로그인 필요(`portal-local` 에서만 켜짐). 나머지는 거부 | 세션 쿠키 + SPA CSRF(쿠키 `XSRF-TOKEN`, 헤더) |
| 3 | `denyAllChain` | 그 밖 (BFF 설정이 없는 실행) | 프로브만 열고 모두 거부 | 없음 |

### 3.5 요청 처리 순서

```mermaid
sequenceDiagram
    autonumber
    participant B as "Browser (portal-web)"
    participant F as "서블릿 필터"
    participant S as "보안 체인 (bffChain)"
    participant C as "Controller (restIn)"
    participant G as "AccessGuard (authz)"
    participant U as "UseCase"
    participant O as "OutPort 어댑터"
    participant T as "도구 API"
    participant D as "PostgreSQL"

    B->>F: "GET /api/teams/team-sample/apps/hello/..."
    Note over F: "PropagationHeaderFilter: traceparent, B3 제거"
    Note over F: "관측 필터: 서버 스팬 시작"
    Note over F: "TraceIdFilter: MDC traceId, X-Trace-Id"
    F->>S: "세션 확인, CSRF 확인(변경 요청)"
    alt "세션 없음"
        S-->>B: "401 problem+json UNAUTHENTICATED"
    end
    Note over S: "PolicyRevisionFilter: X-Telos-Policy-Revision"
    S->>C: "요청"
    C->>C: "경로 변수를 모듈 VO 로 검사 (TenantId, AppName ...)"
    C->>G: "require(user, action, trn)"
    G->>D: "감사 기록 audit_event"
    alt "다른 팀"
        G-->>B: "404 NOT_FOUND"
    else "자기 팀, 권한 없음"
        G-->>B: "403 ACCESS_DENIED"
    end
    C->>U: "InPort 호출 (Command, Query)"
    U->>O: "OutPort 호출"
    O->>T: "도구 API (역할 이름: ci-engine, gitops-cd ...)"
    T-->>O: "응답"
    O-->>U: "포트 모델"
    U-->>C: "Result, 도메인 결과"
    C-->>B: "200/201/202/204 + *Response"
```

- 경로의 환경(CLUSTER_ID, 예: `alpha-kr1`)은 설정 `telos.portal.environments` 대응표로 논리 환경(`alpha`)으로 바꾼 뒤 TRN 을 만든다. 대응표에 없으면 404 `ENVIRONMENT_NOT_FOUND` (ADR 0031).
- 도메인 예외는 모듈마다 하나인 `<모듈>ExceptionHandler` 가 problem+json 으로 바꾼다. 상세는 [API 공통 규약](../api/README.md#오류-본문).

### 3.6 로그인 (BFF)

```mermaid
sequenceDiagram
    autonumber
    participant B as "Browser"
    participant P as "portal-api"
    participant K as "Keycloak (sso)"
    participant D as "PostgreSQL (SPRING_SESSION)"

    B->>P: "GET /api/me"
    P-->>B: "401 UNAUTHENTICATED"
    Note over B: "FE 는 자동 이동하지 않고 로그인 버튼을 보인다"
    B->>P: "GET /oauth2/authorization/keycloak"
    P-->>B: "302 Keycloak (code + PKCE S256)"
    B->>K: "로그인"
    K-->>B: "302 /login/oauth2/code/keycloak?code=..."
    B->>P: "콜백"
    P->>K: "토큰 교환 (client_secret_basic)"
    K-->>P: "ID 토큰 (groups 클레임)"
    P->>D: "세션 저장"
    P-->>B: "302 / + Set-Cookie TELOS_SESSION (HttpOnly, Secure, Lax)"
    B->>P: "GET /api/me"
    P-->>B: "200 MeResponse + XSRF-TOKEN 쿠키"
    B->>P: "POST /logout (Accept: application/json, X-XSRF-TOKEN)"
    P-->>B: "200 {redirectUrl} (Keycloak 로그아웃)"
```

- 브라우저는 토큰을 갖지 않는다. 도구 계정·토큰도 브라우저에 내려가지 않는다.

### 3.7 외부 도구 연계

포털이 부르는 도구와 자격 증명 출처다. 포털 자기 자격 증명은 OpenBao `kv/platform/portal/*` 를 ESO(스토어 `openbao-portal`)가 `/secrets` 파일로 넣는다(파일 이름 = Spring 속성 이름). 프로비저너는 OpenBao 를 직접 읽는다.

```mermaid
flowchart LR
    subgraph api ["portal-api"]
        authz["authz"]
        delivery["delivery"]
        runtime["runtime"]
        observe["observe"]
        bridge["bridge/RemoteProvisionerAdapter"]
    end
    subgraph pv ["portal-provisioner"]
        prov["provisioner"]
    end
    KC["Keycloak (OIDC, client credentials)"]
    POL["/policy (인가 정책 ConfigMap)"]
    JK["Jenkins (ci-engine)"]
    AR["Argo CD (gitops-cd)"]
    HB["Harbor (container-registry)"]
    GH["GitHub App (source-control, 카탈로그 PR)"]
    K8S["대상 클러스터 API (조회 SA)"]
    PR["Prometheus"]
    LK["Loki"]
    TP["Tempo"]
    OB["OpenBao"]
    PG[("PostgreSQL")]
    api --> PG
    api -->|"로그인 (BFF)"| KC
    authz --> POL
    delivery --> JK
    delivery --> AR
    delivery --> HB
    delivery --> GH
    delivery -->|"도구 토큰"| KC
    runtime --> K8S
    observe --> PR
    observe --> LK
    observe --> TP
    bridge -->|"/internal/provisioner, SA 토큰"| prov
    prov --> OB
    prov --> JK
    prov --> HB
    prov --> KC
    prov --> GH
    prov --> K8S
```

| 모듈 | 도구 (역할) | 쓰임 | 자격 증명 |
|---|---|---|---|
| portal-app | Keycloak | BFF 로그인 (OIDC code + PKCE) | `platform/portal/oidc` (client secret) |
| authz | 정책 파일 `/policy` | 판정, 팀 구성원 조회 (정책의 팀 바인딩) | 없음 (ConfigMap `telos-portal-policy`) |
| delivery | Keycloak | Jenkins·Argo CD 호출용 client credentials 토큰 발급 | 아래 도구별 클라이언트 |
| delivery | Jenkins (`ci-engine`) | 빌드 목록·로그 조회, 빌드 실행·중지 | 읽기 `ci-engine/read`, 실행 `ci-engine/run` (Keycloak 클라이언트) |
| delivery | Argo CD (`gitops-cd`) | 동기화 상태, 리비전 | `gitops-cd/read` |
| delivery | Harbor (`container-registry`) | 이미지·서명 조회 | `container-registry/read` |
| delivery | GitHub App (`source-control`) | 롤백 커밋·PR, 저장소 연결, 팀 등록 카탈로그 PR | `source-control` (App ID, 개인키) |
| runtime | 대상 클러스터 API | Deployment·Pod·이벤트·로그 조회 | 조회 전용 kubeconfig `runtime-kubeconfig-<CLUSTER_ID>` |
| observe | Prometheus, Loki, Tempo | 지표, 로그, 트레이스 | 클러스터 안 주소 (인증 없음) |
| provisioner | OpenBao, Jenkins, Harbor, Keycloak, GitHub, Kubernetes, GitOps 저장소 | 도구 설정 대조·적용 | JWT 로그인(클러스터) 또는 AppRole(로컬) 뒤 `kv/platform/provisioner/<역할>` |

- 도구 API 모양은 실측 뒤 계약 시험(WireMock, fabric8 목 서버, 로컬 Git)으로 고정한다.
- 도구 오류 원문(응답 본문, 서드파티 예외 메시지)은 응답·로그 어디에도 싣지 않는다. 502 detail 은 역할 이름과 HTTP 상태뿐이다.

### 3.8 저장소 (PostgreSQL)

스키마는 `portal-app/src/main/resources/db/migration` 의 Flyway 가 만든다. 프로비저너 워크로드는 DB 를 쓰지 않는다(자동 설정 제외).

| 버전 | 테이블 | 쓰는 모듈 | 보존 |
|---|---|---|---|
| V1 | `SPRING_SESSION`, `SPRING_SESSION_ATTRIBUTES` | portal-app (세션) | 세션 만료 8시간 |
| V2 | `audit_event` (월 파티션, `occurred_at`) | authz (인가 판정 감사) | 기본 12개월 (`telos.portal.authz.audit-retention-months`) |
| V3·V4 | `delivery_record` (`deployed_at` 추가) | delivery (배포 기록) | 기본 12개월, 앱·환경마다 `DEPLOYED` 최근 10건은 남김 (`telos.portal.delivery.retention`) |
| V5 | `observe_alert` | observe (알림, fingerprint + startsAt 멱등 upsert) | 30일 |

### 3.9 백그라운드 작업

| 작업 | 클래스 | 주기 | 하는 일 |
|---|---|---|---|
| 정책 다시 읽기 | `authz/.../PolicyReloader.reload` | 30초 (`telos.portal.authz.reload-interval`) | `/policy` 를 읽어 바뀌면 교체. 틀린 정책은 거부하고 앞 revision 을 유지 |
| 감사 파티션 관리 | `PolicyReloader.maintainAudit` | 1일 (기동 직후 1회) | 이번 달·다음 달 파티션 생성, 보존 기간 지난 파티션 정리 |
| 배포 기록 조회 | `delivery/.../DeliveryPollScheduler` | 60초 (`telos.portal.delivery.poll.interval`), 앞 실행이 끝난 뒤 | 도구를 조회해 `delivery_record` 갱신. 이벤트 수신(`/hooks/delivery/*`)은 같은 갱신을 앞당긴다. 이어서 점진 → 롤링 전환 2단계를 확인해 쓴다(`ContinueStrategySwitchUseCase`, 앱마다 `values-strategy.yaml` 을 한 번 읽는다, ADR 0035) |
| 배포 기록 보존 | `DeliveryRetentionScheduler` | 1일 | 보존 기간 지난 기록 삭제 |
| 알림 보존 | `observe/.../AlertRetentionScheduler` | 1일 | 30일 지난 알림 삭제 |

포털 복제본이 여럿이면 각자 조회한다. 관찰이 멱등이고 저장이 낙관적 잠금이라 결과는 같다(호출 수만 는다).

## 4. 동작 흐름 (Flow)

엔드포인트별 시퀀스는 모듈 API 문서에 있다.

| 흐름 | 문서 |
|---|---|
| 신원·권한 조회, 인가 판정 | [authz](../api/authz.md) |
| 빌드 실행, 롤백, 저장소 연결, 팀 등록, 배포 기록 갱신 | [delivery](../api/delivery.md) |
| 런타임 조회, Pod 로그 SSE | [runtime](../api/runtime.md) |
| 지표·로그·트레이스, 배포 전후 비교 | [observe](../api/observe.md) |
| 앱·운영 대조, 원격 프로비저너 | [provisioner](../api/provisioner.md) |
| 도구 이벤트·알림 수신 | [hooks](../api/hooks.md) |

## 5. 예외·에러 처리 (Error Handling)

- 오류 본문은 모두 RFC 9457 `application/problem+json` 이다(ADR 0023). 도메인 모듈 처리기, `PortalProblemHandler`(MVC 표준 예외와 나머지), `ApiSecurityProblems`(보안 401·403), `PortalErrorController`(필터 예외, 방화벽 거부) 어디서 나든 같다.
- 오류 코드 → 상태 표는 [API 공통 규약](../api/README.md#오류-코드)에 있다.
- 대조는 단계(`StepRunner`)로 나뉜다. 한 단계가 실패하면 그 대상의 다음 단계를 건너뛰고, 이미 적용한 것은 되돌리지 않는다. 다른 대상은 계속한다.
- 5xx 의 detail 은 고정 문구이고 원문은 로그(ERROR)에만 남는다. 로그와 응답은 `traceId` 로 잇는다.

## 6. 운영 고려사항 (Operations)

| 항목 | 내용 |
|---|---|
| 프로브 | `/healthz`(liveness), `/readyz`(readiness, DB 포함). 상세 미노출. `/actuator` 는 막힌다 |
| 종료 | graceful shutdown, 단계 시한 20초. 로그 SSE 는 최대 15분이라 라우트 요청 시한은 20분 |
| 로그 | logstash JSON, MDC `traceId`. 메시지는 `키=값`. 비밀값·도구 원문 금지 |
| 트레이스·지표 | 배포 프로필에서 OTLP 내보내기. `http.server.requests` 히스토그램. 들어오는 전파 헤더는 가려 사용자가 트레이스 ID 를 정하지 못한다 |
| 자원 | portal-api, portal-provisioner 모두 요청 CPU 250m·메모리 768Mi, 한도 1536Mi (JVM `MaxRAMPercentage=75`) |
| 동시성 | 가상 스레드. 도구 호출을 병렬로 할 때는 도구별 동시 상한과 타임아웃을 둔다. 로그 스트림은 동시 상한을 넘으면 503 `TOOLS_BUSY` |
| 적용 배제 | 프로비저너 적용은 Lease `telos-provisioner-apply` 로 실행 사이에서도 한 번에 하나다. 겹치면 409 `RECONCILE_IN_PROGRESS` |
| 정책 반영 | 정책 ConfigMap 변경은 30초 안에 반영되고, 응답 헤더 `X-Telos-Policy-Revision` 이 바뀌면 FE 가 권한을 다시 받는다 |

## 7. 롤백·장애 대응 (Runbook)

| 증상 | 먼저 볼 것 | 조치 |
|---|---|---|
| 모든 `/api` 가 401 | Keycloak 접근, 세션 테이블, `TELOS_SESSION` 쿠키 Secure(HTTPS) | Keycloak·DB 복구 뒤 다시 로그인 |
| 특정 기능만 503 `TOOLS_DISABLED` | 해당 실행 프로필의 모듈 활성 조건(§3.3) | 프로필 값 보정 후 재배포 |
| 대조가 503 `PROVISIONER_UNAVAILABLE` | `portal-provisioner` readiness(OpenBao 로그인), SA 토큰 audience, TokenReview 권한 | 프로비저너 Pod 로그를 `traceId`·요청 ID 로 찾는다 |
| 대조가 409 `RECONCILE_IN_PROGRESS` | 응답 `holder`, Lease 보유자 | 보유 작업이 끝나길 기다린다. 죽은 보유자면 Lease 만료를 기다린다 |
| 502 `TOOL_API_FAILED` | detail 의 역할 이름과 HTTP 상태, 같은 `traceId` 의 ERROR 로그 | 해당 도구 상태 확인 |
| 권한이 이상하다 | 응답 `X-Telos-Policy-Revision`, `정책 적재 거부` 로그 | 정책 원본(`telos-gitops/iam/`) 수정 |
| 배포 직후 문제 | Argo CD 앱 `platform-portal-api-mgmt-kr1` 상태 (네임스페이스 `app-platform-portal-api`) | 포털 롤백 화면 또는 `telos-gitops-platform` 의 `values-image.yaml` 을 앞 digest 로 되돌리는 커밋. 상세는 [배포 대상 모듈](deployment.md#7-롤백-runbook) |

## 소스

- `settings.gradle.kts`, `*/build.gradle.kts`
- `portal-app/src/main/kotlin/io/telos/portal/web/SecurityConfig.kt`, `TraceIdFilter.kt`, `PropagationHeaderFilter.kt`, `HookTokenFilter.kt`, `ProvisionerCallerFilter.kt`
- `portal-app/src/main/kotlin/io/telos/portal/bridge/`
- `portal-app/src/main/resources/application*.yml`, `db/migration/`
- `*/src/main/kotlin/io/telos/portal/*/*Enabled.kt`
