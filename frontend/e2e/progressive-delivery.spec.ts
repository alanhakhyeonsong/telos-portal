import { expect, test } from '@playwright/test'
import { mockApi } from './mock'

/** 점진 배포 (ADR 0035, 계획 portal-progressive-delivery P4). Rollout 상태·동작·전략 변경은 mock.ts 가 계약 모양대로 흉내 낸다 */

const sha = (c: string) => c.repeat(40)

test('개발자: 카나리 20% 정지에서 다음 단계로 가면 50% 가 된다', async ({ page }) => {
  const recorded = await mockApi(page, 'developer')
  await page.goto('/apps/team-a/canary-web')
  const panel = page.getByTestId('rollout-panel')
  await expect(panel).toContainText('카나리')
  await expect(panel).toContainText('정지 · 확인 대기')
  // 표준 프리셋은 비율 단계 20·50·100 셋이다. 정지(pause)는 세지 않는다 (I5)
  await expect(panel).toContainText('20% 단계 (1/3)')
  await expect(panel.getByTestId('canary-weight')).toHaveAttribute('aria-label', '새 버전 20%, 안정 버전 80%')
  await expect(panel).toContainText(`sha256:${sha('d')}`)
  await expect(panel.getByTestId('traffic-mismatch')).toHaveCount(0)
  await expect(panel.getByTestId('route-not-ready')).toHaveCount(0)

  // 다음 단계(resume)는 확인 창 없이 바로 실행한다
  await panel.getByRole('button', { name: '다음 단계' }).click()
  await expect(page.getByText('다음 단계로 진행했어요')).toBeVisible()
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(panel.getByTestId('canary-weight')).toHaveAttribute('aria-label', '새 버전 50%, 안정 버전 50%')
  await expect(panel).toContainText('50% 단계 (2/3)')
  expect(recorded).toEqual([{ method: 'POST', path: '/api/teams/team-a/apps/canary-web/environments/alpha/rollout/actions', body: { action: 'ADVANCE' } }])

  // 끝까지 진행은 환경과 새 이미지를 밝힌 확인 창을 거친다. 취소하면 보내지 않는다
  await panel.getByRole('button', { name: '끝까지 진행' }).click()
  const confirm = page.getByRole('dialog', { name: '끝까지 진행할까요?' })
  await expect(confirm).toContainText('alpha 의 남은 단계를 건너뛰고')
  await expect(confirm).toContainText(`새 이미지 sha256:${'d'.repeat(12)}`)
  await confirm.getByRole('button', { name: '취소' }).click()
  expect(recorded).toHaveLength(1)
  await panel.getByRole('button', { name: '끝까지 진행' }).click()
  await page.getByRole('dialog').getByRole('button', { name: '끝까지 진행하기' }).click()
  await expect(page.getByText('끝까지 진행했어요')).toBeVisible()
  await expect(panel).toContainText('안정')
  await expect(panel).toContainText('완료 (3/3)')
  expect(recorded.map((r) => r.body)).toEqual([{ action: 'ADVANCE' }, { action: 'PROMOTE_FULL' }])
})

test('개발자: 포털 비율과 라우트 비율이 다르면(trafficMismatch) 경고한다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/canary-drift')
  const warning = page.getByTestId('rollout-panel').getByTestId('traffic-mismatch')
  await expect(warning).toHaveAttribute('role', 'alert')
  await expect(warning).toContainText('포털이 읽은 비율(20%)과 실제 라우트 비율(100%)이 달라요')
})

test('개발자: 카나리 라우트에 canary backendRef 가 없어 멈췄으면(routeNotReady) 동기화 재시작을 안내한다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/canary-stalled')
  const warning = page.getByTestId('rollout-panel').getByTestId('route-not-ready')
  await expect(warning).toHaveAttribute('role', 'alert')
  await expect(warning).toContainText('Git 의 라우트 변경이 아직 반영되지 않아 배포가 멈춰 있어요')
  await expect(warning).toContainText('동기화 재시작을 요청하세요')
})

