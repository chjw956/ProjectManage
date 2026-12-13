import type { EvidenceItemResponse } from '@/api/generated/model'
import { EVIDENCE_STATUS_COLOR, EVIDENCE_STATUS_LABEL } from '@/lib/constants'

/** 상태 배지 + 서버가 계산한 "누락" 표시 (색만으로 구분하지 않게 글자로) */
export function EvidenceStatusBadge({ item }: { item: EvidenceItemResponse }) {
  return (
    <span className="inline-flex items-center gap-1">
      <span className={`rounded-full px-2 py-0.5 text-xs ${EVIDENCE_STATUS_COLOR[item.status ?? '']}`}>
        {EVIDENCE_STATUS_LABEL[item.status ?? ''] ?? item.status}
      </span>
      {item.missing && <span className="rounded-full bg-red-100 px-2 py-0.5 text-xs font-semibold text-red-700">누락</span>}
    </span>
  )
}
