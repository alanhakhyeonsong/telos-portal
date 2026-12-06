import { expect, test } from '@playwright/test'
import { mockApi } from './mock'

/** 역할별 화면 (design.md §3.13.5 숨김·비활성 규칙). 메뉴 숨김·버튼 비활성은 보안 통제가 아니라 화면 규칙이다 */

test('로그인 전에는 로그인 화면이다 @mobile', async ({ page }) => {
  await mockApi(page, null)
  await page.goto('/apps/team-a/web')
  await expect(page.getByRole('heading', { name: /Telos 하나로/ })).toBeVisible()
  await expect(page.getByRole('button', { name: '로그인' })).toBeVisible()
})

test('개발자: 앱 목록 → 상세, 롤백·빌드 실행은 켜지고 저장소 연결·운영 메뉴는 없다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/')
  await expect(page.getByRole('heading', { name: '앱', exact: true })).toBeVisible()
  await expect(page.getByTestId('app-row-team-a-web')).toBeVisible()
  await expect(page.getByRole('link', { name: '저장소 연결' })).toHaveCount(0)
  await expect(page.getByRole('link', { name: '테넌트·대조' })).toHaveCount(0)

  await page.getByTestId('app-row-team-a-web').click()
  await expect(page.getByRole('heading', { name: 'web' })).toBeVisible()
  await expect(page.getByText('지금 alpha 에 배포된 버전')).toBeVisible()
  await expect(page.getByRole('button', { name: '이전 정상 버전으로 되돌리기' })).toBeEnabled()

  await page.getByRole('tab', { name: '빌드' }).click()
  await expect(page.getByRole('button', { name: '빌드 실행' })).toBeEnabled()
  await expect(page.getByTestId('build-42').getByRole('button', { name: '중단' })).toBeEnabled()
})

test('개발자: prod 는 롤백 권한이 없어 버튼이 꺼지고 사유를 보인다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/web?env=prod')
  await expect(page.getByText('prod 에 배포 기록이 없어요')).toBeVisible()
  await page.goto('/apps/team-a/web?env=alpha')
  await expect(page.getByRole('button', { name: '이전 정상 버전으로 되돌리기' })).toBeEnabled()
})

test('조회자: 버튼은 보이되 꺼지고, 툴팁에 필요한 권한이 있다. 로그 버튼도 꺼진다', async ({ page }) => {
  await mockApi(page, 'viewer')
  await page.goto('/apps/team-a/web')
  const rollback = page.getByRole('button', { name: '이전 정상 버전으로 되돌리기' })
  await expect(rollback).toBeDisabled()
  await expect(page.locator('[data-blocked-reason*="deploy:Rollback"]')).toHaveCount(1)

  await page.getByRole('tab', { name: '빌드' }).click()
  await expect(page.getByRole('button', { name: '빌드 실행' })).toBeDisabled()
  await page.locator('[data-blocked-reason*="build:Run"]').hover()
  await expect(page.getByRole('tooltip')).toContainText('build:Run')

  await page.getByRole('tab', { name: '런타임' }).click()
  await expect(page.getByTestId('pod-web-7d9c-abcde').getByRole('button', { name: '로그' })).toBeDisabled()
})

test('개발자: 배포 기록 상세는 이미지 단계(digest, 서명)를 보인다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/web')
  await page.getByRole('button', { name: '자세히' }).click()
  await expect(page.getByRole('dialog')).toContainText('서명됨')
  await expect(page.getByText('Unexpected Application Error')).toHaveCount(0)
})

test('개발자: 롤백은 확인 창을 거쳐 이전 DEPLOYED 기록의 커밋·빌드 번호를 보낸다', async ({ page }) => {
  const recorded = await mockApi(page, 'developer')
  await page.goto('/apps/team-a/web')
  await page.getByRole('button', { name: '이전 정상 버전으로 되돌리기' }).click()
  await expect(page.getByRole('dialog')).toContainText('aaaaaaa (빌드 #39)')
  await page.getByRole('button', { name: '되돌리기', exact: true }).click()
  await expect(page.getByText('aaaaaaa (빌드 #39) 로 되돌리는 커밋을 만들었어요')).toBeVisible()
  expect(recorded).toEqual([
    { method: 'POST', path: '/api/teams/team-a/apps/web/environments/alpha/rollback', body: { targetCommitSha: 'a'.repeat(40), targetBuildNumber: 39 } },
  ])
})

