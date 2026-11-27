import { ApiError, errorMessage } from '@/api/errors'

/**
 * 대조 실행이 거절됐을 때 화면 안내 (계획 provisioner-in-cluster). 코드마다 무엇을 하면 되는지 보인다.
 * - PROVISIONER_DISABLED: 이 포털에 프로비저너가 연결되어 있지 않다(원격 주소 없음). 운영자 로컬 실행으로 한다
 * - PROVISIONER_UNAVAILABLE: 연결은 되어 있는데 닿지 않는다(신원·네트워크). 잠시 뒤 다시, 계속되면 로컬 실행으로 전환한다
 * - RECONCILE_IN_PROGRESS: 다른 적용이 진행 중. 보유자(holder)가 로컬 실행(local:)인지 포털(pod:)인지 보인다
 */
export interface ReconcileErrorView {
  title: string
  body: string
  /** 보유자 원문 (pod:<이름>, local:<사용자>) */
  holder?: string
  /** 로컬에서 대신 실행할 명령 (대상이 테넌트일 때) */
  command?: string
}

const HOLDER = /^(pod|local):[A-Za-z0-9][A-Za-z0-9._@-]{0,62}$/

export function reconcileErrorView(error: unknown, tenant?: string): ReconcileErrorView {
  const command = tenant ? `make provision TARGET=tenants/${tenant} DRY_RUN=false` : undefined
  if (!(error instanceof ApiError)) return { title: '대조를 실행하지 못했어요', body: errorMessage(error) }
  switch (error.code) {
    case 'PROVISIONER_DISABLED':
      return {
        title: '이 포털에는 프로비저너가 연결되어 있지 않아요',
        body: '대조는 운영자가 로컬에서 make provision 으로 실행해요.',
        command,
      }
    case 'PROVISIONER_UNAVAILABLE':
      return {
        title: '프로비저너에 연결하지 못했어요',
        body: '잠시 뒤 다시 시도하세요. 계속되면 운영자가 로컬 실행으로 전환해요(런북: 프로비저너 장애 시 로컬 실행).',
        command,
      }
    case 'RECONCILE_IN_PROGRESS': {
      const raw = error.extensions.holder
      const holder = typeof raw === 'string' && HOLDER.test(raw) ? raw : undefined
      const who = holder?.startsWith('local:') ? `운영자 로컬 실행(${holder.slice('local:'.length)})` : holder ? `포털 프로비저너(${holder.slice('pod:'.length)})` : '다른 실행'
      return { title: '다른 대조 적용이 진행 중이에요', body: `${who}이 적용 중이에요. 끝난 뒤 다시 적용하세요.`, holder }
    }
    default:
      return { title: '대조를 실행하지 못했어요', body: errorMessage(error) }
  }
}
