# telos-portal

Telos 포털 저장소다(BE·FE 모노레포, ADR 0018). 사용자 단일 진입점(design.md §3.11)이 되고, 첫 업무 모듈은 5-4 프로비저너다(design.md §3.14.1, ADR 0018, ADR 0022).

## 구조

```mermaid
flowchart LR
    subgraph app ["portal-app (배포 모듈, 이름 자리표시)"]
        main["PortalApplication"]
    end
    subgraph prov ["provisioner (업무 모듈, 이름 자리표시)"]
        adapter["adapter (기술In, 기술Out)"]
        application["application (InPort, OutPort, UseCase)"]
        domain["domain (모델, 예외)"]
    end
    main --> adapter
    adapter --> application
    application --> domain
    adapter --> domain
```

| 경로 | 내용 |
|---|---|
| `frontend/` | FE (React + TypeScript, Vite, React Router, TanStack Query, Radix). API 타입은 BE OpenAPI 문서에서 만든다. 명령은 CLAUDE.md §6·§7 |
| `build-logic/` | 컨벤션 플러그인 `telos.kotlin-conventions`, `telos.spring-library-conventions`, `telos.architecture-conventions`, `telos.spring-app-conventions` |
| `gradle/libs.versions.toml` | 버전 카탈로그. 버전은 여기서만 정한다 |
| `provisioner/` | 업무 모듈. 헥사고날 레이어·이름 규칙을 공통 ArchUnit 규칙(`core/test-architecture`)이 빌드에서 강제한다 |
| `authz/` | 업무 모듈. 로그인 신원 해석(`/api/me`), 인가 판정과 감사 기록, 다른 모듈 API 가 쓰는 정책 집행 지점(`AccessGuard`) |
| `delivery/` | 업무 모듈. 배포 기록(커밋 하나가 환경에 닿기까지)과 도구 주기 조회·이벤트 수신, 앱 목록·빌드·이미지·롤백·저장소 연결·테넌트 목록·팀 등록(플랫폼 카탈로그 PR, ADR 0032) API |
| `runtime/` | 업무 모듈. 앱 네임스페이스의 Deployment·ReplicaSet·Pod·이벤트와 Pod 로그(SSE). 대상 클러스터 조회 전용 SA 로 읽는다 |
| `core/test-architecture` | 업무 모듈 공통 ArchUnit 규칙 `HexagonalArchitectureRules` (시험 전용) |
| `portal-app/` | 실행 jar(`app.jar`). 업무 모듈을 조립하고 보안 체인(BFF), 프로브(`/healthz`·`/readyz`), 사설 CA 신뢰(`ExtraTrust`)를 둔다 |
| `core/common-<도구>` | 도구 API 클라이언트(http, openbao, github, harbor, keycloak, kubernetes, git, jenkins, argocd). 레이어 규칙 밖이고, 실측한 API 모양을 계약 시험(WireMock, fabric8 목 서버, 로컬 Git)으로 고정한다 |

- 모듈 이름(`provisioner`, `portal-app`)은 자리표시다. 이름은 따로 정한다.
- 업무 모듈 어댑터는 `adapter/<기능>/<기술>Out` 이고 `telos.provisioner.*` 설정이 있을 때만 켠다. 도구 자격 증명은 AppRole 로그인 뒤 OpenBao `kv/platform/provisioner/<역할>` 에서 읽는다.

## 패키지·파일 규칙

패키지 구조(`port/<방향>/<기능>`, `service/step`·`support`)와 파일 배치 규칙은 [CLAUDE.md](CLAUDE.md) §3·§4 에 둔다. 사람과 AI 도구가 같은 규칙을 쓴다. ArchUnit 시험이 일부를 빌드에서 강제한다.

## 명령

```bash
./gradlew build          # 컴파일, ktlint, 단위·ArchUnit 시험
./gradlew ktlintFormat   # 코드 스타일 맞추기
./gradlew :provisioner:liveTest   # 로컬 프로필 읽기 스모크 (@Tag("live"), port-forward·환경 변수가 필요하다)
```

- JDK 25, Gradle wrapper 9.9.1(배포판 SHA-256 고정), Spring Boot 4.1.2(MVC + 가상 스레드), Kotlin 2.3.21.
- FE 는 `frontend/` 에서 `npm ci` 뒤 `npm run check`(eslint, tsc, vitest, vite build), `npm run e2e`(Playwright 역할별 화면 시험).
- 프로비저너 대조(`make provision`)는 운영자 Mac 에서 로컬 실행한다. 실행 전 `telos-platform` 에서 `make provisioner-login` 으로 머신 신원을 준비한다(ADR 0022).
- 포털 로컬 개발은 `telos-platform` 의 `make portal-dev`(BE 만), `make portal-dev WEB=true`(FE 함께), `PROVISIONER=true`(대조 실행) 다.

## 배포

포털은 Management 클러스터에 플랫폼 테넌트 앱 `portal-api`·`portal-web` 으로 배포된다(5-5 P7). 이미지는 둘이다.

| 이미지 | Dockerfile | Jenkins Job | 프로필·설정 |
|---|---|---|---|
| `portal-api` | `portal-app/Dockerfile` (Temurin 25 JRE, 비루트 10001) | `platform/portal-api` (`portal-app/Jenkinsfile`, 시험 DB 는 PostgreSQL 사이드카, 빌드 메모리 6Gi) | `portal-mgmt` (`application-portal-mgmt.yml`) |
| `portal-web` | `frontend/Dockerfile` (nginx-unprivileged 1.30, 비루트 101) | `platform/portal-web` (`frontend/Jenkinsfile`) | `frontend/nginx/nginx.conf` (SPA, CSP, 캐시) |

- 흐름: main push → Jenkins Job 실행(포털 빌드 화면 또는 Jenkins) → 서명·SBOM → `telos-gitops-platform` 의 `apps/<app>/envs/mgmt/values-image.yaml` 커밋 → Argo CD 배포.
- 앱 values 는 `telos-gitops-platform`, 실행 바탕(네임스페이스, 인가 정책 ConfigMap, 비밀값 스토어, 서명 검증)은 `telos-gitops/clusters/mgmt/portal` 이다. 상세는 `telos-platform/docs/design.md` §3.11.5.
