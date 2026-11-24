import { CircleAlert, CircleCheck } from 'lucide-react'
import { createContext, useCallback, useContext, useMemo, useRef, useState, type ReactNode } from 'react'
import styles from './Toast.module.css'

type ToastTone = 'success' | 'error' | 'info'
interface ToastItem {
  id: number
  tone: ToastTone
  message: ReactNode
}

const ToastContext = createContext<((message: ReactNode, tone?: ToastTone) => void) | null>(null)

/** 화면 아래 잠깐 뜨는 알림. 같은 때 셋까지 */
export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([])
  const seq = useRef(0)
  const show = useCallback((message: ReactNode, tone: ToastTone = 'info') => {
    const id = ++seq.current
    setItems((list) => [...list.slice(-2), { id, tone, message }])
    window.setTimeout(() => setItems((list) => list.filter((t) => t.id !== id)), 3600)
  }, [])
  const value = useMemo(() => show, [show])
  return (
    <ToastContext.Provider value={value}>
      {children}
      <div className={styles.stack} role="status" aria-live="polite">
        {items.map((t) => (
          <div key={t.id} className={styles.toast} data-tone={t.tone}>
            {t.tone === 'success' && <CircleCheck size={20} className={styles.success} aria-hidden="true" />}
            {t.tone === 'error' && <CircleAlert size={20} className={styles.error} aria-hidden="true" />}
            <span>{t.message}</span>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  )
}

export function useToast() {
  const show = useContext(ToastContext)
  if (!show) throw new Error('ToastProvider 안에서만 쓴다')
  return show
}
