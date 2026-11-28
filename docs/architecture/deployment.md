# 배포 대상 모듈

이 저장소에서 무엇이 배포되는지, 어떤 이미지·워크로드·프로필로 뜨는지 정리한다. 배포 경로 자체(서명, GitOps, Argo CD)는 `telos-platform/docs/design.md` §3.11.5 와 사용자 앱과 같은 플랫폼 파이프라인을 따른다.

- 기준 시점: 2026-11-28 (`main`), 대상 프로필 nhncloud (`mgmt-kr1`)
- 관련 문서: [Portal BE 아키텍처](backend.md)

## 1. 목적 (Goal)

- Gradle 모듈 중 무엇이 실행 단위이고 무엇이 라이브러리인지 구분한다.
- 이미지, 플랫폼 앱(워크로드), 실행 프로필의 대응을 한 표로 본다.

## 2. 결론

배포 이미지는 둘, 워크로드는 셋이다.

| 플랫폼 앱 (워크로드) | 이미지 | 만드는 모듈 | 실행 프로필 (nhncloud) | 사용자 라우트 | 배포 환경 |
|---|---|---|---|---|---|
| `portal-api` | `portal-api` | `portal-app` (Gradle, `app.jar`) | `portal-mgmt-kr1` (그룹 `portal-deploy`) | `https://portal.<도메인>` 의 `/api`, `/oauth2`, `/login`, `/logout` | `mgmt`(local), `mgmt-kr1`(nhncloud) |
| `portal-provisioner` | `portal-api` (같은 digest) | `portal-app` | `provisioner-deploy-mgmt-kr1` (그룹 `provisioner`, `provisioner-nhncloud`, `provisioner-deploy`) | 없음 (클러스터 안 Service 만) | `mgmt-kr1` 만 |
| `portal-web` | `portal-web` | `frontend/` (Vite 빌드 → nginx) | 없음 (`frontend/nginx/nginx.conf`) | 같은 호스트의 `/` | `mgmt`, `mgmt-kr1` |

- BE 와 FE 는 별도 이미지다(2026-11-23 결정, 5-5 D3).
- `portal-provisioner` 는 따로 빌드하지 않는다. `portal-api` 빌드가 같은 digest 를 두 앱에 함께 게시한다(`alsoPublish`, 계획 provisioner-in-cluster PI-D7).
- 나머지 Gradle 모듈(`authz`, `delivery`, `runtime`, `observe`, `provisioner`, `core/*`)은 라이브러리다. `portal-app` 이 모두 의존해 하나의 jar 에 들어간다. 어떤 모듈이 켜지는지는 프로필이 정한다(§3).

```mermaid
flowchart LR
    subgraph repo ["telos-portal"]
        mods["authz, delivery, runtime, observe, provisioner, core/*"]
        app["portal-app (bootJar app.jar)"]
        fe["frontend (vite build dist/)"]
    end
    subgraph images ["Harbor platform/"]
        iapi["portal-api 이미지"]
        iweb["portal-web 이미지"]
    end
    subgraph mgmt ["Management 클러스터"]
        wapi["app-platform-portal-api / portal-api"]
        wprov["app-platform-portal-provisioner / portal-provisioner"]
        wweb["app-platform-portal-web / portal-web"]
    end
    mods --> app
    app -->|"portal-app/Dockerfile"| iapi
    fe -->|"frontend/Dockerfile"| iweb
    iapi -->|"프로필 portal-mgmt-kr1"| wapi
    iapi -->|"프로필 provisioner-deploy-mgmt-kr1"| wprov
    iweb --> wweb
    wapi -->|"HTTP /internal/provisioner, SA 토큰"| wprov
```

## 3. 워크로드별 활성 모듈

