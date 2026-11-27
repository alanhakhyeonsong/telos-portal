import { expect, test, type Page } from '@playwright/test'
import { mockApi } from './mock'

/** 팀 등록 (ADR 0032, 계획 portal-tenant-registration P4). API 는 mock.ts 가 계약 모양대로 흉내 낸다 */

async function fillValid(page: Page, id: string) {
  await page.getByLabel('팀 ID').fill(id)
  await page.getByLabel('표시 이름').fill('주문 팀')
  await page.getByRole('textbox', { name: 'team-admin 1' }).fill('kim')
  await page.getByLabel('등록 사유').fill('주문 서비스 이관')
}

test('운영자: 목록에 등록 상태 배지, 등록 중 PR 링크, 저장소 없음이 보인다', async ({ page }) => {
  await mockApi(page, 'operator')
  await page.goto('/platform')
  const ready = page.getByTestId('tenant-team-a')
  await expect(ready).toContainText('운영')
  await expect(ready.getByRole('link', { name: '등록 상태' })).toHaveCount(0)
  await expect(ready.getByRole('button', { name: '점검' })).toBeVisible()

  const preparing = page.getByTestId('tenant-team-new')
  await expect(preparing).toContainText('준비 중')
  await expect(preparing).toContainText('저장소 없음')
  await expect(preparing.getByRole('link', { name: '등록 상태' })).toHaveAttribute('href', '/platform/tenants/team-new/registration')

  const registering = page.getByTestId('tenant-team-order')
  await expect(registering).toContainText('등록 중')
  const pr = registering.getByRole('link', { name: 'PR' })
  await expect(pr).toHaveAttribute('href', 'https://github.com/o/telos-gitops/pull/12')
  await expect(pr).toHaveAttribute('target', '_blank')
  await expect(pr).toHaveAttribute('rel', 'noopener noreferrer')
  // 카탈로그에 아직 없는 팀은 대조할 수 없다
  await expect(registering.getByRole('button', { name: '점검' })).toHaveCount(0)
  await expect(page.getByText('플랫폼 카탈로그를 읽지 못했어요')).toHaveCount(0)
})

test('운영자: 카탈로그를 읽지 못하면 목록은 보이고 안내가 붙는다', async ({ page }) => {
  await mockApi(page, 'operator', { catalogUnavailable: true })
  await page.goto('/platform')
  await expect(page.getByTestId('tenant-team-a')).toBeVisible()
  await expect(page.getByText('플랫폼 카탈로그를 읽지 못했어요')).toBeVisible()
})

test('platform:RegisterTenant 가 없으면 팀 등록 버튼은 꺼지고 사유를 보이며, 주소로 와도 등록할 수 없다', async ({ page }) => {
  await mockApi(page, 'operator', { platformActions: ['platform:Read', 'platform:Reconcile'] })
  await page.goto('/platform')
  await expect(page.getByTestId('tenant-team-a')).toBeVisible()
  await expect(page.getByRole('button', { name: '팀 등록' })).toBeDisabled()
  const blocked = page.locator('[data-blocked-reason*="platform:RegisterTenant"]')
  await expect(blocked).toHaveCount(1)
  await blocked.hover()
  await expect(page.getByRole('tooltip')).toContainText('platform:RegisterTenant')
  await page.goto('/platform/tenants/new')
  await expect(page.getByRole('heading', { name: '팀을 등록할 권한이 없어요' })).toBeVisible()
})

test('팀 사용자는 등록 화면도 등록 상태도 존재를 알 수 없다', async ({ page }) => {
  await mockApi(page, 'team-admin')
  await page.goto('/platform/tenants/new')
  await expect(page.getByRole('heading', { name: '찾는 화면이 없어요' })).toBeVisible()
  await page.goto('/platform/tenants/team-new/registration')
  await expect(page.getByRole('heading', { name: '찾는 화면이 없어요' })).toBeVisible()
})

