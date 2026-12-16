import Axios from 'axios'
import { useStatus } from '@/api/generated/doc-qa/doc-qa'
import type { AskItem, MatchRange } from '@/api/generated/model'

/**
 * 증적 챗봇 현황 (slice-evidence-qa.md §G, 결정 U-6).
 * 기밀 사업은 모든 docqa API가 403이므로 부르지 않는다. 꺼져 있으면(enabled=false) 메뉴·바로가기를 숨긴다.
 */
export function useDocQaStatus(projectId: number, opts: { secret?: boolean; enabled?: boolean } = {}) {
  return useStatus(projectId, {
    query: { enabled: (opts.enabled ?? true) && !opts.secret && projectId > 0, retry: false, staleTime: 60_000 },
  })
}

/** 문단을 강조/일반 조각으로 나눈다. matches는 서버가 준 [start, length] (겹침은 이미 합쳐져 온다) */
export function highlightSegments(text: string, matches: MatchRange[] | undefined): { text: string; hit: boolean }[] {
  const out: { text: string; hit: boolean }[] = []
  let pos = 0
  const sorted = [...(matches ?? [])]
    .filter((m) => (m.length ?? 0) > 0 && (m.start ?? -1) >= 0)
    .sort((a, b) => (a.start ?? 0) - (b.start ?? 0))
  for (const m of sorted) {
    const start = Math.max(m.start ?? 0, pos)
    const end = Math.min((m.start ?? 0) + (m.length ?? 0), text.length)
    if (end <= start) continue
    if (start > pos) out.push({ text: text.slice(pos, start), hit: false })
    out.push({ text: text.slice(start, end), hit: true })
    pos = end
  }
  if (pos < text.length) out.push({ text: text.slice(pos), hit: false })
  return out
}

/** 목록 카드 → 기존 화면 (결정 W-2). 파일은 화면 이동이 아니라 문서 보기라 null */
export function itemLink(projectId: number, item: AskItem): string | null {
  switch (item.kind) {
    case 'EVIDENCE':
      return `/projects/${projectId}/gov?tab=evidence`
    case 'OBLIGATION':
      return `/projects/${projectId}/gov`
    case 'BUDGET_LINE':
      return `/projects/${projectId}/gov?tab=grant`
    case 'PAYMENT':
      return `/projects/${projectId}/budget`
    default:
      return null
  }
}

/** 상태 코드 → 배지 문구 */
export const STATUS_LABEL: Record<string, string> = {
  MISSING: '미제출', SUBMITTED: '제출', CONFIRMED: '확인완료', NOT_APPLICABLE: '해당없음',
  PENDING: '대기', DONE: '완료', OVERDUE: '기한 초과',
  PLANNED: '예정', PAID: '집행', DELAYED: '지연',
}

export const STATUS_TONE: Record<string, string> = {
  MISSING: 'bg-red-50 text-red-700', OVERDUE: 'bg-red-50 text-red-700', DELAYED: 'bg-red-50 text-red-700',
  SUBMITTED: 'bg-amber-50 text-amber-700', PENDING: 'bg-slate-100 text-slate-700', PLANNED: 'bg-slate-100 text-slate-700',
  CONFIRMED: 'bg-emerald-50 text-emerald-700', DONE: 'bg-emerald-50 text-emerald-700', PAID: 'bg-emerald-50 text-emerald-700',
  NOT_APPLICABLE: 'bg-slate-100 text-slate-500',
}

/** 묻기 오류 안내 (T-1 꺼짐 409, T-4 분당 제한 429, 기밀·권한 403) */
export function askErrorMessage(error: unknown): string {
  if (Axios.isAxiosError(error)) {
    const status = error.response?.status
    if (status === 409) return '증적 챗봇이 꺼져 있습니다. 관리자에게 문의하세요.'
    if (status === 429) return '질문이 너무 많습니다. 1분쯤 뒤에 다시 물어봐 주세요.'
    if (status === 403) return '이 사업에서는 챗봇을 쓸 수 없습니다.'
    if (status === 404) return '해당 항목을 찾을 수 없습니다. 다시 물어봐 주세요.'
    if (status === 400) return '질문을 이해하지 못했습니다. 300자 이내로 다시 물어봐 주세요.'
  }
  return '답을 가져오지 못했습니다. 잠시 후 다시 시도하세요.'
}

/** 바로가기 링크 (결정 U-5·W-1: 질문을 입력 칸에 채우기만 한다) */
export function docqaLink(projectId: number, q?: string): string {
  return `/projects/${projectId}/docqa${q ? `?q=${encodeURIComponent(q)}` : ''}`
}
