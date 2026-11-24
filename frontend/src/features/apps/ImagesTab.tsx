import { FileCheck2, ShieldAlert, ShieldCheck } from 'lucide-react'
import type { Schemas } from '@/api/client'
import { useImages } from '@/api/queries'
import { Badge, Button, ErrorView, List, ListRow, ListSkeleton, StateView, Tooltip } from '@/design/components'
import { bytes, relativeTime, shortDigest } from '@/lib/format'
import styles from './ImagesTab.module.css'

type Scope = { team: string; app: string }
type Vulns = Schemas['VulnerabilitiesResponse']

/** 이미지 (image:Read): digest, 태그, 서명·SBOM, 취약점 요약. 조회만 한다 */
export function ImagesTab({ scope }: { scope: Scope }) {
  const images = useImages(scope)
  const items = images.data?.pages.flatMap((p) => p.items) ?? []

  if (images.isPending) return <ListSkeleton rows={4} />
  if (images.isError) return <ErrorView error={images.error} onRetry={() => images.refetch()} compact />
  if (items.length === 0) return <StateView compact emoji="🐳" title="아직 이미지가 없어요" description="첫 빌드가 끝나면 서명된 이미지가 여기에 보여요." />

  return (
    <div className={styles.stack}>
      <List inset>
        {items.map((img) => (
          <ListRow
            key={img.digest}
            testId={`image-${img.digest.slice(7, 19)}`}
            leading={
              <span className={img.signed ? styles.iconSigned : styles.iconUnsigned}>
                {img.signed ? <ShieldCheck size={20} aria-hidden="true" /> : <ShieldAlert size={20} aria-hidden="true" />}
              </span>
            }
            title={<span className="mono">{img.tags[0] ?? shortDigest(img.digest)}</span>}
            description={[shortDigest(img.digest), bytes(img.size), img.pushedAt ? relativeTime(img.pushedAt) : null].filter(Boolean).join(' · ')}
            trailing={
              <span className={styles.badges}>
                <Badge tone={img.signed ? 'positive' : 'warning'}>{img.signed ? '서명됨' : '서명 없음'}</Badge>
                {img.sbom && (
                  <Badge tone="special">
                    <FileCheck2 size={12} aria-hidden="true" />
                    SBOM
                  </Badge>
                )}
                <VulnerabilityBadge v={img.vulnerabilities} />
              </span>
            }
          />
        ))}
      </List>
      {images.hasNextPage && (
        <Button variant="ghost" loading={images.isFetchingNextPage} onClick={() => images.fetchNextPage()}>
          더 보기
        </Button>
      )}
    </div>
  )
}

function VulnerabilityBadge({ v }: { v: Vulns | null }) {
  if (!v) return <Badge tone="neutral">스캔 전</Badge>
  if (v.total === 0) return <Badge tone="positive">취약점 없음</Badge>
  const tone = v.critical > 0 ? 'danger' : v.high > 0 ? 'warning' : 'neutral'
  const label = v.critical > 0 ? `심각 ${v.critical}` : v.high > 0 ? `높음 ${v.high}` : `취약점 ${v.total}`
  return (
    <Tooltip content={`심각 ${v.critical} · 높음 ${v.high} · 중간 ${v.medium} · 낮음 ${v.low}`}>
      <span tabIndex={0}>
        <Badge tone={tone}>{label}</Badge>
      </span>
    </Tooltip>
  )
}
