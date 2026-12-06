# CLAUDE.md: telos-portal 작업 규칙

Telos 포털 저장소다(BE·FE 모노레포, ADR 0018). 첫 도메인 모듈은 5-4 프로비저너이고, 5-5 에서 포털 MVP(FE 포함)를 더했다. 포털은 Management 클러스터에 `https://portal.<도메인>`(로컬 `portal.telos.internal`)으로 배포된다(5-5 P7). 작업 공간 규칙(`../CLAUDE.md`)을 먼저 따르고, 이 파일은 이 저장소에만 해당하는 규칙을 둔다. 구조·배포·API 의 설명은 `docs/`(§9)에 있다: 아키텍처 `docs/architecture/backend.md`, 배포 대상 모듈 `docs/architecture/deployment.md`, API 명세 `docs/api/`.

## 1. 바꾸기 전에 알아야 할 것

- 설계 원본은 `telos-platform/docs/design.md` §3.11(포털), §3.13(인가), §3.14.1(프로비저너)과 ADR 0018·0022 다. 결정이 바뀌면 코드보다 설계서를 먼저 고친다.
- 포털은 **배포 경로 밖**에 있다. 포털이 멈춰도 커밋 → 빌드 → GitOps → 동기화는 돌아야 한다. 포털 API 는 대상 클러스터에 쓰지 않는다. 쓰기는 Jenkins Job 실행, GitOps 커밋·PR 로만 한다. 예외는 하나다: 점진 배포 Rollout 액션(`resume`·`promote-full`·`abort`)을 Argo CD resource action 으로 부른다(ADR 0035). 조회 계정과 나뉜 액션 계정(`telos.portal.delivery.gitops-cd-action`, Keycloak `telos-portal-cd-action`, 테넌트 프로젝트의 Rollout 액션만)을 쓰고, 트래픽만 옮긴다. 원하는 상태(이미지·전략)는 여전히 Git 이고 되돌리기는 롤백(Git)이다.
- 프로비저너만 예외로 도구 설정을 쓴다. 쓸 수 있는 범위는 머신 신원 권한과 ValidatingAdmissionPolicy `telos-provisioner-scope` 가 정한다. 새 오브젝트 종류를 쓰려면 `telos-platform` 의 `provisioner_kubernetes_identity` 역할과 `scripts/verify-provisioner-identity.sh` 를 같이 고친다.
- BE 와 FE 는 **별도 이미지**로 배포한다(2026-11-23 결정).
- **배포 경로** (5-5 P7, D4): 포털은 플랫폼 테넌트 `platform` 의 앱 `portal-api`·`portal-web` 이다. 사용자 앱과 같은 경로를 탄다.
  - 이 저장소 main push → Jenkins Job `platform/portal-api`·`platform/portal-web` 실행(자동 빌드 없음, 포털·수동) → 서명·SBOM → GitOps 저장소 `telos-gitops-platform` 의 `apps/<app>/envs/mgmt/values-image.yaml` 커밋 → Argo CD 가 mgmt 의 `app-platform-portal-{api,web}` 에 배포.
  - 앱 values(자원, 라우트, 비밀값 목록)는 `telos-gitops-platform`, 실행 바탕(네임스페이스, 인가 정책 ConfigMap, 스토어 `openbao-portal`, 서명 검증 `telos-verify-portal`)은 `telos-gitops/clusters/mgmt/portal` 에 있다.
  - 실행 프로필은 Management 클러스터 id 를 붙인 `portal-<id>` 다: 로컬 `portal-mgmt`, nhncloud `portal-mgmt-kr1`. 공통 값은 프로필 그룹으로 묶이는 `portal-deploy`(`application-portal-deploy.yml`)이고, 클러스터 파일에는 빌드 환경·Management id·런타임 조회 클러스터만 둔다(Map 속성은 프로필 사이에서 합쳐진다). 비밀값은 `/secrets`(파일 이름 = Spring 속성 이름), 인가 정책은 `/policy`, 프로필 CA 는 `TELOS_EXTRA_CA_FILE`(기동 때 `/tmp` 신뢰 저장소, `ExtraTrust`).
  - portal-api 에는 프로비저너가 없다(D2). 클러스터 안 프로비저너는 같은 이미지의 별도 워크로드 `portal-provisioner`(프로필 `provisioner-deploy-<id>`, 계획 provisioner-in-cluster)이고, portal-api 는 `telos.portal.provisioner.remote-url` 이 있을 때만 원격 어댑터(`bridge/RemoteProvisionerAdapter`)로 부른다. 없으면 대조 API 는 503 `PROVISIONER_DISABLED` 다.
  - 프로비저너 신원 경로는 `telos.provisioner.mode` 하나로 고른다: `local`(래핑 secret_id AppRole, kubeconfig 파일) / `in-cluster`(projected 토큰 JWT, Management 는 Pod SA, 대상 클러스터 kubeconfig·빌드 CA 번들은 KV). 섞이면 기동에서 멈춘다. 적용은 Lease `app-platform-portal-provisioner/telos-provisioner-apply` 로 실행 사이에서도 한 번에 하나다(로컬은 `TELOS_PROVISIONER_LEASE`).
- 모듈 이름 `provisioner`, `portal-app` 은 자리표시다. 이름을 바꾸는 것은 사용자가 정한다.

## 2. 구조