같은 jar 라도 프로필에 따라 켜지는 모듈이 다르다(활성 조건은 [아키텍처 §3.3](backend.md#33-모듈-활성-조건)).

| 모듈·기능 | portal-api | portal-provisioner | 로컬 `make provision` (`local`) | 로컬 `make portal-dev` (`portal-dev-<프로필>`) |
|---|---|---|---|---|
| BFF 로그인·`/api` | 켜짐 | 꺼짐 (프로브 말고 거부) | 꺼짐 | 켜짐 |
| authz (정책 `/policy`) | 켜짐 | 꺼짐 | 꺼짐 | 켜짐 (`TELOS_PORTAL_POLICY_DIR`) |
| delivery (+ 주기 조회) | 켜짐 | 꺼짐 | 꺼짐 | 켜짐 |
| runtime | 켜짐 (`runtime-kubeconfig-alpha-kr1`) | 꺼짐 | 꺼짐 | 프로필 값에 따름 |
| observe (알림 수신, 조회) | 켜짐 | 꺼짐 | 꺼짐 | 프로필 값에 따름 |
| `/hooks/**` | 켜짐 | 꺼짐 | 꺼짐 | 켜짐 |
| provisioner 대조 | 꺼짐. `RemoteProvisionerAdapter` 로 원격 호출 | 켜짐 (`mode: in-cluster`) | 켜짐 (`mode: local`) | `PROVISIONER=true` 일 때 |
| 관리 API `/internal/provisioner` | 없음 | 켜짐 (TokenReview, 허용 subject `system:serviceaccount:app-platform-portal-api:portal-api`) | 켜짐 (인증 없음, 127.0.0.1) | 닫힘 |
| PostgreSQL·Flyway·세션 | 켜짐 | 꺼짐 (자동 설정 제외) | 꺼짐 | 켜짐 |

## 4. 이미지와 파이프라인

| 항목 | portal-api | portal-web |
|---|---|---|
| Dockerfile | `portal-app/Dockerfile` | `frontend/Dockerfile` |
| 베이스 | `eclipse-temurin:25-jre` (digest 고정) | `nginxinc/nginx-unprivileged:1.30.6-alpine` (digest 고정) |
| 실행 사용자 | UID 10001 | UID 101 |
| 빌드 컨텍스트 | `portal-app/` (`build/libs/app.jar`) | `frontend/` (`dist/`, `nginx/nginx.conf`) |
| 진입점 | `java -XX:MaxRAMPercentage=75 -Djava.io.tmpdir=/tmp -jar /app/app.jar` | `nginx -g 'daemon off;'` |
| Jenkinsfile | `portal-app/Jenkinsfile`: `telosPipeline(type: 'gradle', app: 'portal-api', context: 'portal-app', services: ['postgres'], buildMemory: '6Gi', alsoPublish: ['portal-provisioner'])` | `frontend/Jenkinsfile`: `telosPipeline(type: 'npm', app: 'portal-web', dir: 'frontend')` |
| Jenkins Job | `platform/portal-api` | `platform/portal-web` |
| 시험 | 저장소 루트 `./gradlew build` 범위. 통합 시험 DB 는 빌드 Pod 의 postgres 사이드카(`TELOS_TEST_POSTGRES_URL`) | `npm run check` 범위. Playwright 는 파이프라인에서 돌리지 않는다 |

- 두 Dockerfile 모두 `RUN` 이 없다. 여러 아키텍처 이미지를 에뮬레이션 없이 만든다.
- 표준 앱 차트 제약(비루트, 루트 파일시스템 읽기 전용, 쓰기는 `/tmp`)에서 돈다.
- 이미지 메타데이터: `TELOS_SOURCE_SHA`, `TELOS_BUILD_ID`, `TELOS_BUILD_TIME` 빌드 인자와 OCI 라벨 `org.opencontainers.image.revision`.

## 5. 배포 흐름

```mermaid
sequenceDiagram
    autonumber
    participant Dev as "개발자"
    participant GH as "GitHub telos-portal"
    participant P as "포털 빌드 화면 또는 Jenkins"
    participant J as "Jenkins Job platform/portal-api"
    participant H as "Harbor platform/"
    participant G as "telos-gitops-platform"
    participant A as "Argo CD (Management)"
    participant K as "Management 클러스터"

    Dev->>GH: "main push"
    Note over GH,J: "자동 빌드 없음. 수동 실행"
    P->>J: "빌드 실행"
    J->>J: "Checkout, Test, Package (bootJar)"
    J->>H: "이미지 push, 서명·SBOM attestation"
    J->>G: "Publish: apps/portal-api/envs/mgmt-kr1/values-image.yaml, apps/portal-provisioner/envs/mgmt-kr1/values-image.yaml (한 커밋)"
    A->>G: "변경 감지"
    A->>K: "동기화 (서명 검증 telos-verify-portal)"
    K-->>A: "Rollout 완료 (/readyz)"
```

- `portal-web` 은 같은 흐름에서 Job `platform/portal-web`, 앱 `portal-web` 만 다르다.
- 서명·SBOM 과 게시는 보호 브랜치 빌드만 한다(ADR 0016). 다른 브랜치 빌드는 이미지만 만든다.
- `values-image.yaml` 은 `image.repository`, `tag`, `digest` 와 추적 정보(`trace.sourceSha`, `buildTag`, `buildId`)를 담는다.

### 5.1 설정이 놓이는 곳

| 무엇 | 위치 |
|---|---|
| 앱 메타데이터(차트 버전, 환경, 소스, Jenkinsfile) | `telos-gitops-platform/apps/<app>/app.yaml` |
| 공통 values (자원, 라우트, 정책 마운트, 비밀값 스토어) | `telos-gitops-platform/apps/<app>/values.yaml` |
| 환경별 values (프로필, 도메인, 비밀값 목록, projected 토큰, 원격 프로비저너 주소) | `telos-gitops-platform/apps/<app>/envs/<CLUSTER_ID>/values.yaml` |
| 이미지 digest | `telos-gitops-platform/apps/<app>/envs/<CLUSTER_ID>/values-image.yaml` (CI 가 쓴다) |
| 실행 바탕 (네임스페이스, 인가 정책 ConfigMap, 스토어 `openbao-portal`, 서명 검증) | `telos-gitops/clusters/mgmt/portal` |
| Spring 프로필 값 | `portal-app/src/main/resources/application-<프로필>.yml` |
| 포털 비밀값 | OpenBao `kv/platform/portal/*` → `/secrets/<Spring 속성 이름>` |
| 프로비저너 비밀값 | OpenBao `kv/platform/provisioner/*` (프로비저너가 JWT 로그인 뒤 직접 읽는다) |

### 5.2 실행 프로필 구성

| 프로필 | 묶는 그룹 | 쓰는 곳 |
|---|---|---|
| `portal-mgmt-kr1` | `portal-deploy` | nhncloud portal-api. 클러스터 파일은 환경 대응표(`mgmt-kr1→mgmt`, `alpha-kr1→alpha`), CI 환경, 런타임 조회 클러스터만 둔다 |
| `portal-mgmt` | `portal-deploy` | local(k3d) portal-api (진행 중지, 2026-11-25) |
| `provisioner-deploy-mgmt-kr1` | `provisioner`, `provisioner-nhncloud`, `provisioner-deploy` | nhncloud portal-provisioner. OpenBao JWT 마운트 `jwt-telos-mgmt-kr1` |
| `local` | `provisioner` | 운영자 Mac `make provision` |
| `portal-dev-local`, `portal-dev-nhncloud` | `portal-local`, `provisioner-<프로필>` | `make portal-dev` (BFF 로컬 개발, Swagger UI 켜짐) |

## 6. 운영 고려사항 (Operations)

| 항목 | portal-api | portal-provisioner | portal-web |
|---|---|---|---|
| 복제본 | 1 | 1, `strategy: Recreate` (Pod 둘이 겹치지 않게) | 1 |
| 자원 | 요청 250m·768Mi, 한도 1536Mi | 같음 (실측 전 시작값) | 요청 50m·64Mi, 한도 128Mi |
| `/tmp` | 차트 기본 | 512Mi (JGit clone) | 차트 기본 |
| 프로브 | `/healthz`, `/readyz`(DB 포함) | `/healthz`, `/readyz` (OpenBao 로그인 실패는 readiness 실패) | nginx 가 같은 경로에 200 |
| 요청 시한 | 라우트 20분 (로그 SSE 최대 15분) | 원격 호출 시한 30분 (`telos.portal.provisioner.timeout`) | 기본 |
| SA 토큰 | projected audience `telos-provisioner` (프로비저너 호출) | projected audience `openbao` (JWT 로그인), Pod SA 로 Management API | 없음 |

- 적용 배제의 최종 방어선은 Lease `app-platform-portal-provisioner/telos-provisioner-apply` 다. Recreate 는 겹침을 줄이는 보조 장치다.
- 새 환경의 첫 대조는 로컬 `make provision` 이다(PI-D6). 클러스터 안 프로비저너는 이미 대조된 환경에서 돈다.

## 7. 롤백 (Runbook)

| 상황 | 조치 |
|---|---|
| 새 portal-api 가 Ready 가 안 된다 | Argo CD 앱 `platform-portal-api-mgmt-kr1` 상태와 Pod 이벤트 확인. 앞 digest 로 `values-image.yaml` 을 되돌리는 커밋(portal-api, portal-provisioner 둘 다). 포털이 살아 있으면 포털 롤백 화면으로 같은 일을 한다 |
| 포털 전체가 안 떠 롤백 화면을 못 쓴다 | `telos-gitops-platform` 에서 직접 `values-image.yaml` 되돌림 커밋. 포털은 배포 경로 밖이라 Argo CD 동기화는 포털 없이 돈다 |
| DB 마이그레이션 실패 | Flyway 는 앞으로만 간다. 새 마이그레이션이 실패한 이미지는 기동하지 않으니 이미지를 되돌리고, 반쯤 적용된 스키마는 `flyway_schema_history` 를 보고 손으로 정리한다 |
| 프로비저너만 이상하다 | `portal-provisioner` 만 앞 digest 로 되돌려도 된다. 단 portal-api 와 대조 보고서 모양이 어긋나면 portal-api 가 503 `PROVISIONER_UNAVAILABLE` 로 답한다(버전 어긋남 방어) |

```bash
# 확인 (nhncloud). 먼저 프로필 env 를 읽는다
source ../telos-platform/profiles/nhncloud/env.sh
kubectl --context telos-nhncloud-mgmt-kr1 -n telos-argocd get applications | grep portal
kubectl --context telos-nhncloud-mgmt-kr1 -n app-platform-portal-api get pods
curl -s -o /dev/null -w '%{http_code}\n' https://portal.<도메인>/api/me   # 401 이면 살아 있다
```

## 소스

- `portal-app/Dockerfile`, `portal-app/Jenkinsfile`, `frontend/Dockerfile`, `frontend/Jenkinsfile`, `frontend/nginx/nginx.conf`
- `portal-app/src/main/resources/application*.yml`
- `telos-gitops-platform/apps/{portal-api,portal-provisioner,portal-web}/`
- `telos-platform/pipeline-library/vars/telosPipeline.groovy`
