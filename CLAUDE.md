# CLAUDE.md: telos-portal 작업 규칙

Telos 포털 저장소다(BE·FE 모노레포, ADR 0018). 첫 업무 모듈은 5-4 프로비저너이고, 5-5 에서 포털 MVP(FE 포함)를 더한다. 작업 공간 규칙(`../CLAUDE.md`)을 먼저 따르고, 이 파일은 이 저장소에만 해당하는 규칙을 둔다.

## 1. 바꾸기 전에 알아야 할 것

- 설계 원본은 `telos-platform/docs/design.md` §3.11(포털), §3.13(인가), §3.14.1(프로비저너)과 ADR 0018·0022 다. 결정이 바뀌면 코드보다 설계서를 먼저 고친다.
- 포털은 **배포 경로 밖**에 있다. 포털이 멈춰도 커밋 → 빌드 → GitOps → 동기화는 돌아야 한다. 포털 API 는 대상 클러스터에 쓰지 않는다. 쓰기는 Jenkins Job 실행, GitOps 커밋·PR 로만 한다.
- 프로비저너만 예외로 도구 설정을 쓴다. 쓸 수 있는 범위는 머신 신원 권한과 ValidatingAdmissionPolicy `telos-provisioner-scope` 가 정한다. 새 오브젝트 종류를 쓰려면 `telos-platform` 의 `provisioner_kubernetes_identity` 역할과 `scripts/verify-provisioner-identity.sh` 를 같이 고친다.
- BE 와 FE 는 **별도 이미지**로 배포한다(2026-11-23 결정).
- 모듈 이름 `provisioner`, `portal-app` 은 자리표시다. 이름을 바꾸는 것은 사용자가 정한다.

## 2. 구조

```text
telos-portal/
├── build-logic/            # 컨벤션 플러그인 (kotlin, spring-library, architecture, spring-app)
├── gradle/libs.versions.toml  # 버전은 여기서만 정한다
├── core/common-<도구>/      # 도구 API 클라이언트. 업무 모듈을 모른다
├── core/test-architecture/ # 업무 모듈 공통 ArchUnit 규칙 (시험 전용)
├── provisioner/            # 업무 모듈: 팀·앱 단위 도구 설정 대조 (5-4)
├── authz/                  # 업무 모듈: 로그인 신원 해석(/api/me)과 인가 (5-5)
├── delivery/ runtime/ catalog/  # (5-5, 첫 코드가 들어갈 때 만든다) 배포 기록·빌드·롤백, 런타임 조회, 앱·저장소 연결
├── portal-app/             # 실행 jar. 업무 모듈을 조립한다
└── frontend/               # (5-5) React + TypeScript, Vite
```

## 3. 패키지 규칙 (업무 모듈)

```text
io.telos.portal.<모듈>/
├── adapter/
│   ├── <기능>/<기술>In/     # 들어오는 어댑터 (예: reconcile/restIn)
│   ├── <기능>/<기술>Out/    # 나가는 어댑터 (예: registry/harborOut)
│   └── common/config/      # 빈 조립, 설정 프로퍼티
├── application/
│   ├── port/inbound/<기능>/   # *InPort
│   ├── port/outbound/<기능>/  # *OutPort 와 그 포트가 주고받는 모델
│   └── service/
│       ├── *UseCase           # 공개 최상위 클래스는 UseCase 만
│       ├── step/              # 대조 단계 *Step, 단계 실행 보조
│       └── support/           # 단계가 함께 쓰는 보조 (매니페스트, 설정 값)
└── domain/
    ├── model/
    └── exception/          # DomainException 상속
```

- `<기능>` 이름은 나가는 어댑터와 포트가 같게 둔다 (`adapter/registry/harborOut` ↔ `port/outbound/registry`). 기능은 역할(capability) 이름이고 도구 이름이 아니다(ADR 0009).
- 포트 패키지 바로 아래(`port.inbound`, `port.outbound`)에 클래스를 두지 않는다. 다른 기능의 모델이 필요하면 그 기능 패키지에서 import 한다.
- 새 기능을 더할 때는 포트, 모델, 어댑터를 같은 기능 이름으로 함께 만든다.
- `core/common-<도구>` 는 `io.telos.portal.common.<도구>` 다. 업무 모듈의 포트·도메인을 참조하지 않는다. 업무 모듈 어댑터가 이 클라이언트를 감싼다.
- 아래는 공통 규칙 `core/test-architecture` 의 `HexagonalArchitectureRules` 가 빌드에서 강제한다. 업무 모듈은 시험 하나(`architecture/ArchitectureTest`)에서 이 클래스를 상속하고 기본 패키지만 넘긴다. 빈 업무 모듈은 만들지 않는다(클래스가 없으면 규칙이 아무것도 검사하지 못한다).
  - 레이어 방향은 adapter → application → domain 이다.
  - 이름 규칙은 InPort, OutPort, UseCase 다.
  - 포트는 기능 하위 패키지에 둔다.
  - 단계는 `service.step` 에 둔다.
  - domain 은 Spring 과 JPA 를 모른다. application 은 스테레오타입(`@Service`, `@Component`)만 쓴다.
  - 패키지 사이에 순환이 없다.

