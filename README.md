# telos-portal

Telos 포털 백엔드다. 사용자 단일 진입점(design.md §3.11)이 되고, 첫 업무 모듈은 5-4 프로비저너다(design.md §3.14.1, ADR 0018, ADR 0022).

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
| `build-logic/` | 컨벤션 플러그인 `telos.kotlin-conventions`, `telos.spring-library-conventions`, `telos.architecture-conventions`, `telos.spring-app-conventions` |
| `gradle/libs.versions.toml` | 버전 카탈로그. 버전은 여기서만 정한다 |
| `provisioner/` | 업무 모듈. 헥사고날 레이어·이름 규칙을 ArchUnit 시험(`architecture/HexagonalArchitectureTest`)이 빌드에서 강제한다 |
| `portal-app/` | 실행 jar(`app.jar`). 업무 모듈을 조립한다 |

- 모듈 이름(`provisioner`, `portal-app`)은 자리표시다. 이름은 따로 정한다.
- 도구 클라이언트 공통 모듈(`core/common-<도구>`)은 어댑터를 만들 때(5-4 P4) 더한다.

## 명령

```bash
./gradlew build          # 컴파일, ktlint, 단위·ArchUnit 시험
./gradlew ktlintFormat   # 코드 스타일 맞추기
```

- JDK 21, Gradle wrapper 9.9.1(배포판 SHA-256 고정), Spring Boot 4.1.2, Kotlin 2.3.21.
- 5-4 는 운영자 Mac 에서 로컬 실행한다. 실행 전 `telos-platform` 에서 `make provisioner-login` 으로 머신 신원을 준비한다(ADR 0022).