```text
telos-portal/
├── build-logic/            # 컨벤션 플러그인 (kotlin, spring-library, architecture, spring-app)
├── gradle/libs.versions.toml  # 버전은 여기서만 정한다
├── core/common-<도구>/      # 도구 API 클라이언트. 도메인 모듈을 모른다
├── core/test-architecture/ # 도메인 모듈 공통 ArchUnit 규칙 (시험 전용)
├── provisioner/            # 도메인 모듈: 팀·앱 단위 도구 설정 대조 (5-4)
├── authz/                  # 도메인 모듈: 로그인 신원 해석(/api/me)과 인가, 정책 집행 지점 AccessGuard (5-5)
├── delivery/               # 도메인 모듈: 배포 기록·도구 주기 조회(P4), 앱 목록·빌드·이미지·롤백·저장소 연결·테넌트 목록(P5), 팀 등록(카탈로그 PR·등록 상태, ADR 0032). 도구 클라이언트 설정을 공유해 한 모듈에 둔다
├── runtime/               # 도메인 모듈: 런타임 조회 (5-5 P5d, 대상 클러스터 조회 SA)
├── observe/               # 도메인 모듈: 관측 연계. 알림 수신·저장(Alertmanager 웹훅), 지표·로그·트레이스 조회 (계획 portal-observe-mgmt-delivery)
├── portal-app/             # 실행 jar. 도메인 모듈을 조립한다. Dockerfile(portal-api 이미지)·Jenkinsfile
├── frontend/               # (5-5 P6) React + TypeScript, Vite. 화면 시험은 Playwright. Dockerfile(portal-web 이미지)·Jenkinsfile
├── http/                   # IntelliJ HTTP Client 파일 (손으로 API 부르기)
└── docs/                   # 아키텍처·배포·API 문서 (§9)
```

## 3. 패키지 규칙 (도메인 모듈)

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
- 도메인 모듈끼리 직접 의존하지 않고 조립 모듈이 잇는다(공유 모듈 authz 는 예외). 한 모듈 OutPort 를 다른 모듈 InPort 로 잇는 어댑터는 `portal-app` 의 `io.telos.portal.bridge` 에 둔다(예: 팀 등록 대조 드라이런 `ProvisionerReconcilePreviewAdapter`).
- `core/common-<도구>` 는 `io.telos.portal.common.<도구>` 다. 도메인 모듈의 포트·도메인을 참조하지 않는다. 도메인 모듈 어댑터가 이 클라이언트를 감싼다.
- 아래는 공통 규칙 `core/test-architecture` 의 `HexagonalArchitectureRules` 가 빌드에서 강제한다. 도메인 모듈은 시험 하나(`architecture/ArchitectureTest`)에서 이 클래스를 상속하고 기본 패키지만 넘긴다. 빈 도메인 모듈은 만들지 않는다(클래스가 없으면 규칙이 아무것도 검사하지 못한다).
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
  - 실패는 모듈 오류 코드(`ProvisionerErrorCode`, `AuthzErrorCode`)로 매핑한다. 예외를 삼키지 않는다.
  - 한 단계가 실패하면 그 대상(테넌트·앱)의 다음 단계는 건너뛰고, 이미 적용한 것은 되돌리지 않는다(`StepRunner`). 다른 대상은 계속 대조한다.
  - 외부 도구 오류 원문(응답 본문, 서드파티 예외 메시지)은 사용자 응답·대조 보고서·로그 어디에도 싣지 않는다. 비밀값이 섞일 수 있기 때문이다. 보고서와 로그에는 메서드·경로·HTTP 상태와 예외 클래스 체인만 둔다(`StepRunner.summary`). 우리가 쓴 메시지(도메인 예외)는 로그에 남겨도 된다.
  - 원하는 상태 원본(Git 카탈로그)의 데이터 오류는 요청 오류(400)가 아니라 `CATALOG_INVALID`(500)다.
- **도메인 불변식**
  - 값이 하나인 VO 는 `@JvmInline value class` + `init` 검증이다(`TenantId`, `AppName`). 만들어진 값은 늘 유효하다.
  - 여러 값을 묶고 검증을 건너뛸 수 있는 타입은 `private constructor` + 팩토리(`parse`, `of`)만 연다. data class 면 `@ConsistentCopyVisibility` 로 `copy` 도 닫는다(`Trn`, `Action`).
  - 도메인 예외의 바탕 `DomainException` 은 sealed 이고(같은 패키지에만 하위 예외를 둘 수 있다) 관례로 하위 예외를 같은 파일에 둔다. 메시지는 사용자 응답 detail 로 나갈 수 있으니 비밀값·외부 원문을 넣지 않는다.
  - 유스케이스는 흐름 조립만 하고 검증·계산은 도메인이나 `service/support` 에 둔다.
- **포트 계약**
  - InPort·OutPort 는 인터페이스와 메서드마다 KDoc 을 단다: 무엇을 돌려주는지, 없으면 null 인지, 어떤 예외로 실패하는지.
  - InPort 입력이 셋 이상이거나 늘어날 여지가 있으면 `*Command`(상태를 바꾼다)나 `*Query`(조회)로 묶는다. 조회용 뷰는 InPort 패키지의 `*Result` 로 돌려준다. 그 자체가 도메인 결과인 것(`ReconcileReport`, `Decision`)은 그대로 둔다.
- **인가 (정책 집행)**
  - 도메인 모듈의 사용자 API 는 요청 처리 앞에서 `AccessGuard.require(user, action, trn)`(authz)를 부른다. 판정과 감사 기록은 거기서 끝나고, 다른 팀이면 404 `NOT_FOUND`, 권한이 없으면 403 `ACCESS_DENIED` 로 끝난다(design.md §3.13.4·§3.13.5).
  - 경로 변수는 모듈 식별자 VO 로 먼저 검사한 뒤 그 값으로 TRN 을 만든다. 입력 원문을 TRN 에 이어 붙이지 않는다.
  - TRN 은 authz `ResourceNames` 로만 만든다(`app`, `appOrNull`, `managementApp`, `managementIam`, `platform`). 환경 자리는 논리 환경(mgmt, alpha, beta, prod)이고, 경로의 환경(CLUSTER_ID)은 설정 `telos.portal.environments` 대응표로 바꾼다. 대응표에 없으면 404 `ENVIRONMENT_NOT_FOUND` 다(ADR 0031). FE 는 `GET /api/me` 의 `environments` 로 같은 규칙을 쓴다(`lib/authz.ts`).
