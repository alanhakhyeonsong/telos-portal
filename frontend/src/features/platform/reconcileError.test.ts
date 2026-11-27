import { describe, expect, it } from 'vitest'
import { ApiError } from '@/api/errors'
import { reconcileErrorView } from './reconcileError'

const problem = (status: number, code: string, extensions: Record<string, unknown> = {}) => new ApiError(status, code, '서버 문장', 'trace', extensions)

describe('reconcileErrorView', () => {
  it('프로비저너가 연결되지 않았으면 로컬 실행 명령을 준다', () => {
    const v = reconcileErrorView(problem(503, 'PROVISIONER_DISABLED'), 'team-a')
    expect(v.title).toContain('연결되어 있지 않아요')
    expect(v.command).toBe('make provision TARGET=tenants/team-a DRY_RUN=false')
  })

  it('닿지 않으면 다시 시도와 로컬 전환을 안내한다', () => {
    const v = reconcileErrorView(problem(503, 'PROVISIONER_UNAVAILABLE'))
    expect(v.title).toBe('프로비저너에 연결하지 못했어요')
    expect(v.body).toContain('로컬 실행으로 전환')
    expect(v.command).toBeUndefined()
  })

  it('진행 중이면 보유자가 로컬인지 포털인지 보인다', () => {
    expect(reconcileErrorView(problem(409, 'RECONCILE_IN_PROGRESS', { holder: 'local:alice' })).body).toContain('운영자 로컬 실행(alice)')
    expect(reconcileErrorView(problem(409, 'RECONCILE_IN_PROGRESS', { holder: 'pod:portal-provisioner-1' })).body).toContain('포털 프로비저너(portal-provisioner-1)')
    // 보유자가 없거나 형식 밖이면 이름을 싣지 않는다
    expect(reconcileErrorView(problem(409, 'RECONCILE_IN_PROGRESS', { holder: '<script>' })).holder).toBeUndefined()
    expect(reconcileErrorView(problem(409, 'RECONCILE_IN_PROGRESS')).body).toContain('다른 실행')
  })

  it('그 밖은 서버 문장을 쓴다', () => {
    expect(reconcileErrorView(problem(403, 'ACCESS_DENIED')).body).toBe('서버 문장')
  })
})