test('운영자: 입력 검사 뒤 등록하면 등록 상태 화면으로 간다', async ({ page }) => {
  const recorded = await mockApi(page, 'operator')
  await page.goto('/platform')
  await expect(page.getByRole('button', { name: '팀 등록' })).toBeEnabled()
  await page.getByRole('button', { name: '팀 등록' }).click()
  await expect(page.getByRole('heading', { name: '팀 등록' })).toBeVisible()
  await expect(page.getByText('팀 ID 는 나중에 바꿀 수 없어요')).toBeVisible()
  await expect(page.getByLabel('빌드 쿼터')).toContainText('small · Pod 2, CPU 2, 메모리 3Gi (상한 5Gi)')

  // 입력하는 동안 ID 규칙을 알려 준다
  await page.getByLabel('팀 ID').fill('platform')
  await expect(page.getByText('platform 과 telos- 로 시작하는 이름은 플랫폼이 써서 쓸 수 없어요')).toBeVisible()
  await page.getByLabel('팀 ID').fill('team-')
  await expect(page.getByText(/하이픈으로 끝날 수 없어요/)).toBeVisible()

  // 빈 칸으로 제출하면 보내지 않고 칸마다 알린다
  await page.getByRole('button', { name: '등록 PR 열기' }).click()
  await expect(page.getByText('표시 이름을 입력해 주세요')).toBeVisible()
  await expect(page.getByText('사용자 이름을 입력해 주세요')).toBeVisible()
  await expect(page.getByText(/등록 사유를 적어 주세요/)).toBeVisible()
  expect(recorded).toEqual([])

  await fillValid(page, 'team-pay')
  await expect(page.getByText('telos-gitops-team-pay')).toBeVisible()
  await page.getByLabel('beta-kr1').check()
  await page.getByLabel('빌드 쿼터').selectOption('medium')
  await page.getByRole('button', { name: 'team-admin 추가' }).click()
  await page.getByRole('textbox', { name: 'team-admin 2' }).fill('lee')
  await page.getByRole('button', { name: '등록 PR 열기' }).click()

  await expect(page).toHaveURL(/\/platform\/tenants\/team-pay\/registration$/)
  expect(recorded).toEqual([
    {
      method: 'POST',
      path: '/api/platform/tenants',
      body: { id: 'team-pay', displayName: '주문 팀', quotaPreset: 'medium', targetClusters: ['beta-kr1'], gitopsRepository: true, teamAdmins: ['kim', 'lee'], reason: '주문 서비스 이관' },
    },
  ])
})

test('운영자: 400 필드 오류를 해당 칸에 보인다', async ({ page }) => {
  await mockApi(page, 'operator')
  await page.goto('/platform/tenants/new')
  await fillValid(page, 'team-bad')
  await page.getByRole('switch', { name: '팀 GitOps 저장소 사용' }).click()
  await expect(page.getByText('저장소 없이 등록하면 앱 배포 프로젝트가 만들어지지 않아요')).toBeVisible()
  await page.getByRole('button', { name: '등록 PR 열기' }).click()
  await expect(page.getByText('표시 이름은 64자 이하여야 합니다')).toBeVisible()
  await expect(page.getByRole('textbox', { name: 'team-admin 1' })).toHaveAttribute('aria-invalid', 'true')
  await expect(page.getByText('Keycloak 사용자 이름 형식이 아닙니다')).toBeVisible()
  // 고친 칸의 서버 오류는 사라진다
  await page.getByLabel('표시 이름').fill('결제 팀')
  await expect(page.getByText('표시 이름은 64자 이하여야 합니다')).toHaveCount(0)
  await expect(page).toHaveURL(/\/platform\/tenants\/new$/)
})

test('운영자: 409 거절은 이유와 링크(열린 PR, 겹치는 팀)를 보인다', async ({ page }) => {
  await mockApi(page, 'operator')
  await page.goto('/platform/tenants/new')
  await fillValid(page, 'team-order')
  await page.getByRole('button', { name: '등록 PR 열기' }).click()
  const alert = page.locator('[data-code="REGISTRATION_IN_PROGRESS"]')
  await expect(alert).toContainText('이 팀의 등록 PR 이 이미 열려 있어요')
  await expect(alert.getByRole('link', { name: /열린 등록 PR 보기/ })).toHaveAttribute('href', 'https://github.com/o/telos-gitops/pull/12')
  await expect(alert.getByRole('link', { name: 'team-order 등록 상태 보기' })).toHaveAttribute('href', '/platform/tenants/team-order/registration')
  await expect(alert).toContainText('문의 번호 trace-e2e')

  await page.getByLabel('팀 ID').fill('team-a-api')
  await page.getByRole('button', { name: '등록 PR 열기' }).click()
  const conflict = page.locator('[data-code="TENANT_ID_CONFLICT"]')
  await expect(conflict).toContainText('다른 팀 ID 와 겹쳐요')
  await expect(conflict.getByRole('link', { name: '겹치는 팀 team-a 보기' })).toBeVisible()

  await page.getByLabel('팀 ID').fill('team-nogit')
  await page.getByRole('button', { name: '등록 PR 열기' }).click()
  await expect(page.locator('[data-code="CATALOG_WRITE_UNAVAILABLE"]')).toContainText('포털 GitHub App 을 telos-gitops 저장소에 설치하면')
})

