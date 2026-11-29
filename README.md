# telos-portal

Telos 포털 저장소다. Telos 사용자의 **단일 진입점**으로, 개발자는 이 포털 하나에서 팀·앱 등록, 빌드 실행과 이력, 배포 상태와 롤백, 실행 중인 Pod·로그, 지표·트레이스·알림을 다룬다. 개발자에게 Jenkins, Argo CD 같은 OSS 도구 계정을 따로 나눠 주지 않고, 포털이 Keycloak 로그인과 Telos 정책으로 권한을 판정한 뒤 도구를 대신 부른다.

> Telos 는 개인 기술 검증을 위한 멀티 클러스터 GitOps 배포 플랫폼이다. 설계 원본은 [`telos-platform`](https://github.com/alanhakhyeonsong/telos-platform) 의 설계서 §3.11 과 [ADR 0018](https://github.com/alanhakhyeonsong/telos-platform/blob/main/docs/adr/0018-portal-stack-and-scm-ports.md) 이다.

BE·FE 모노레포다. BE 는 도메인 모듈 다섯 개(provisioner, authz, delivery, runtime, observe)를 실행 모듈 `portal-app` 이 조립하고(Kotlin, Spring Boot, 헥사고날 Port & Adapter), FE 는 `frontend/` 다(React, TypeScript). Management 클러스터에 배포되고, nhncloud 프로필 주소는 `https://portal.telos-srep.cloud` 다.

## 문서

| 문서 | 내용 |
|---|---|
| [docs/architecture/backend.md](docs/architecture/backend.md) | Portal BE 아키텍처: 모듈, 헥사고날 레이어, 모듈 활성 조건, 보안 체인, 요청 처리·로그인 시퀀스, 도구 연계, DB, 백그라운드 작업 |
| [docs/architecture/deployment.md](docs/architecture/deployment.md) | 배포 대상 모듈: 이미지 둘, 워크로드 셋(portal-api, portal-provisioner, portal-web), 워크로드별 활성 모듈, 프로필, 롤백 |
| [docs/api/README.md](docs/api/README.md) | API 공통 규약(인증, CSRF, 인가, 목록, SSE, problem+json)과 오류 코드, 엔드포인트 목록 |
| `docs/api/<모듈>.md` | 모듈별 API 명세(요청·응답·오류·시퀀스): [authz](docs/api/authz.md), [delivery](docs/api/delivery.md), [runtime](docs/api/runtime.md), [observe](docs/api/observe.md), [provisioner](docs/api/provisioner.md), [hooks](docs/api/hooks.md) |
| [CLAUDE.md](CLAUDE.md) | 코드 규칙(패키지, 파일 배치, 의존성 주입, API 응답 규칙, 시험 지침). 사람과 AI 도구가 같은 규칙을 쓴다 |

설계 결정의 원본은 `telos-platform/docs/design.md` 와 ADR 이다. 이 저장소의 문서는 그 결정이 코드에 어떻게 놓였는지를 적는다.

## 구조

```mermaid
flowchart LR
    subgraph app ["portal-app (실행 모듈)"]
        main["PortalApplication, 보안 체인, bridge"]
    end
    subgraph biz ["도메인 모듈"]
        authz["authz"]
        delivery["delivery"]
        runtime["runtime"]
        observe["observe"]
        prov["provisioner"]
    end
    subgraph core ["core"]
        web["common-web"]
        tools["common-도구 클라이언트"]
    end
    main --> biz
    delivery -->|"AccessGuard"| authz
    runtime -->|"AccessGuard"| authz
    observe -->|"AccessGuard"| authz
    prov -->|"AccessGuard"| authz
    biz --> web
    biz --> tools
```

| 경로 | 내용 |
|---|---|
| `portal-app/` | 실행 jar(`app.jar`, 이미지 `portal-api`). 도메인 모듈 조립, 보안 체인(BFF), 오류 본문, 추적 ID, 프로브(`/healthz`·`/readyz`), 사설 CA 신뢰(`ExtraTrust`), 모듈 사이 브리지(`bridge/`), Flyway(`db/migration`) |
| `authz/` | 도메인 모듈. 로그인 신원 해석(`/api/me`), 권한 조회, 팀 구성원, 인가 판정과 감사 기록, 다른 모듈 API 가 쓰는 정책 집행 지점(`AccessGuard`) |
| `delivery/` | 도메인 모듈. 앱 목록, 빌드, 이미지, 배포 기록(주기 조회·이벤트 수신), 롤백, 저장소 연결, 테넌트 목록, 팀 등록(플랫폼 카탈로그 PR, ADR 0032) |
| `runtime/` | 도메인 모듈. 앱 네임스페이스의 Deployment·ReplicaSet·Pod·이벤트와 Pod 로그(SSE). 대상 클러스터 조회 전용 SA 로 읽는다 |
| `observe/` | 도메인 모듈. 지표·로그·트레이스 조회, 배포 전후 비교, Alertmanager 알림 수신·저장 |
| `provisioner/` | 도메인 모듈. 팀·앱 단위 도구 설정 대조와 적용. 배포에서는 같은 이미지의 별도 워크로드 `portal-provisioner` 로 돈다 |
| `core/common-web` | API 공통 규약: problem+json(`ApiProblems`), 커서 목록(`CursorPage`), 추적 ID(`TraceIds`) |
| `core/common-<도구>` | 도구 API 클라이언트(http, openbao, github, harbor, keycloak, kubernetes, git, jenkins, argocd, prometheus, loki, tempo). 레이어 규칙 밖이고, 실측한 API 모양을 계약 시험(WireMock, fabric8 목 서버, 로컬 Git)으로 고정한다 |
| `core/test-architecture` | 도메인 모듈 공통 ArchUnit 규칙 `HexagonalArchitectureRules` (시험 전용) |
| `build-logic/` | 컨벤션 플러그인 `telos.kotlin-conventions`, `telos.spring-library-conventions`, `telos.architecture-conventions`, `telos.spring-app-conventions` |
| `gradle/libs.versions.toml` | 버전 카탈로그. 버전은 여기서만 정한다 |
| `frontend/` | FE (React + TypeScript, Vite, React Router, TanStack Query, Radix). API 타입은 BE OpenAPI 문서에서 만든다 |
| `http/` | 손으로 API 를 부르는 IntelliJ HTTP Client 파일. 세션 쿠키·CSRF 값은 `http/http-client.private.env.json`(git 제외) |
| `docs/` | 아키텍처·배포·API 문서 (위 표) |

- 모듈 이름(`provisioner`, `portal-app` 등)은 확정 전 자리표시라 바뀔 수 있다.
- 도메인 모듈은 설정이 있을 때만 켜진다(`@DeliveryEnabled`, `@ProvisionerEnabled` 등). 같은 jar 가 프로필에 따라 다른 조합으로 뜬다. 조건 표는 [backend.md §3.3](docs/architecture/backend.md#33-모듈-활성-조건).
- 포털 자기 자격 증명은 OpenBao `kv/platform/portal/*` 가 `/secrets` 파일로 들어온다. 프로비저너 도구 자격 증명은 머신 신원 로그인 뒤 OpenBao `kv/platform/provisioner/<역할>` 에서 읽는다.

## 패키지·파일 규칙

패키지 구조(`port/<방향>/<기능>`, `service/step`·`support`)와 파일 배치 규칙은 [CLAUDE.md](CLAUDE.md) §3·§4 에 둔다. ArchUnit 시험이 일부를 빌드에서 강제한다.

## 명령

```bash
./gradlew build          # 컴파일, ktlint, 단위·계약·ArchUnit 시험, portal-app 통합 시험(Testcontainers: Docker 필요)
./gradlew ktlintFormat   # 코드 스타일 맞추기
./gradlew :provisioner:liveTest   # 프로필 읽기 스모크 (@Tag("live"), port-forward·환경 변수가 필요하다)
```

- JDK 25, Gradle wrapper 9.9.1(배포판 SHA-256 고정), Spring Boot 4.1.2(MVC + 가상 스레드), Kotlin 2.3.21.
- FE 는 `frontend/` 에서 `npm ci` 뒤 `npm run check`(eslint, tsc, vitest, vite build), `npm run e2e`(Playwright 역할별 화면 시험).
- 프로비저너 대조(`make provision`)와 포털 로컬 개발(`make portal-dev`, `WEB=true`, `PROVISIONER=true`)은 `telos-platform` 에서 프로필 env 를 읽은 뒤 실행한다. 시험·실측 대상 프로필은 `nhncloud` 다.
- API 를 바꾸면 `./gradlew :portal-app:test --tests '*OpenApiDocTest'` → `frontend/` 에서 `npm run api:sync` → `docs/api/` 모듈 문서를 함께 고친다.

## 배포

포털은 Management 클러스터에 플랫폼 테넌트 `platform` 의 앱으로 배포된다. 사용자 앱과 같은 파이프라인·GitOps 경로를 쓴다. 이미지는 둘, 워크로드는 셋이다. 상세는 [docs/architecture/deployment.md](docs/architecture/deployment.md).

| 플랫폼 앱 | 이미지 (Dockerfile) | Jenkins Job | 실행 프로필 (nhncloud) |
|---|---|---|---|
| `portal-api` | `portal-api` (`portal-app/Dockerfile`, Temurin 25 JRE, 비루트 10001) | `platform/portal-api` (`portal-app/Jenkinsfile`, 시험 DB 는 PostgreSQL 사이드카, 빌드 메모리 6Gi) | `portal-mgmt-kr1` (그룹 `portal-deploy`) |
| `portal-provisioner` | `portal-api` 와 같은 digest (`alsoPublish`) | 없음 (`platform/portal-api` 가 함께 게시) | `provisioner-deploy-mgmt-kr1` |
| `portal-web` | `portal-web` (`frontend/Dockerfile`, nginx-unprivileged 1.30, 비루트 101) | `platform/portal-web` (`frontend/Jenkinsfile`) | 없음 (`frontend/nginx/nginx.conf`: SPA, CSP, 캐시) |

- 흐름: main push → Jenkins Job 실행(포털 빌드 화면 또는 Jenkins, 자동 빌드 없음) → 서명·SBOM → `telos-gitops-platform` 의 `apps/<app>/envs/<CLUSTER_ID>/values-image.yaml` 커밋 → Argo CD 배포.
- 앱 values 는 `telos-gitops-platform`, 실행 바탕(네임스페이스, 인가 정책 ConfigMap, 비밀값 스토어, 서명 검증)은 `telos-gitops/clusters/mgmt/portal` 이다. 설계는 `telos-platform/docs/design.md` §3.11.5.

## 라이선스

[Apache License 2.0](LICENSE). Copyright 2026 HakHyeon Song.