- **이름과 로그**
  - Boolean 이름에 `is` 접두사를 쓰지 않는다(`teamResource`, `branchProtected`). Kotlin `isX` 는 JSON 에서 `x` 로 바뀌어 이름이 둘이 된다. ArchUnit 이 도메인 모듈에서 막는다.
  - 로그는 SLF4J 이고 메시지는 `키=값` 이다(`log.warn("감사 기록 실패 requestId={} error={}", ...)`). 문자열 이어 붙이기를 쓰지 않는다. 요청 로그에는 MDC `traceId` 가 붙는다.
  - 루프 안 단건 조회는 피하고, 허용할 때는 이유를 주석으로 남긴다.

## 5-1. API 응답 규칙 (ADR 0023)

**오류 본문**: 모두 RFC 9457 `application/problem+json` 하나다. 보안 필터, MVC 표준 예외, 도메인 모듈 예외, 컨테이너 오류 디스패치(`/error`) 어디서 나든 같다. 하나만 다르다: 로그인하지 않은 브라우저가 `/api` 밖 경로로 오면 Keycloak 로그인으로 302 리다이렉트한다.

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "TRN 형식이 아니다: arn:aws:s3:::bucket",
  "instance": "/api/me/permissions",
  "code": "INVALID_RESOURCE",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

- `code` 는 UPPER_SNAKE_CASE 이고 화면은 이것으로 분기한다. `detail` 은 한국어 문장이고 5xx 는 고정 문구다(원문은 로그).
- `traceId` 는 응답 헤더 `X-Trace-Id`, 로그 MDC 와 같은 값이다(`web/TraceIdFilter`). 성공 응답에도 헤더가 있다. 추적이 켜진 실행에서는 서버 스팬의 OpenTelemetry 트레이스 ID 이고, 들어오는 전파 헤더(`traceparent`, B3)는 `web/PropagationHeaderFilter` 가 가린다(ADR 0023 갱신). 배포 프로필은 로그가 JSON(logstash)이고 트레이스·지표를 OTLP 로 보낸다.
- 만드는 곳: 도메인 모듈은 `adapter/common/web/<모듈>ExceptionHandler` 하나(`@RestControllerAdvice`, `@Order(ApiProblems.MODULE_HANDLER_ORDER)`)가 자기 `DomainException` 을 받아 오류 코드 → 상태를 `when` 으로 빠짐없이 바꾼다. `basePackages` 로 묶지 않는다. 다른 모듈 컨트롤러가 이 모듈 포트를 불러 난 예외도 받아야 하고, 처리기마다 자기 sealed 예외만 잡아 겹치지 않는다. 본문은 `ApiProblems.of(...)`(`core/common-web`)로 만든다.
- 실행 모듈은 `web/PortalProblemHandler`(MVC 표준 예외와 나머지, 5xx 는 ERROR 로그), `web/ApiSecurityProblems`(보안 401·403), `web/PortalErrorController`(MVC 밖 오류: 방화벽 거부 URL, 필터 예외)를 둔다.
- 컨트롤러에는 `@ExceptionHandler` 를 두지 않는다. 새 오류 코드를 더하면 처리기의 `when` 이 컴파일에서 누락을 알린다.