test('개발자: 블루그린은 미리보기 주소를 새 창으로 열고, 전환하면 안정 상태가 된다', async ({ page }) => {
  const recorded = await mockApi(page, 'developer')
  await page.goto('/apps/team-a/bg-web')
  const panel = page.getByTestId('rollout-panel')
  await expect(panel).toContainText('전환 대기')
  await expect(panel.getByRole('button', { name: '다음 단계' })).toHaveCount(0)
  const preview = panel.getByRole('link', { name: /미리보기 열기/ })
  await expect(preview).toHaveAttribute('href', 'https://bg-web-preview.team-a.apps.telos.internal')
  await expect(preview).toHaveAttribute('rel', 'noopener noreferrer')

  await panel.getByRole('button', { name: '전환', exact: true }).click()
  const confirm = page.getByRole('dialog', { name: '새 버전으로 전환할까요?' })
  await expect(confirm).toContainText('alpha 의 운영 트래픽을 모두')
  await expect(confirm).toContainText(`새 이미지 sha256:${'d'.repeat(12)}`)
  expect(recorded).toEqual([])
  await confirm.getByRole('button', { name: '전환하기' }).click()
  await expect(page.getByText('새 버전으로 전환했어요')).toBeVisible()
  await expect(panel).toContainText('안정')
  await expect(panel.getByRole('button', { name: '전환', exact: true })).toBeDisabled()
  expect(recorded.map((r) => r.body)).toEqual([{ action: 'PROMOTE_FULL' }])
})

test('개발자: 중단은 확인 창을 거치고, 뒤이어 Git 도 되돌리기가 기존 롤백으로 지금 배포 커밋을 보낸다', async ({ page }) => {
  const recorded = await mockApi(page, 'developer')
  await page.goto('/apps/team-a/canary-web')
  // Git 이 정지한 새 커밋을 가리키므로 롤백 기본 대상은 지금 배포다 (RollbackPlanner 와 같은 규칙)
  await expect(page.getByRole('button', { name: 'Git 을 지금 버전으로 되돌리기' })).toBeEnabled()
  const panel = page.getByTestId('rollout-panel')

  await panel.getByRole('button', { name: '중단' }).click()
  const confirm = page.getByRole('dialog', { name: '배포를 중단할까요?' })
  await expect(confirm).toBeVisible()
  await confirm.getByRole('button', { name: '취소' }).click()
  expect(recorded).toEqual([])

  await panel.getByRole('button', { name: '중단' }).click()
  await page.getByRole('dialog').getByRole('button', { name: '중단하기' }).click()
  await expect(panel).toContainText('중단됨')
  const suggestion = panel.getByTestId('rollback-suggestion')
  await expect(suggestion).toContainText('Git 은 아직 새 커밋을 가리켜요')

  await suggestion.getByRole('button', { name: 'Git 도 되돌리기' }).click()
  await expect(page.getByRole('dialog')).toContainText('ccccccc (빌드 #43)')
  await page.getByRole('button', { name: '되돌리기', exact: true }).click()
  await expect(page.getByText(/되돌리는 커밋을 만들었어요/)).toBeVisible()
  expect(recorded).toEqual([
    { method: 'POST', path: '/api/teams/team-a/apps/canary-web/environments/alpha/rollout/actions', body: { action: 'ABORT' } },
    { method: 'POST', path: '/api/teams/team-a/apps/canary-web/environments/alpha/rollback', body: { targetCommitSha: sha('c'), targetBuildNumber: 43 } },
  ])
})