## 3-1. 의존성 주입

- 유스케이스는 `application/service` 의 `*UseCase` 로 두고 `@Service` 를 단다. InPort 를 구현한다.
- 나가는 어댑터(OutPort 구현)는 `adapter/<기능>/<기술>Out` 에 두고 `@Component` 를 단다.
- 유스케이스가 쓰는 협력 객체(`service/step`, `service/support`)도 `@Component` 로 등록한다.
- 쓰는 쪽은 생성자에서 **포트 인터페이스**로 받는다. 컨트롤러는 InPort, 유스케이스·단계·어댑터는 OutPort 다. 필드 주입(`@Autowired` 필드)은 쓰지 않는다.
- 유스케이스와 OutPort 구현 클래스를 직접 만들거나 구현 타입으로 주입받지 않는다. 수동 `@Bean` 조립도 같다. 구현 타입으로 묶으면 포트 경계가 컨테이너에서 무너진다.
- 설정 클래스(`adapter/common/config`)의 `@Bean` 은 도구 클라이언트, 설정 값, 그 밖의 인프라 객체만 만든다.
  - 도구 클라이언트는 기동 때 OpenBao 에서 자격 증명을 읽어야 해서 여기서 만든다.
  - 같은 타입 여러 개는 감싸는 클래스로 둔다. 예: `ClusterClients`. `Map` 을 빈으로 두면 Spring 이 같은 타입 빈을 이름 맵으로 모아 주입한다.
- 조건부로 켜는 모듈은 메타 어노테이션 하나로 조건을 묶는다. 예: `@ProvisionerEnabled`, `@AuthzPolicyEnabled`.
- 생성자 기본값은 시험용 값(`Clock` 등)에만 쓴다. `String` 같은 흔한 타입에는 기본값을 두지 않고 상수로 둔다.
- 아래는 공통 ArchUnit 규칙이 강제한다.
  - UseCase 는 `@Service` 이고 InPort 를 구현한다.
  - OutPort 구현은 adapter 에 있고 `@Component` 계열이다.
  - UseCase·OutPort 구현 클래스에 직접 의존하지 않는다.
  - 필드 주입이 없다.

## 4. 파일 배치 규칙

| 종류 | 규칙 | 예 |
|---|---|---|
| 행위가 있는 타입 (포트, 유스케이스, 단계, 어댑터, 도구 클라이언트, 컨트롤러) | 파일 하나에 하나, 파일 이름 = 타입 이름 | `ReconcileTenantUseCase.kt`, `TargetClusterStep.kt`, `HarborClient.kt` |
| 포트·클라이언트가 주고받는 데이터 (DTO, 값, enum) | 같은 패키지에 역할별 파일 하나 `<역할>Models.kt`. 하나뿐이면 그 타입 이름 (ktlint `filename`) | `ContainerRegistryModels.kt`, `HarborModels.kt`, `MachineRole.kt` |
| 관리 API 요청·응답 | 컨트롤러 안에 중첩하지 않고 같은 패키지 `<기능>Responses.kt`(`Requests.kt`). 도메인 모델을 그대로 내보내지 않는다 | `ReconcileResponses.kt` |
| 도메인 모델 | 같은 개념끼리 한 파일 (식별자, 원하는 상태, 대조 결과, 예외) | `Identifiers.kt`, `ReconcileReport.kt` |

## 5. 코드 규칙

- **비밀값**
  - 비밀값(키, 토큰, 비밀번호)을 담는 타입은 `data class` 로 만들지 않는다. `toString` 에 값이 나오면 안 된다. 예: `SshKeyPair`, `RobotCredential`.
  - 비밀값은 로그, 예외 메시지, 대조 결과에 넣지 않는다.
  - 도구 자격 증명은 AppRole 로그인 뒤 OpenBao `kv/platform/provisioner/<역할>` 에서 읽는다. 설정 파일이나 환경 변수에 넣지 않는다.
- **외부 입력**
  - 외부 입력(테넌트 ID, 앱 이름, `source.repo`)은 허용 목록 정규식으로 검사한 뒤에만 쓴다.
  - 생성하는 문자열(JCasC 조각, 매니페스트)에 입력을 그대로 이어 붙이지 않는다.
- **대조와 적용**
  - 대조는 멱등이어야 한다. 두 번째 실행의 변경은 0이다.
  - 기본은 드라이런이다. 드라이런은 실제 상태를 바꾸지 않는다. 새 네임스페이스 안 오브젝트는 서버 dry-run 대신 "생성 예정"으로 보고한다.
  - 지우는 대조(삭제)는 아직 하지 않는다. 지우는 일은 운영자가 정한다.