| 상태 | 언제 | code |
|---|---|---|
| 400 | 입력 형식·범위가 틀렸다 | `INVALID_ALERT_PAYLOAD`(알림 웹훅 본문), `INVALID_RESOURCE`(authz 경로의 팀 형식 오류 포함), `INVALID_IDENTIFIER`, `INVALID_TIME_RANGE`·`INVALID_FILTER`(관측 조회), `INVALID_PAGE_REQUEST`(목록 limit·cursor), `CONNECT_REQUEST_INVALID`(저장소 연결 값), `VALIDATION_FAILED`(팀 등록 입력, 확장 필드 `errors: [{field, message}]`, `ApiProblems.withFieldErrors`), `ROLLOUT_REQUEST_INVALID`(점진 배포 action·strategy·preset 값), `BAD_REQUEST`(MVC 파라미터 형식) |
| 401 | 로그인이 없거나 신원이 불완전하다 | `UNAUTHENTICATED`, `INVALID_IDENTITY` |
| 403 | 자기 팀 리소스인데 권한이 없다, CSRF 가 틀렸다, 포털 API 밖 경로(로그인한 경우) | `ACCESS_DENIED`, `CSRF_INVALID` |
| 404 | 없다, 또는 다른 팀 리소스다(존재를 알리지 않는다, design.md §3.13.5). 다른 팀은 없는 경로와 같은 `NOT_FOUND` 다 | `NOT_FOUND`, `DELIVERY_NOT_FOUND`, `BUILD_NOT_FOUND`, `APP_NOT_FOUND`, `POD_NOT_FOUND`, `ENVIRONMENT_NOT_FOUND`, `CONNECTION_NOT_FOUND`, `TENANT_NOT_FOUND`(팀 등록 상태, 프로비저너는 *), `PANEL_NOT_FOUND`, `TRACE_NOT_FOUND` |
| 405·406·415 | 메서드·응답 형식·본문 형식 | HTTP 상태 이름 |
| 413 | 기계 API 본문이 상한을 넘는다 | `PAYLOAD_TOO_LARGE`(알림 웹훅 256 KiB) |
| 409 | 지금 상태에서는 할 수 없다(선행 조건, 다른 작업과 충돌) | `CONCURRENT_UPDATE`, `NO_ROLLBACK_TARGET`, `ROLLBACK_CONFLICT`, `APP_ALREADY_CONNECTED`, `CONNECT_IN_PROGRESS`, `GITOPS_REPOSITORY_MISSING`, `APP_OWNER_MISMATCH`*, `*_NOT_READY`*, `SCM_APP_NOT_INSTALLED`*, `BRANCH_NOT_PROTECTED`*, `RECONCILE_IN_PROGRESS`(다른 대조 적용이 진행 중. Lease 충돌이면 확장 필드 `holder`: `pod:<이름>`·`local:<사용자>`, 같은 실행 안의 겹침이면 없다), `NOT_DEPLOYED`(배포 전후 비교 대상이 아직 환경에 없음), `TENANT_EXISTS`, `REGISTRATION_IN_PROGRESS`(확장 필드 `pullRequestUrl`), `TENANT_ID_CONFLICT`(확장 필드 `conflictingTenant`), `TENANT_ID_RESERVED`, `ROLLOUT_STATE_CONFLICT`(지금 Rollout 상태에서 할 수 없는 동작), `ROLLOUT_IN_PROGRESS`(Rollout 진행 중 전략 변경), `ROLLOUT_SCALE_DOWN_PENDING`(점진 → 롤링 전환 전에 이전 버전 ReplicaSet 의 Pod 가 아직 남음, 보통 30초 안에 정리) |
| 422 | 형식은 맞지만 원하는 상태 값이 규칙에 어긋난다 | `SOURCE_REPOSITORY_INVALID`*, `STRATEGY_NOT_SUPPORTED`(블루그린·카나리는 service 워크로드만), `CHART_VERSION_UNSUPPORTED`(점진 배포는 표준 앱 차트 0.5.0 이상) |
| 500 | 우리 쪽 오류 | `INTERNAL_ERROR`, `INVALID_POLICY`, `CATALOG_INVALID` |
| 503 | 기능이 꺼져 있거나 동시 처리 상한이다 | `TOOLS_DISABLED`(도구 연결이 꺼짐, Rollout 액션 계정이 없음), `OBSERVE_DISABLED`(관측 조회가 꺼짐), `PROVISIONER_DISABLED`(이 실행에 프로비저너가 없음), `PROVISIONER_UNAVAILABLE`(원격 프로비저너·신원·적용 잠금에 닿지 않음), `TOOLS_BUSY`(로그 스트림 상한, 관측 백엔드 동시 호출 상한), `CATALOG_WRITE_UNAVAILABLE`(포털 App 이 플랫폼 카탈로그 저장소에 없음) |
| 502 | 하위 도구 호출 실패. detail 은 역할 이름과 HTTP 상태뿐이다(`ci-engine 호출에 실패했습니다 (HTTP 503)`) | `TOOL_API_FAILED`, `SCM_API_FAILED`(팀 등록의 GitHub 호출, 만든 브랜치는 지운다) |

\* 프로비저너 대조 단계 코드는 지금 관리 API 에서 problem+json 이 아니라 대조 보고서(422)의 `failure.code` 로 나간다. 표의 상태는 같은 코드를 요청 처리 중 바로 던질 때의 매핑이다. 팀 관리자 앱 대조 `POST /api/teams/{team}/apps/{app}/reconcile`(5-5 P5f)은 실패 단계 코드를 이 표대로 problem+json 으로 준다. 운영 대조 `POST /api/platform/.../reconcile`(5-5 P5g)은 관리 API 와 같이 대조 보고서(실패 있으면 422)를 준다.

- 모호했던 경우와 FE 분기(5-5 P6 에서 정함): 로그아웃 뒤 `/api` POST 는 CSRF 쿠키가 지워져 401 이 아니라 403 `CSRF_INVALID` 다. FE 는 `GET /api/me` 로 토큰을 새로 받아 한 번만 다시 보낸다. 그룹 클레임은 있는데 subject·사용자 이름이 빠진 세션은 401 `INVALID_IDENTITY` 다. FE 는 401 이면 자동으로 로그인으로 보내지 않고 로그인 화면(버튼)을 보여 반복을 막는다.

**성공 응답**
- 봉투(`{data, error}`) 없이 리소스를 그대로 준다. 응답 타입은 `adapter/<기능>/restIn/<기능>Responses.kt` 의 `*Response` 이고 도메인 모델을 그대로 내보내지 않는다(ArchUnit).
- 생성은 201 + `Location`, 비동기 접수는 202 + 상태 조회 주소, 본문 없는 성공은 204 다.
- 필드는 camelCase, 시각은 ISO-8601 UTC(`Instant`), 열거 값은 UPPER_SNAKE_CASE(`platformRoles: ["OPERATOR"]`). 식별자(TRN, 액션 `deploy:Rollback`, 팀 ID)는 원래 표기다.
- 목록 필드는 null 대신 빈 배열이다. 값이 없는 단일 필드는 null 로 둔다(생략하지 않는다).