test('개발자: 빌드 실행은 큐를 기다린 뒤 로그를 연다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/web?tab=builds')
  await page.getByRole('button', { name: '빌드 실행' }).click()
  await expect(page.getByRole('dialog', { name: '빌드 #43 로그' })).toBeVisible()
  await expect(page.getByTestId('log-output')).toContainText('Started')
})

test('개발자: 첫 빌드 전 앱도 목록에 보이고, 배포 탭은 배포 전 안내와 꺼진 롤백, 빌드 탭에서 첫 빌드를 건다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps')
  const row = page.getByTestId('app-row-team-a-gopher-api')
  await expect(row).toContainText('아직 배포 전이에요')
  await expect(row).toContainText('alpha')
  await row.click()
  await expect(page.getByRole('heading', { name: 'gopher-api' })).toBeVisible()
  await expect(page.getByText('alpha 에 아직 배포 전이에요')).toBeVisible()
  await expect(page.locator('[data-blocked-reason="아직 배포된 버전이 없어요"]')).toHaveCount(1)
  await page.getByRole('button', { name: '빌드 탭에서 첫 빌드' }).click()
  await page.getByRole('button', { name: '빌드 실행' }).click()
  await expect(page.getByRole('dialog', { name: '빌드 #43 로그' })).toBeVisible()
})

test('팀 관리자: 저장소 연결을 단계별로 마치고 PR 을 연다', async ({ page }) => {
  const recorded = await mockApi(page, 'team-admin')
  await page.goto('/apps')
  await page.getByRole('link', { name: '저장소 연결' }).first().click()
  await expect(page.getByRole('heading', { name: '어떤 저장소를 연결할까요?' })).toBeVisible()
  await page.getByRole('button', { name: '다음' }).click()
  await expect(page.getByText('GitHub 저장소 주소 형식이 아니에요')).toBeVisible()
  await page.getByLabel('GitHub 저장소').fill('https://github.com/o/Order_API.git')
  await page.getByRole('button', { name: '다음' }).click()
  await expect(page.getByLabel('앱 이름')).toHaveValue('order-api')
  await page.getByRole('button', { name: '다음' }).click()
  await page.getByLabel('컨테이너 포트').fill('80')
  await page.getByRole('button', { name: '다음' }).click()
  await expect(page.getByText('1024 부터 65535 사이로 정해 주세요')).toBeVisible()
  await page.getByLabel('컨테이너 포트').fill('9000')
  await page.getByRole('button', { name: '다음' }).click()
  await page.getByRole('button', { name: '연결 PR 열기' }).click()
  await expect(page.getByRole('heading', { name: '연결 PR 을 열었어요' })).toBeVisible()
  expect(recorded[0]).toEqual({
    method: 'POST',
    path: '/api/teams/team-a/apps',
    body: { app: 'order-api', sourceRepository: 'o/Order_API', environments: [], workloadType: 'SERVICE', containerPort: 9000, autoDeploy: true },
  })
  await page.getByRole('button', { name: '연결 상태 보기' }).click()
  await expect(page.getByRole('button', { name: '연결 마무리하기' })).toBeEnabled()
})

test('운영자: 운영 메뉴만 있고, 점검 결과를 본 뒤 적용한다', async ({ page }) => {
  const recorded = await mockApi(page, 'operator')
  await page.goto('/apps')
  await expect(page.getByText('운영자 계정은 팀 앱 대신 운영 메뉴를 써요.')).toBeVisible()
  await page.getByRole('link', { name: '테넌트·대조' }).first().click()
  await expect(page.getByTestId('tenant-team-a')).toBeVisible()
  await page.getByTestId('tenant-team-a').getByRole('button', { name: '점검' }).click()
  await expect(page.getByRole('dialog')).toContainText('바뀔 것이 있어요')
  await expect(page.getByRole('dialog')).toContainText('레지스트리')
  await page.getByRole('button', { name: '이대로 적용하기' }).click()
  await page.getByRole('dialog').getByRole('button', { name: '적용', exact: true }).click()
  await expect(page.getByRole('dialog')).toContainText('원하는 상태로 맞췄어요')
  expect(recorded.map((r) => r.path)).toEqual(['/api/platform/tenants/team-a/reconcile', '/api/platform/tenants/team-a/reconcile'])
})

test('팀 사용자는 운영 화면도, 다른 팀 앱도 존재를 알 수 없다 @mobile', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/platform')
  await expect(page.getByRole('heading', { name: '찾는 화면이 없어요' })).toBeVisible()
  await page.goto('/apps/team-b/web')
  await expect(page.getByRole('heading', { name: '앱을 찾을 수 없어요' })).toBeVisible()
})