test('운영자: 등록 상태는 단계별 상태와 할 일(체크 항목, 링크, 명령)을 보인다', async ({ page, context }) => {
  await context.grantPermissions(['clipboard-read', 'clipboard-write'])
  await mockApi(page, 'operator')
  await page.goto('/platform')
  await page.getByTestId('tenant-team-new').getByRole('link', { name: '등록 상태' }).click()
  await expect(page.getByRole('heading', { name: 'team-new 등록' })).toBeVisible()
  await expect(page.getByRole('status').filter({ hasText: '준비 중' })).toBeVisible()
  await expect(page.getByTestId('registration-pr')).toContainText('#11')
  await expect(page.getByTestId('registration-pr')).toContainText('병합됨')

  const order = await page.locator('[data-testid^="step-"]').evaluateAll((els) => els.map((e) => `${e.getAttribute('data-testid')}:${e.getAttribute('data-status')}`))
  expect(order).toEqual([
    'step-CATALOG_PR:DONE',
    'step-BUILD_AREA:WAITING',
    'step-DEPLOY_PROJECT:DONE',
    'step-GITOPS_REPOSITORY:ACTION_REQUIRED',
    'step-RECONCILE:UNKNOWN',
    'step-TEAM_ADMINS:MANUAL',
  ])
  await expect(page.getByTestId('step-BUILD_AREA')).toContainText('자동 진행 중')
  await expect(page.getByTestId('step-BUILD_AREA')).toContainText('Argo CD 동기화 대기')

  const repo = page.getByTestId('step-GITOPS_REPOSITORY')
  await expect(repo).toContainText('할 일 있음')
  await expect(repo.getByRole('list', { name: 'GitOps 저장소 직접 할 일' })).toContainText('저장소 telos-gitops-team-new 생성')
  const install = repo.getByRole('link', { name: /포털 App 설치/ })
  await expect(install).toHaveAttribute('href', 'https://github.com/apps/telos-portal/installations/new')
  await expect(install).toHaveAttribute('target', '_blank')

  const reconcile = page.getByTestId('step-RECONCILE')
  await expect(reconcile).toContainText('확인 불가')
  await expect(reconcile.locator('code')).toHaveText('make provision TARGET=tenants/team-new DRY_RUN=false')
  // 프로비저너가 없는 포털은 적용 버튼 대신 로컬 명령만 있다 (TR-b)
  await expect(reconcile.getByRole('button', { name: '포털에서 대조 적용' })).toHaveCount(0)
  await reconcile.getByRole('button', { name: '로컬 대조 적용 명령 복사' }).click()
  await expect(page.getByText('명령을 복사했어요')).toBeVisible()
  expect(await page.evaluate(() => navigator.clipboard.readText())).toBe('make provision TARGET=tenants/team-new DRY_RUN=false')

  await expect(page.getByTestId('step-TEAM_ADMINS')).toContainText('직접 확인')
  await expect(page.getByTestId('step-TEAM_ADMINS')).toContainText('Keycloak 그룹 tenant-team-new 에 kim 추가')
  await expect(page.getByText('30초마다 자동으로 다시 확인해요')).toBeVisible()
  await expect(page.getByRole('button', { name: '새로 고침' })).toBeEnabled()
})