**목록**
- 커서 방식 `{ "items": [...], "nextCursor": "<불투명 문자열>" }`. 마지막 쪽이면 `nextCursor` 가 null 이다.
- 요청은 `?limit=&cursor=`. `limit` 기본 20, 최대 100, 범위 밖은 400(관측 로그 검색·트레이스 목록은 예외, `docs/api/observe.md`). 커서는 서버만 해석하고 화면은 그대로 돌려보낸다. 정렬은 API 마다 하나로 고정하고 KDoc 에 적는다.
- 공통 타입은 `core/common-web` 의 `CursorPage`(응답), `PageRequests.limit`(limit 규칙), `Cursors`(커서 바깥 표현)다. 모듈은 정렬 키 값만 정하고(예: `DeliveryCursorCodec`) 규칙 위반은 공통 처리기가 400 `INVALID_PAGE_REQUEST` 로 답한다.
- 목록은 하나 더 읽어 다음 쪽을 판정한다. 전체 개수는 세지 않는다.

**기계 API (`/hooks` 아래, 5-5 P4)**: 도구 이벤트 수신이다. 출처는 `ci-engine`(Jenkins Controller, `/hooks/delivery/ci-engine`), `gitops-cd`(Argo CD notifications, `/hooks/delivery/gitops-cd`), `alerting`(Alertmanager, `/hooks/observe/alertmanager`)이다. 알림은 상태를 저장한다(fingerprint + startsAt 멱등 upsert, 30일). 출처마다 따로인 토큰(`web/HookTokenFilter`)으로 인증하고 세션·CSRF 가 없다. 토큰이 없거나 틀리면 401, 출처는 자기 경로만 부를 수 있다(다른 출처 토큰·정해지지 않은 `/hooks/**` 경로는 403). 성공은 204 이고 본문이 없다. 이벤트 본문의 상태는 쓰지 않고 대상만 다시 계산해 도구를 조회한다(design.md §3.11.3). 오류는 같은 problem+json 이다.

**스트림 (SSE)**: 로그는 `text/event-stream` 이다. 이벤트 이름으로 나누고 본문은 JSON 이다(줄바꿈이 SSE 프레임을 깨지 않게). 빌드 로그는 `id` 가 다음 위치라 화면은 `Last-Event-ID` 로 이어 받고, 끝은 `end` 이벤트(`reason`, `next`)다. Pod 로그는 `id`·이어 받기가 없고 `end` 에 `reason` 만 있다. 오류(없음, 권한, 도구 실패)는 스트림을 열기 전에 problem+json 으로 답한다.

**예외**: 프로비저너 관리 API(`/internal/provisioner`)의 대조 실패는 422 + 대조 보고서 본문이다(작업 보고서). 요청 오류는 problem+json 이다. 로컬 실행(`make provision`)은 인증이 없고, 클러스터 안 프로비저너는 portal-api SA 토큰(audience `telos-provisioner`)을 TokenReview 로 확인한 호출만 받는다(그 밖 401, 확인 실패 503 `PROVISIONER_UNAVAILABLE`). 요청자는 헤더 `X-Telos-Requested-By`·`X-Telos-Request-Id` 로 받아 감사 로그에 남긴다.

## 6. FE (5-5, `frontend/`)

- React + TypeScript, Vite.
- API 타입은 BE OpenAPI 계약에서 생성한다. 손으로 같은 타입을 다시 쓰지 않는다.
- 메뉴·버튼 노출은 `GET /me/permissions` 결과로 계산한다. **숨김은 보안 통제가 아니다.** 인가는 BE 가 매 요청에서 다시 평가한다(design.md §3.13.4·§3.13.5).
- 브라우저는 토큰을 갖지 않는다. `portal-api` 가 BFF 로 OIDC 로그인을 맡고 HttpOnly 세션 쿠키만 준다. 상태를 바꾸는 요청에는 CSRF 토큰을 붙인다. 도구 계정·토큰도 브라우저에 내려보내지 않는다(design.md §3.11.5).
- BE·FE 는 배포 단위가 따로다. FE 가 쓰는 API 를 BE 가 먼저 깨지 않는다(추가는 자유, 제거·의미 변경은 FE 가 옮긴 뒤).
- 다른 팀 리소스는 404, 자기 팀 리소스에서 권한이 없으면 403 이다. 화면은 둘을 다르게 다룬다(design.md §3.13.5).
- 실행 모듈 프로필: `portal-<Management id>`(`portal-mgmt-kr1`, 로컬 `portal-mgmt`, 그룹 `portal-deploy`)는 portal-api 배포, `provisioner-deploy-<Management id>` 는 portal-provisioner 배포(위 §1), `local` 은 프로비저너만(DB·세션 자동 설정 끔, 관리 API 외 거부, 프로필 그룹으로 `provisioner` 를 함께 켠다), `portal-dev-<프로필>`(`portal-dev-local`, `portal-dev-nhncloud`)은 BFF 로컬 개발이고 공통 값 `portal-local` 과 `provisioner-<프로필>` 을 묶는다(2026-11-25), `provisioner` 는 프로비저너 공통 도구 설정(`portal-dev-<프로필>,provisioner` 로 BFF 와 함께 켤 수 있다. 이때 인증 없는 관리 API 는 닫힌다), `provisioner-<프로필>`(`local`, `nhncloud`)은 클러스터·대조 설정이다(`make provision` 은 `local,provisioner-$TELOS_PROFILE`, N6 계약). 포털 DB 스키마는 `portal-app` 의 Flyway(`db/migration`)가 소유한다.

**구조와 규칙 (P6)**

