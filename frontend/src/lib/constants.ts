/** Task·공정 상태 → 한국어 라벨 */
export const TASK_STATUS_LABEL: Record<string, string> = {
  PENDING: '예정',
  TODO: '예정',
  IN_PROGRESS: '진행중',
  REVIEW: '검토',
  DONE: '완료',
  DELAYED: '지연',
}

/** Task·공정 상태 → Tailwind 색상 클래스 (bg + text) */
export const TASK_STATUS_COLOR: Record<string, string> = {
  PENDING: 'bg-slate-100 text-slate-600',
  TODO: 'bg-slate-100 text-slate-600',
  IN_PROGRESS: 'bg-blue-100 text-blue-700',
  REVIEW: 'bg-violet-100 text-violet-700',
  DONE: 'bg-emerald-100 text-emerald-700',
  DELAYED: 'bg-red-100 text-red-700',
}

/** 업무 카드 상태 순서 (칸반 열). 지연은 저장 상태가 아니라 계산 값 */
export const CARD_STATUSES = ['PENDING', 'IN_PROGRESS', 'REVIEW', 'DONE'] as const
export type CardStatus = (typeof CARD_STATUSES)[number]

/** 업무 카드 우선순위 */
export const PRIORITY_LABEL: Record<string, string> = { HIGH: '높음', MID: '보통', LOW: '낮음' }
export const PRIORITY_COLOR: Record<string, string> = {
  HIGH: 'bg-red-50 text-red-700 border-red-200',
  MID: 'bg-amber-50 text-amber-700 border-amber-200',
  LOW: 'bg-slate-50 text-slate-600 border-slate-200',
}

/** 사업 상태 신호 → 한국어 라벨 */
export const SIGNAL_LABEL: Record<string, string> = {
  NORMAL: '정상',
  CAUTION: '주의',
  DANGER: '위험',
}

/** 사업 상태 신호 → Tailwind 색상 클래스 */
export const SIGNAL_COLOR: Record<string, string> = {
  NORMAL: 'bg-green-500',
  CAUTION: 'bg-orange-400',
  DANGER: 'bg-red-500',
}

/** 마일스톤 유형 → 색상 (hex) — 간트 칩 */
export const MILESTONE_COLOR: Record<string, string> = {
  REVIEW: '#3b82f6',   // blue-500
  CONTRACT: '#ef4444', // red-500
  SUBMIT: '#22c55e',   // green-500
  ESTABLISH: '#f59e0b', // amber-500
  DEFAULT: '#8b5cf6',  // violet-500
}

/** "주 단위" 보기에서 1주 열 너비(px). 기본 "기간 축소" 보기는 화면 폭에 맞춘다. */
export const WEEK_COL_WIDTH_PX = 44

/** 마일스톤 유형 → 표시명 (MilestoneBar 색상 키와 같은 값) */
export const MILESTONE_TYPE_LABEL: Record<string, string> = {
  REVIEW: '심의·검토',
  REPORT: '보고',
  SUBMIT: '제출',
  DELIVERY: '납품',
  ESTABLISH: '설립',
  DECISION: '의사결정',
}

/** 마일스톤 상태 → 표시명 */
export const MILESTONE_STATUS_LABEL: Record<string, string> = {
  TODO: '예정',
  IN_PROGRESS: '진행중',
  DONE: '완료',
}
