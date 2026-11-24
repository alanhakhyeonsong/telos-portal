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
| `delivery/` | 업무 모듈. 배포 기록(커밋 하나가 환경에 닿기까지), 조회 API, 도구 주기 조회(Jenkins·Argo CD·GitOps 저장소). 이벤트 수신은 5-5 P4 에서 더한다 |
| `runtime/` | 업무 모듈. 앱 네임스페이스의 Deployment·ReplicaSet·Pod·이벤트와 Pod 로그(SSE). 대상 클러스터 조회 전용 SA 로 읽는다 |
| `core/test-architecture` | 업무 모듈 공통 ArchUnit 규칙 `HexagonalArchitectureRules` (시험 전용) |
| `portal-app/` | 실행 jar(`app.jar`). 업무 모듈을 조립한다 |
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
- 5-4 는 운영자 Mac 에서 로컬 실행한다. 실행 전 `telos-platform` 에서 `make provisioner-login` 으로 머신 신원을 준비한다(ADR 0022).
