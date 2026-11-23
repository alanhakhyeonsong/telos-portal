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
| `frontend/` (예정) | FE (React + TypeScript, Vite). API 계약(OpenAPI)에서 타입을 만든다. 5-5 에서 더한다 |
| `build-logic/` | 컨벤션 플러그인 `telos.kotlin-conventions`, `telos.spring-library-conventions`, `telos.architecture-conventions`, `telos.spring-app-conventions` |
| `gradle/libs.versions.toml` | 버전 카탈로그. 버전은 여기서만 정한다 |
| `provisioner/` | 업무 모듈. 헥사고날 레이어·이름 규칙을 ArchUnit 시험(`architecture/HexagonalArchitectureTest`)이 빌드에서 강제한다 |
| `portal-app/` | 실행 jar(`app.jar`). 업무 모듈을 조립한다 |
| `core/common-<도구>` | 도구 API 클라이언트(http, openbao, github, harbor, keycloak, kubernetes, git). 레이어 규칙 밖이고, 실측한 API 모양을 계약 시험(WireMock, fabric8 목 서버, 로컬 Git)으로 고정한다 |

- 모듈 이름(`provisioner`, `portal-app`)은 자리표시다. 이름은 따로 정한다.
- 업무 모듈 어댑터는 `adapter/<기능>/<기술>Out` 이고 `telos.provisioner.*` 설정이 있을 때만 켠다. 도구 자격 증명은 AppRole 로그인 뒤 OpenBao `kv/platform/provisioner/<역할>` 에서 읽는다.

## 파일 배치 규칙

| 종류 | 규칙 | 예 |
|---|---|---|
| 행위가 있는 타입 (포트 인터페이스, 유스케이스, 단계, 어댑터, 도구 클라이언트, 컨트롤러) | 파일 하나에 하나, 파일 이름 = 타입 이름 | `ReconcileTenantUseCase.kt`, `TargetClusterStep.kt`, `HarborClient.kt` |
| 포트·클라이언트가 주고받는 데이터 (DTO, 값, enum) | 같은 패키지에 역할별 파일 하나 `<역할>Models.kt`. 하나뿐이면 그 타입 이름 (ktlint `filename`) | `ContainerRegistryModels.kt`, `HarborModels.kt`, `MachineRole.kt` |
| 관리 API 요청·응답 | 컨트롤러 안에 중첩하지 않고 같은 패키지 `<기능>Responses.kt`. 도메인 모델을 그대로 내보내지 않는다 | `ReconcileResponses.kt` |
| 도메인 모델 | 같은 개념끼리 한 파일 (식별자, 원하는 상태, 대조 결과, 예외) | `Identifiers.kt`, `ReconcileReport.kt` |

## 명령

```bash
./gradlew build          # 컴파일, ktlint, 단위·ArchUnit 시험
./gradlew ktlintFormat   # 코드 스타일 맞추기
./gradlew :provisioner:liveTest   # 로컬 프로필 읽기 스모크 (@Tag("live"), port-forward·환경 변수가 필요하다)
```

- JDK 21, Gradle wrapper 9.9.1(배포판 SHA-256 고정), Spring Boot 4.1.2, Kotlin 2.3.21.
- 5-4 는 운영자 Mac 에서 로컬 실행한다. 실행 전 `telos-platform` 에서 `make provisioner-login` 으로 머신 신원을 준비한다(ADR 0022).
