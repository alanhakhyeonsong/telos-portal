import { ArrowRight, GitBranch, Rocket, ShieldCheck } from 'lucide-react'
import { login } from '@/auth/session'
import { Button } from '@/design/components'
import styles from './LoginPage.module.css'

const FEATURES = [
  { icon: GitBranch, title: '저장소 연결부터', text: '소스 저장소를 고르면 빌드와 배포 경로가 만들어져요' },
  { icon: Rocket, title: '배포를 한눈에', text: '커밋 하나가 환경에 닿기까지 단계별로 따라가요' },
  { icon: ShieldCheck, title: '안전하게 되돌리기', text: '이전 정상 버전으로 한 번에 되돌릴 수 있어요' },
]

export function LoginPage({ expired }: { expired?: boolean }) {
  return (
    <main className={styles.page}>
      <div className={styles.panel}>
        <div className={styles.logo} aria-hidden="true">
          T
        </div>
        <h1 className={styles.title}>
          코드에서 운영까지,
          <br />
          Telos 하나로
        </h1>
        <p className={styles.subtitle}>
          {expired ? '로그인이 끝났어요. 다시 로그인하면 보던 화면으로 돌아가요.' : '회사 계정으로 로그인하면 내 팀의 앱을 바로 볼 수 있어요.'}
        </p>
        <ul className={styles.features}>
          {FEATURES.map(({ icon: Icon, title, text }) => (
            <li key={title}>
              <span className={styles.featureIcon}>
                <Icon size={20} aria-hidden="true" />
              </span>
              <span>
                <strong>{title}</strong>
                <span>{text}</span>
              </span>
            </li>
          ))}
        </ul>
        <Button size="lg" full onClick={() => login()} icon={undefined}>
          로그인
          <ArrowRight size={18} aria-hidden="true" />
        </Button>
      </div>
    </main>
  )
}