| 경로 | 내용 |
|---|---|
| `src/api/` | `client.ts`(openapi-fetch, CSRF 헤더, 오류 → `ApiError`), `queries.ts`(TanStack Query 훅과 키), `sse.ts`(로그 SSE), `schema.d.ts`(생성 파일) |
| `src/design/` | 디자인 토큰(`tokens.css`, 밝음·어두움)과 공통 컴포넌트(`components/`). 색·간격·모서리는 토큰 이름으로만 쓴다 |
| `src/features/<화면>/` | 화면과 그 CSS Module. 화면 하나가 쓰는 하위 컴포넌트는 같은 폴더에 둔다 |
| `src/lib/` | 상태 문구·색(`status.ts`), 시각·크기 표기(`format.ts`), 화면 판정 TRN(`authz.ts`), 롤백 대상(`rollback.ts`), 점진 배포 판정(`rollout.ts`) |
| `openapi/portal-api.json` | BE 문서 사본(커밋한다). FE 는 BE 없이도 빌드된다 |
| `e2e/` | Playwright 역할별 화면 시험. API 는 `mock.ts` 가 역할표(§3.13.5)대로 흉내 낸다 |

- API 가 바뀌면 `./gradlew :portal-app:test --tests '*OpenApiDocTest'` 뒤 `npm run api:sync` 로 사본과 타입을 함께 갱신한다. Kotlin DTO 는 null 이 아닌 필드가 늘 있어 생성 타입은 필드를 모두 필수로 보고, null 가능 필드만 `| null` 이다.
- 화면 판정: 탭·메뉴는 그 제품에 허용 액션이 있을 때만 보이고, 버튼은 권한이나 상태가 맞지 않으면 보이되 비활성(`GuardedButton`, 툴팁에 사유)이다. 운영 메뉴와 다른 팀 리소스는 숨긴다.
- 422 대조 보고서는 오류가 아니라 결과다(`reconcileReport`). 롤백 대상은 BE `RollbackPlanner` 와 같은 규칙으로만 고른다(`lib/rollback.ts`): 지금 것이 아닌 `DEPLOYED` 이고 GitOps 리비전이 있는 것, "지금 배포"는 재동기화 대기(`DEPLOYED` 인데 `sync.healthStatus` 가 HEALTHY 아님, 롤백 커밋이 점진 배포 단계에서 정지·중단)가 아닌 것 중에서 고르고, 지금 배포보다 나중에 관찰된 `GITOPS_APPLIED`·`DEGRADED`·재동기화 대기 기록이 있으면(Git 이 앞섬) 지금 배포가 기본 대상이며 앞섬 기록은 후보가 아니다. 시각 비교는 문자열이 아니라 `Date.parse` 로 한다(정밀도가 기록마다 다르다).
- 점진 배포(ADR 0035): 배포 탭의 `RolloutPanel` 이 Rollout 상태(카나리 단계·비율, 블루그린 미리보기, 안정·새 이미지, `trafficMismatch` 경고, 라우트 미반영 멈춤 `routeNotReady` 경고)와 다음 단계·끝까지 진행(블루그린은 전환)·중단 버튼을 보인다. 허용 상태와 필요한 권한(`deploy:Advance`, `deploy:Abort`)은 `lib/rollout.ts` 가 BE `RolloutActionUseCase` 와 같은 규칙으로 판정한다. 끝까지 진행·전환(환경과 새 이미지를 밝힌다)과 중단은 확인 창을 거치고 다음 단계는 바로 실행한다. 중단 뒤에는 "Git 도 되돌리기" 가 기존 롤백 흐름을 연다(자동 revert 없음, PD-D8). 상태는 진행 중 5초, 정지 20초, 롤링 전환 중 10초, 끝나지 않은 배포 기록이 있으면 15초로 다시 읽고 끝나면 멈춘다(`rolloutPollInterval`). 앱 설정 탭(`SettingsTab`)은 배포 전략을 바꾸고(`app:Configure`, CI 자동 배포 환경 TRN), 커밋·PR(커밋이면 BE 가 환경마다 Argo CD hard refresh 를 최선 노력으로 부른다), 블루그린 쿼터 경고(부족은 경고, 확인 못함은 안내), "롤링으로 전환 중"·멈춤을 보인다. 앱 형태와 차트 버전은 API 가 주지 않아 422(`STRATEGY_NOT_SUPPORTED`·`CHART_VERSION_UNSUPPORTED`)를 받은 뒤 블루그린·카나리를 끄고 사유를 보인다.
- 로그(빌드·Pod)는 텍스트 노드로만 넣는다(`dangerouslySetInnerHTML` 금지). 외부 링크(PR)는 `noopener,noreferrer` 로 연다.
- 로그아웃은 `POST /logout` + `Accept: application/json` → `{redirectUrl}` 로 브라우저를 옮긴다(fetch 는 Keycloak 으로 가는 302 를 따라가지 못한다).
- CSS Module 안에서 서로 다른 요소에 같은 상태 클래스(`.done`, `.now`)를 쓰지 않는다. 합성 선택자(`.a.done`)가 다른 요소에 새어 나간다(배포 타임라인에서 겪음).
- React 규칙(eslint react-hooks 7): 렌더 중 ref 쓰기, effect 안의 동기 setState 를 쓰지 않는다. 상태를 비울 때는 `key` 로 다시 붙이고, 비동기 흐름은 이벤트 처리기 안에서 이어간다.
- 배포 단위는 이미지 둘이다 (5-5 P7, D3). `portal-app/Dockerfile`(Temurin 25 JRE, UID 10001, 컨텍스트 `portal-app/`)과 `frontend/Dockerfile`(nginx-unprivileged 1.30, UID 101, 컨텍스트 `frontend/`, 설정 `frontend/nginx/nginx.conf`). 둘 다 `RUN` 이 없고(여러 아키텍처를 에뮬레이션 없이) 표준 앱 차트 제약(비루트, 루트 파일시스템 읽기 전용, 쓰기는 `/tmp`)에서 돈다. Jenkinsfile 은 앱마다(`portal-app/Jenkinsfile`, `frontend/Jenkinsfile`)이고 app.yaml `source.jenkinsfile` 로 Job 에 건다.
- 프로브는 `/healthz`(liveness)와 `/readyz`(readiness, DB 포함)다. 액추에이터 health 그룹을 본 포트 경로에 붙였고 상세는 내보내지 않는다. `/actuator` 는 막힌다. nginx 는 같은 경로에 200 을 준다.
- 포털 통합 시험의 DB: 로컬은 Testcontainers, CI(빌드 Pod 에 Docker 없음)는 `TELOS_TEST_POSTGRES_URL` 이 가리키는 사이드카에 컨텍스트마다 새 데이터베이스를 만든다(`TestPostgres`). 시험 커넥션 풀은 4 다(캐시된 컨텍스트가 연결을 나눠 쓴다).
- 의존성은 정확한 버전으로 고정하고(`.npmrc save-exact`) 설치는 `npm ci` 다. 새 패키지는 나온 지 2주 넘은 버전을 쓴다. TypeScript 는 typescript-eslint·openapi-typescript 가 5.x 까지만 지원해 5.9 다.