test('개발자: 같은 커밋 재빌드는 기록이 따로이고, 정지 중에도 지금 버전은 운영 빌드다 (I1)', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/canary-rebuild')
  // 지금 배포된 버전은 정지 중인 #17 이 아니라 운영 중인 #16
  await expect(page.getByText('지금 alpha 에 배포된 버전').locator('..')).toContainText('빌드 #16')
  await expect(page.getByTestId('delivery-fffffff-17')).toContainText('배포 중')
  await expect(page.getByTestId('delivery-fffffff-16')).toBeVisible()
  await expect(page.getByTestId('delivery-fffffff-15')).toBeVisible()
  // 상세의 "지금 배포됨" 은 #16 에만 붙는다
  await page.getByTestId('delivery-fffffff-17').click()
  await expect(page.getByRole('dialog')).toContainText('빌드 #17')
  await expect(page.getByRole('dialog').getByText('지금 배포됨')).toHaveCount(0)
  await page.keyboard.press('Escape')
  await page.getByTestId('delivery-fffffff-16').click()
  await expect(page.getByRole('dialog').getByText('지금 배포됨')).toBeVisible()
})

test('개발자: 같은 커밋 재빌드를 중단하면 Git 되돌리기 대상은 운영 중인 빌드(#16)다, 옛 커밋이 아니다 (I2)', async ({ page }) => {
  const recorded = await mockApi(page, 'developer')
  await page.goto('/apps/team-a/canary-rebuild')
  const panel = page.getByTestId('rollout-panel')
  await panel.getByRole('button', { name: '중단' }).click()
  await page.getByRole('dialog').getByRole('button', { name: '중단하기' }).click()
  await expect(panel).toContainText('중단됨')
  // 중단 뒤에는 단계 표기를 숨긴다(Rollouts 가 인덱스를 처음으로 돌린다)
  await expect(panel).not.toContainText('시작 전')
  await expect(panel.getByTestId('rollback-target')).toContainText('fffffff · 빌드 #16')
  await panel.getByRole('button', { name: 'Git 도 되돌리기' }).click()
  await expect(page.getByRole('dialog')).toContainText('fffffff (빌드 #16)')
  await expect(page.getByRole('dialog')).not.toContainText('7777777')
  await page.getByRole('button', { name: '되돌리기', exact: true }).click()
  await expect(page.getByText('fffffff (빌드 #16) 로 되돌리는 커밋을 만들었어요')).toBeVisible()
  expect(recorded.at(-1)).toEqual({
    method: 'POST',
    path: '/api/teams/team-a/apps/canary-rebuild/environments/alpha/rollback',
    body: { targetCommitSha: sha('f'), targetBuildNumber: 16 },
  })
})

test('개발자: 진행 중 배포 기록 상세에도 진행 패널이 읽기 전용으로 보인다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/canary-web')
  await page.getByTestId('delivery-ddddddd-44').click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByTestId('rollout-panel')).toContainText('20% 단계 (1/3)')
  await expect(dialog.getByRole('button', { name: '다음 단계' })).toHaveCount(0)
})

test('조회자: 진행·중단·전략 변경 버튼은 보이되 꺼지고 필요한 권한을 알린다', async ({ page }) => {
  const recorded = await mockApi(page, 'viewer')
  await page.goto('/apps/team-a/canary-web')
  const panel = page.getByTestId('rollout-panel')
  await expect(panel.getByRole('button', { name: '다음 단계' })).toBeDisabled()
  await expect(panel.getByRole('button', { name: '끝까지 진행' })).toBeDisabled()
  await expect(panel.getByRole('button', { name: '중단' })).toBeDisabled()
  await expect(panel.locator('[data-blocked-reason*="deploy:Advance"]')).toHaveCount(2)
  await panel.locator('[data-blocked-reason*="deploy:Abort"]').hover()
  await expect(page.getByRole('tooltip')).toContainText('deploy:Abort')

  await page.getByRole('tab', { name: '설정' }).click()
  await expect(page.getByText('지금 전략')).toContainText('카나리')
  await expect(page.locator('[data-blocked-reason*="app:Configure"]')).toHaveCount(1)
  expect(recorded).toEqual([])
})