- **Kubernetes 적용**
  - Kubernetes 적용은 server-side apply 다.
  - 공유 오브젝트의 일부만 소유하면(예: Gateway 리스너) 소유 단위마다 필드 관리자를 나눈다 (`owner` → `telos-provisioner-<owner>`). 하나의 관리자로 여러 항목을 따로 적용하면 앞의 것이 지워진다(lessons-log 2026-11-23).
- **Jenkins JCasC 조각**
  - JCasC 는 `${...}` 를 치환한다. 조각에 `$` 를 쓰지 않는다. 생성 코드가 검사한다.
- **도구 API 계약**
  - 도구 API 모양은 실측한 뒤 계약 시험으로 고정한다 (WireMock, fabric8 목 서버, 로컬 Git). 문서만 보고 응답 모양을 가정하지 않는다.
- **오류**
  - 실패는 `ProvisionerErrorCode` 로 매핑한다. 예외를 삼키지 않는다.
  - 한 단계가 실패하면 그 대상(테넌트·앱)의 다음 단계는 건너뛰고, 이미 적용한 것은 되돌리지 않는다(`StepRunner`). 다른 대상은 계속 대조한다.

## 6. FE (5-5, `frontend/`)

- React + TypeScript, Vite.
- API 타입은 BE OpenAPI 계약에서 생성한다. 손으로 같은 타입을 다시 쓰지 않는다.
- 메뉴·버튼 노출은 `GET /me/permissions` 결과로 계산한다. **숨김은 보안 통제가 아니다.** 인가는 BE 가 매 요청에서 다시 평가한다(design.md §3.13.4·§3.13.5).
- 브라우저는 토큰을 갖지 않는다. `portal-api` 가 BFF 로 OIDC 로그인을 맡고 HttpOnly 세션 쿠키만 준다. 상태를 바꾸는 요청에는 CSRF 토큰을 붙인다. 도구 계정·토큰도 브라우저에 내려보내지 않는다(design.md §3.11.5).
- BE·FE 는 배포 단위가 따로다. FE 가 쓰는 API 를 BE 가 먼저 깨지 않는다(추가는 자유, 제거·의미 변경은 FE 가 옮긴 뒤).
- 다른 팀 리소스는 404, 자기 팀 리소스에서 권한이 없으면 403 이다. 화면은 둘을 다르게 다룬다(design.md §3.13.5).
- 실행 모듈 프로필: `local` 은 프로비저너만(DB·세션 자동 설정 끔, 관리 API 외 거부), `portal-local` 은 BFF 로컬 개발. 포털 DB 스키마는 `portal-app` 의 Flyway(`db/migration`)가 소유한다.

## 7. 명령과 확인

```bash
./gradlew build                    # 컴파일, ktlint, 단위·계약·ArchUnit 시험, portal-app 통합 시험(Testcontainers: Docker 가 떠 있어야 한다)
./gradlew ktlintFormat             # 코드 스타일 맞추기
./gradlew :provisioner:liveTest    # 로컬 프로필 읽기 스모크 (@Tag("live"))

# 대조 단계·어댑터를 바꿨으면 실제 환경에서 확인한다 (telos-platform 에서)
cd ../telos-platform && source profiles/local/env.sh
make provisioner-login             # 머신 신원 준비
make provision                     # 드라이런 (기본)
make provision DRY_RUN=false       # 적용
make verify-provisioner            # 등록, 멱등, 빌드·배포, 테넌트 간 거부
make portal-dev                    # BFF 로컬 개발 실행 (127.0.0.1:18080, 프로필 portal-local, Ctrl-C 로 끝낸다)
```

- 단계·어댑터를 바꾼 뒤에는 드라이런 결과를 먼저 보고, 적용 뒤 두 번째 실행 변경 0을 확인한다.
- 클러스터 명령은 `--context telos-local-<id>` 를 명시한다. `kubectl config use-context` 를 쓰지 않는다.
- JDK 25(Gradle 툴체인, 로컬은 macOS `java_home -v 25` 로 찾는다), Gradle wrapper(배포판 SHA-256 고정), Spring Boot 4.1, Kotlin 2.3. 버전은 `gradle/libs.versions.toml` 에서만 바꾼다.
- 웹 스택은 Spring MVC + 가상 스레드(`spring.threads.virtual.enabled`)다. 도구 호출을 병렬로 할 때는 도구별 동시 상한과 타임아웃을 둔다. WebFlux 로 바꾸지 않는다(design.md §3.11.5, 5-5 결정).

## 8. 문서와 Git

- 한국어로 쓴다. 본문과 주석에 em-dash 를 쓰지 않는다. KDoc 에 왜 이렇게 했는지(설계서 절, ADR 번호)를 남긴다.
- 커밋과 push 는 사용자가 요청할 때만 한다. 커밋 전에 `git config --show-origin user.email` 로 작성자를 확인하고, 회사 메일이면 커밋하지 않는다.
- 커밋 메시지는 한국어, `<type>: <요약>` 형식이다 (예: `feat: ...`, `refactor: ...`). 기능 변경과 구조 변경(리팩터링)은 커밋을 나눈다.