## 7. 명령과 확인

```bash
./gradlew build                    # 컴파일, ktlint, 단위·계약·ArchUnit 시험, portal-app 통합 시험(Testcontainers: Docker 가 떠 있어야 한다)
./gradlew ktlintFormat             # 코드 스타일 맞추기
./gradlew :provisioner:liveTest    # 로컬 프로필 읽기 스모크 (@Tag("live"))

# 대조 단계·어댑터를 바꿨으면 실제 환경에서 확인한다 (telos-platform 에서, 대상 프로필은 nhncloud)
cd ../telos-platform && source profiles/nhncloud/env.sh
make provisioner-login             # 머신 신원 준비
make provision                     # 드라이런 (기본)
make provision DRY_RUN=false       # 적용
make verify-provisioner            # 등록, 멱등, 빌드·배포, 테넌트 간 거부
make portal-dev                    # BFF 로컬 개발 실행 (127.0.0.1:18080, 프로필 portal-dev-<프로필>, Ctrl-C 로 끝낸다. nhncloud 는 PROFILE=nhncloud)make portal-dev WEB=true           # FE 개발 서버(127.0.0.1:18080)와 BFF(18081)를 함께 (Vite 가 /api·로그인 경로를 넘긴다)
make portal-dev PROVISIONER=true   # 대조 실행(운영·팀 관리자 앱 대조)까지 켠다

# 배포 (5-5 P7): 이 저장소 main push 뒤 Jenkins Job platform/portal-api·platform/portal-web 을 실행한다.
# 게시 단계가 telos-gitops-platform 에 이미지 digest 를 커밋하고(portal-api 빌드는 portal-provisioner 에도 같은 digest) Argo CD 가 Management 에 배포한다. 확인:
kubectl --context telos-nhncloud-mgmt-kr1 -n telos-argocd get application platform-portal-api-mgmt-kr1 platform-portal-provisioner-mgmt-kr1 platform-portal-web-mgmt-kr1
curl -s -o /dev/null -w '%{http_code}\n' "https://portal.$TELOS_DOMAIN/api/me"   # 401

# 이미지 (5-5 P7). 파이프라인과 같은 컨텍스트로 로컬에서 확인할 때
./gradlew :portal-app:bootJar && docker build -t telos-local/portal-api:dev portal-app
(cd frontend && npm run build) && docker build -t telos-local/portal-web:dev frontend
docker run --rm --read-only --tmpfs /tmp --cap-drop ALL -p 127.0.0.1:18090:8080 telos-local/portal-web:dev   # 차트와 같은 제약

# FE (frontend/, Node 는 mise.toml 버전)
cd frontend && npm ci
npm run check                      # eslint, tsc, vitest, vite build
npm run e2e                        # Playwright 역할별 화면 시험 (처음 한 번 npx playwright install chromium)
npm run api:sync                   # BE OpenAPI 문서 → openapi/ 사본, src/api/schema.d.ts
```

- 단계·어댑터를 바꾼 뒤에는 드라이런 결과를 먼저 보고, 적용 뒤 두 번째 실행 변경 0을 확인한다.
- 클러스터 명령은 `--context telos-<프로필>-<id>`(nhncloud: `telos-nhncloud-mgmt-kr1`, `telos-nhncloud-alpha-kr1`)를 명시한다. `kubectl config use-context` 를 쓰지 않는다. 2026-11-25 부터 local(k3d) 은 진행하지 않는다.
- JDK 25(Gradle 툴체인, 로컬은 macOS `java_home -v 25` 로 찾는다), Gradle wrapper(배포판 SHA-256 고정), Spring Boot 4.1, Kotlin 2.3. 버전은 `gradle/libs.versions.toml` 에서만 바꾼다.
- 웹 스택은 Spring MVC + 가상 스레드(`spring.threads.virtual.enabled`)다. 도구 호출을 병렬로 할 때는 도구별 동시 상한과 타임아웃을 둔다. WebFlux 로 바꾸지 않는다(design.md §3.11.5, 5-5 결정).

**시험 지침**

| 대상 | 방식 | 목 |
|---|---|---|
| 유스케이스 (`*UseCase`) | Kotest `BehaviorSpec`(Given/When/Then, 한국어) | OutPort 만 MockK. `service/support` 협력 객체(`PolicyStore`, `PolicyEvaluator`)는 실제 것을 쓴다 |
| 대조 단계 (`service/step`) | JUnit5 (`ReconcileStepsTest`, `PlatformStepsTest`) | OutPort 만 |
| 도메인 모델 | JUnit5, 경계값 포함(63·64자, 빈 값, 잘못된 문자) | 없음 |
| 어댑터, 도구 클라이언트 | JUnit5 계약 시험 (WireMock, fabric8 목 서버, 로컬 Git) | 없음 |
| 예외 처리기 | JUnit5, 오류 코드마다 상태 표 | 없음 |
| 실행 모듈 (`portal-app`) | JUnit5 `@SpringBootTest` + MockMvc + Testcontainers PostgreSQL | 없음 |