test('개발자: 롤링 앱을 블루그린으로 바꾸면 커밋과 쿼터 경고(부족은 경고, 확인 못함은 안내)를 보인다', async ({ page }) => {
  const recorded = await mockApi(page, 'developer')
  await page.goto('/apps/team-a/web?tab=settings')
  await expect(page.getByText('지금 전략')).toContainText('롤링')
  await expect(page.locator('[data-blocked-reason="지금 쓰는 전략이에요"]')).toHaveCount(1)
  await page.getByRole('radio', { name: /블루그린/ }).click()
  await page.getByRole('button', { name: '블루그린으로 바꾸기' }).click()
  const result = page.getByTestId('strategy-result')
  await expect(result).toContainText('블루그린으로 바꾸는 커밋을 만들었어요')
  await expect(result).toContainText('7777777')
  await expect(result.locator('[data-kind="INSUFFICIENT"]')).toContainText('pods 쿼터가 모자라요 (필요 2, 여유 1)')
  await expect(result.locator('[data-kind="UNVERIFIED"]')).toContainText('쿼터 여유를 확인하지 못했어요')
  expect(recorded).toEqual([{ method: 'PUT', path: '/api/teams/team-a/apps/web/strategy', body: { strategy: 'BLUE_GREEN', preset: null, manualGate: null } }])
  // Argo CD 동기화 전에는 옛 전략을 읽는다. 기다리는 동안 선택은 블루그린에 두고, 반영되면 새로고침 없이 바뀐다 (I6)
  await expect(page.getByTestId('strategy-awaiting')).toContainText('블루그린으로 바뀌기를 기다리는 중이에요')
  await expect(page.getByRole('radio', { name: /블루그린/ })).toHaveAttribute('aria-checked', 'true')
  await expect(page.getByText('지금 전략')).toContainText('블루그린', { timeout: 10_000 })
  await expect(page.getByTestId('strategy-awaiting')).toHaveCount(0)
  await expect(page.getByRole('radio', { name: /블루그린/ })).toHaveAttribute('aria-checked', 'true')
})

test('개발자: 카나리는 단계 프리셋과 정지 여부를 함께 보내고 PR 링크를 준다', async ({ page }) => {
  const recorded = await mockApi(page, 'developer')
  await page.goto('/apps/team-a/web?tab=settings')
  await page.getByRole('radio', { name: /카나리/ }).click()
  await page.getByRole('radio', { name: '빠르게 50% → 100%' }).click()
  await page.getByRole('switch', { name: '단계마다 멈추기' }).click()
  await page.getByRole('button', { name: '카나리로 바꾸기' }).click()
  await expect(page.getByTestId('strategy-result').getByRole('link', { name: 'PR 열기' })).toHaveAttribute('rel', 'noopener noreferrer')
  expect(recorded[0]?.body).toEqual({ strategy: 'CANARY', preset: 'FAST', manualGate: false })
})

test('개발자: worker 앱은 점진 배포를 서버가 거절하고, 사유와 함께 블루그린·카나리가 꺼진다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/worker?tab=settings')
  await page.getByRole('radio', { name: /카나리/ }).click()
  await page.getByRole('button', { name: '카나리로 바꾸기' }).click()
  await expect(page.getByRole('alert')).toContainText('service 워크로드만')
  await expect(page.getByRole('radio', { name: /블루그린/ })).toBeDisabled()
  await expect(page.getByRole('radio', { name: /카나리/ })).toBeDisabled()
})

test('개발자: 롤링 전환 전에 이전 버전 Pod 가 남아 있으면 서버가 거절하고, 잠시 뒤 다시 시도하라고 안내한다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/canary-settling?tab=settings')
  await page.getByRole('radio', { name: /롤링/ }).click()
  await page.getByRole('button', { name: '롤링으로 바꾸기' }).click()
  await expect(page.getByRole('alert')).toContainText('30초')
  await expect(page.getByRole('alert')).toContainText('canary-settling-7bd8f75748')
})

test('개발자: 진행 중인 앱은 전략을 바꿀 수 없다', async ({ page }) => {
  await mockApi(page, 'developer')
  await page.goto('/apps/team-a/canary-web?tab=settings')
  await expect(page.getByText('지금 전략')).toContainText('카나리')
  await page.getByRole('radio', { name: /롤링/ }).click()
  await expect(page.locator('[data-blocked-reason*="배포가 진행 중"]')).toHaveCount(1)
})