test('운영자: 닫힌 등록 PR 은 실패와 다시 등록, 없는 팀은 안내를 보인다', async ({ page }) => {
  await mockApi(page, 'operator')
  await page.goto('/platform/tenants/team-closed/registration')
  await expect(page.getByRole('status').filter({ hasText: '등록 실패' })).toBeVisible()
  await expect(page.getByTestId('step-CATALOG_PR')).toHaveAttribute('data-status', 'FAILED')
  await expect(page.getByTestId('step-DEPLOY_PROJECT')).toContainText('해당 없음')
  await expect(page.getByTestId('step-BUILD_AREA')).toContainText('대기')
  await expect(page.getByText('30초마다 자동으로 다시 확인해요')).toHaveCount(0)
  await page.getByRole('button', { name: '다시 등록' }).click()
  await expect(page).toHaveURL(/\/platform\/tenants\/new$/)

  await page.goto('/platform/tenants/team-ghost/registration')
  await expect(page.getByRole('heading', { name: '등록 기록이 없는 팀이에요' })).toBeVisible()
})

test('등록 화면은 좁은 화면에서도 가로로 넘치지 않는다 @mobile', async ({ page }) => {
  await mockApi(page, 'operator')
  for (const path of ['/platform', '/platform/tenants/new', '/platform/tenants/team-new/registration']) {
    await page.goto(path)
    await page.waitForLoadState('networkidle')
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
    expect(overflow, path).toBeLessThanOrEqual(0)
  }
})

test('운영자: 5단계 대조에 바뀔 것이 있으면 포털에서 확인 뒤 적용하고 결과를 본다 (TR-b)', async ({ page }) => {
  const recorded = await mockApi(page, 'operator')
  await page.goto('/platform/tenants/team-apply/registration')
  const reconcile = page.getByTestId('step-RECONCILE')
  await expect(reconcile).toHaveAttribute('data-status', 'ACTION_REQUIRED')
  // 프로비저너 장애 때 쓰는 로컬 명령도 함께 보인다
  await expect(reconcile.locator('code')).toHaveText('make provision TARGET=tenants/team-apply DRY_RUN=false')
  await reconcile.getByRole('button', { name: '포털에서 대조 적용' }).click()
  const dialog = page.getByRole('dialog', { name: '대조를 적용할까요?' })
  await expect(dialog).toContainText('team-apply')
  await dialog.getByRole('button', { name: '적용', exact: true }).click()
  await expect(page.getByRole('dialog', { name: '바뀔 것이 있어요' }).or(page.getByRole('dialog', { name: '원하는 상태로 맞췄어요' }))).toBeVisible()
  await expect(page.getByText('robot 권한')).toBeVisible()
  expect(recorded.map((r) => `${r.method} ${r.path}`)).toEqual(['POST /api/platform/tenants/team-apply/reconcile'])
})

test('platform:Reconcile 이 없으면 5단계 적용 버튼은 보이되 꺼지고 사유를 보인다 (TR-b)', async ({ page }) => {
  const recorded = await mockApi(page, 'operator', { platformActions: ['platform:Read'] })
  await page.goto('/platform/tenants/team-apply/registration')
  const button = page.getByTestId('step-RECONCILE').getByRole('button', { name: '포털에서 대조 적용' })
  await expect(button).toBeVisible()
  await expect(button).toBeDisabled()
  await expect(page.getByTestId('step-RECONCILE').locator('[data-blocked-reason]')).toHaveAttribute('data-blocked-reason', /platform:Reconcile/)
  expect(recorded).toEqual([])
})

test('운영자: 다른 적용이 진행 중이면 보유자를, 프로비저너가 닿지 않으면 로컬 전환 안내를 보인다', async ({ page }) => {
  await mockApi(page, 'operator')
  await page.goto('/platform/tenants/team-busy/registration')
  await page.getByTestId('step-RECONCILE').getByRole('button', { name: '포털에서 대조 적용' }).click()
  await page.getByRole('dialog', { name: '대조를 적용할까요?' }).getByRole('button', { name: '적용', exact: true }).click()
  const busy = page.getByTestId('reconcile-error')
  await expect(busy).toContainText('다른 대조 적용이 진행 중이에요')
  await expect(busy).toContainText('운영자 로컬 실행(alice)')

  await page.goto('/platform/tenants/team-down/registration')
  await page.getByTestId('step-RECONCILE').getByRole('button', { name: '포털에서 대조 적용' }).click()
  await page.getByRole('dialog', { name: '대조를 적용할까요?' }).getByRole('button', { name: '적용', exact: true }).click()
  const down = page.getByTestId('reconcile-error')
  await expect(down).toContainText('프로비저너에 연결하지 못했어요')
  await expect(down).toContainText('make provision TARGET=tenants/team-down DRY_RUN=false')
})