- Step 목 허용 기준: 유스케이스 시험에서 Step 은 목으로 둘 수 있다. 각 Step 이 자기 시험을 갖고 있고, 유스케이스 시험이 보는 것은 단계 순서·중단 규칙뿐이기 때문이다. Step 안의 동작을 유스케이스 시험에서 확인하지 않는다.
- 오류 응답 형식은 `portal-app` 의 `ApiErrorFormatTest`(보안·MVC·모듈 경로)와 `PortalErrorControllerTest`(`/error`, MockMvc 는 오류 디스패치를 하지 않는다)가 회귀를 막는다. 새 보안 경로·오류 경로를 더하면 여기에 한 줄을 더한다.
- 포트 인자가 검증 생성자를 가진 value class(`TenantId`, `CommitSha`)면 MockK `any()` 가 임의 값으로 생성자를 불러 실패한다. 그런 포트는 람다로 답하는 가짜 구현을 쓴다(`PollDeliveriesUseCaseTest` 의 `FakeBuilds`).
- 시험에서 CSRF 는 spring-security-test 의 `csrf()` 대신 `SpaCsrf.kt` 의 `mvc.xsrf(login)`(실제 쿠키 + 헤더)을 쓴다. `csrf()` 는 공유 CsrfFilter 를 바꿔 두어 뒤 시험의 XSRF 쿠키를 지운다(lessons-log 2026-11-24).
- 브라우저에서 API 를 볼 때는 `make portal-dev` 로 띄우고 로그인한 뒤 Swagger UI(`/swagger-ui.html`)를 쓴다. 문서·UI 는 `portal-local`(로컬 개발 공통) 프로필에서만 켜지고(springdoc, 기본 꺼짐), 문서에는 `/api` 경로만 싣는다.
- 빌드 파일·버전 카탈로그를 바꾼 뒤 build-logic 컴파일이 이상하게 실패하면 IDE(VS Code Java 확장)의 Gradle 가져오기와 겹친 것이다. 가져오기가 끝난 뒤 `rm -rf build-logic/build` 와 `--no-build-cache --no-configuration-cache` 로 한 번 빌드한다(lessons-log 2026-11-24).
- 손으로 API 를 부를 때는 `http/*.http`(IntelliJ HTTP Client)를 쓴다. 세션 쿠키·CSRF 값은 `http/http-client.private.env.json`(git 제외)에 둔다.

## 8. 문서와 Git

- 한국어로 쓴다. 본문과 주석에 em-dash 를 쓰지 않는다. KDoc 에 왜 이렇게 했는지(설계서 절, ADR 번호)를 남긴다.
- 커밋과 push 는 사용자가 요청할 때만 한다. 커밋 전에 `git config --show-origin user.email` 로 작성자를 확인하고, 회사 메일이면 커밋하지 않는다.
- 커밋 메시지는 한국어, `<type>: <요약>` 형식이다 (예: `feat: ...`, `refactor: ...`). 기능 변경과 구조 변경(리팩터링)은 커밋을 나눈다.

## 9. 저장소 문서 (`docs/`)

| 경로 | 내용 | 고칠 때 |
|---|---|---|
| `docs/architecture/backend.md` | BE 아키텍처: 모듈, 레이어, 모듈 활성 조건, 보안 체인, 요청·로그인 시퀀스, 도구 연계, DB, 백그라운드 작업 | 모듈·활성 조건·필터·스케줄러·마이그레이션을 더하거나 바꿀 때 |
| `docs/architecture/deployment.md` | 배포 대상 모듈: 이미지 둘, 워크로드 셋(`portal-api`, `portal-provisioner`, `portal-web`), 워크로드별 활성 모듈, 프로필, 롤백 | Dockerfile·Jenkinsfile·배포 프로필·`telos-gitops-platform` 앱을 바꿀 때 |
| `docs/api/README.md` | API 공통 규약, 오류 코드 전체 표, 엔드포인트 목록 | 오류 코드·공통 규약·엔드포인트를 더하거나 바꿀 때 |
| `docs/api/<모듈>.md` | 모듈별 API 명세(인가 액션·TRN, 요청·응답 필드와 예시, 오류, 시퀀스) | 그 모듈의 컨트롤러·`*Requests`·`*Responses`·오류 매핑을 바꿀 때 |

- 근거는 코드다. 문서는 코드에서 확인한 것만 쓰고, 확인 못 한 것은 `(코드 미확인)` 으로 둔다. 설계 결정 자체는 `telos-platform/docs/design.md`·ADR 에 두고 여기서는 링크한다.
- API 를 바꾸는 변경은 같은 커밋에서 `docs/api/` 를 함께 고친다. OpenAPI 사본(`frontend/openapi/portal-api.json`)과 FE 타입도 §6 순서로 갱신한다.
- 이 파일의 §5-1 오류 코드 표와 `docs/api/README.md` 오류 코드 표는 같은 내용이다. 하나를 고치면 다른 쪽도 고친다.
- 문서 형식은 작업 공간 규칙을 따른다: 한국어, Mermaid 라벨은 큰따옴표, em-dash 금지(`grep "—"`), JSON 예시에 비밀값·실제 자격 증명 금지.