test('좁은 화면에서도 가로로 넘치지 않는다 @mobile', async ({ page }) => {
  await mockApi(page, 'developer')
  for (const path of ['/apps', '/apps/team-a/web', '/apps/team-a/web?tab=runtime', '/apps/team-a/web?env=alpha&tab=observe', '/apps/team-a/canary-web', '/apps/team-a/bg-web?tab=settings']) {
    await page.goto(path)
    await page.waitForLoadState('networkidle')
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
    expect(overflow, path).toBeLessThanOrEqual(0)
  }
})

test('조회자: 구성원 메뉴에서 팀의 역할별 구성원과 제한 정책을 본다 @mobile', async ({ page }) => {
  await mockApi(page, 'viewer')
  await page.goto('/apps')
  await page.getByRole('link', { name: '구성원' }).first().click()
  await expect(page).toHaveURL(/\/teams\/team-a\/members$/)
  await expect(page.getByRole('heading', { name: /팀 관리자/ })).toBeVisible()
  await expect(page.getByTestId('member-USER-dev')).toContainText('제한 no-prod-logs')
  await expect(page.getByTestId('member-GROUP-tenant-team-a')).toContainText('팀 전원')
})

test('운영자에게는 구성원 메뉴가 없고, 다른 팀 구성원 주소는 찾을 수 없다', async ({ page }) => {
  await mockApi(page, 'operator')
  await page.goto('/platform')
  await expect(page.getByTestId('tenant-team-a')).toBeVisible()
  await expect(page.getByRole('link', { name: '구성원' })).toHaveCount(0)
  await page.goto('/teams/team-a/members')
  await expect(page.getByRole('heading', { name: '찾는 화면이 없어요' })).toBeVisible()
})

test('조회자: 관측 탭에서 지표·알림은 보이고 로그·트레이스는 권한 사유를 보인다', async ({ page }) => {
  await mockApi(page, 'viewer')
  await page.goto('/apps/team-a/web?env=alpha&tab=observe')
  await expect(page.getByTestId('panel-cpu')).toBeVisible()
  await expect(page.getByTestId('panel-cpu').locator('svg').first()).toBeVisible()
  await expect(page.getByText('KubePodCrashLooping')).toBeVisible()
  await expect(page.getByText('로그를 볼 권한이 없어요')).toBeVisible()
  await expect(page.getByText('트레이스를 볼 권한이 없어요')).toBeVisible()
})

test('개발자: 로그에서 traceId 로 트레이스 워터폴로 넘어간다', async ({ page }) => {
  const recorded = await mockApi(page, 'developer')
  await page.goto('/apps/team-a/web?env=alpha&tab=observe')
  const logs = page.getByTestId('observe-logs')
  await expect(logs).toContainText('payment failed')
  await page.getByRole('textbox', { name: '키워드' }).fill('payment')
  await page.getByRole('button', { name: '검색' }).click()
  await logs.getByRole('button', { name: '트레이스' }).first().click()
  await expect(page.getByRole('dialog')).toContainText('http post /api/pay')
  await expect(page.getByRole('dialog')).toContainText('다른 범위 스팬 1개는 숨김')
  expect(recorded).toEqual([])
})

test('개발자: 배포 기록 상세에 전후 비교가 있고 나빠진 신호를 표시한다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/web?env=alpha')
  await page.getByRole('button', { name: '자세히' }).first().click()
  const comparison = page.getByTestId('delivery-comparison')
  await expect(comparison).toContainText('5xx 비율')
  await expect(comparison).toContainText('나빠짐')
})

test('개발자: 런타임 조회 연결이 없는 환경은 권한 문제가 아니라 사유를 보인다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/web?env=prod&tab=runtime')
  await expect(page.getByText('prod 는 포털에서 런타임을 조회하지 않아요')).toBeVisible()
})

test('개발자: 다른 앱 빌드가 함께 배포하는 앱은 빌드 번호에 그 앱 이름을 붙이고, 빌드 탭은 그 앱으로 안내한다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/web-sidecar')
  await expect(page.getByRole('heading', { name: 'web-sidecar' })).toBeVisible()
  await expect(page.getByText(/web 빌드 #\d+/).first()).toBeVisible()

  await page.getByRole('tab', { name: '빌드' }).click()
  await expect(page.getByText('web 빌드가 함께 배포해요')).toBeVisible()
  await expect(page.getByRole('button', { name: '빌드 실행' })).toHaveCount(0)
  await page.getByRole('button', { name: 'web 빌드로 가기' }).click()
  await expect(page.getByRole('heading', { name: 'web', exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: '빌드 실행' })).toBeEnabled()
})
