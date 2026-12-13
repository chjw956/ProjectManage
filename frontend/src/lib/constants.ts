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

/** 타임라인 이벤트 유형 라벨 (백엔드 HistoryRecorder·시드 유형) */
export const EVENT_TYPE_LABEL: Record<string, string> = {
  DECISION: '결정',
  DECISION_DISCARDED: '결정 폐기',
  WEEKLY: '주간 업데이트',
  MILESTONE: '마일스톤',
  ISSUE: '이슈',
  ISSUE_OPENED: '이슈 등록',
  ISSUE_UPDATED: '이슈 변경',
  ISSUE_RESOLVED: '이슈 해결',
  ISSUE_REOPENED: '이슈 재개',
  CHANGE: '변경',
  KICKOFF: '착수',
  START: '착수',
  MEETING: '회의',
  SUBMIT: '제출',
  SCHEDULE_CHANGED: '일정 변경',
  ACTUAL_DATE_CHANGED: '실제일 변경',
  STATUS_CHANGED: '상태 변경',
  PROGRESS_UPDATED: '진행률',
  MEMBER_CHANGED: '담당·참여 변경',
  TASK_DELETED: '업무 삭제',
  MILESTONE_DELETED: '마일스톤 삭제',
  PHASE_CHANGED: '단계 변경',
  PROJECT_UPDATED: '사업 정보 변경',
  PROJECT_ARCHIVED: '보관(종료)',
  PROJECT_UNARCHIVED: '보관 해제',
  TEMPLATE_APPLIED: '템플릿 구성',
  BRIEFING_PINNED: '브리핑 고정',
  APPROVAL_DONE: '결재 완료',
  PROJECT_CREATED: '사업 등록',
  DOCUMENT_LINKED: '문서 첨부',
  DOCUMENT_UNLINKED: '문서 첨부 해제',
  FOLDER_CHANGED: 'NAS 폴더',
  FILE_SAVED: '문서 저장',
}

/** 타임라인 필터 묶음 (유형 여러 개를 한 번에) */
export const EVENT_TYPE_GROUPS: { key: string; label: string; types: string[] }[] = [
  { key: 'decision', label: '결정', types: ['DECISION', 'DECISION_DISCARDED'] },
  { key: 'issue', label: '이슈', types: ['ISSUE', 'ISSUE_OPENED', 'ISSUE_UPDATED', 'ISSUE_RESOLVED', 'ISSUE_REOPENED'] },
  { key: 'schedule', label: '일정', types: ['SCHEDULE_CHANGED', 'ACTUAL_DATE_CHANGED', 'MILESTONE', 'MILESTONE_DELETED'] },
  { key: 'member', label: '사람', types: ['MEMBER_CHANGED'] },
  { key: 'work', label: '업무', types: ['STATUS_CHANGED', 'PROGRESS_UPDATED', 'TASK_DELETED'] },
  { key: 'weekly', label: '주간·회의', types: ['WEEKLY', 'MEETING', 'APPROVAL_DONE', 'KICKOFF', 'START', 'SUBMIT', 'CHANGE', 'BRIEFING_PINNED'] },
  { key: 'document', label: '문서', types: ['DOCUMENT_LINKED', 'DOCUMENT_UNLINKED', 'FOLDER_CHANGED', 'FILE_SAVED'] },
]

export const ISSUE_GRADE_LABEL: Record<string, string> = { HIGH: '상', MID: '중', LOW: '하' }
export const ISSUE_GRADE_COLOR: Record<string, string> = {
  HIGH: 'bg-red-50 text-red-700 border-red-200',
  MID: 'bg-orange-50 text-orange-700 border-orange-200',
  LOW: 'bg-slate-50 text-slate-600 border-slate-200',
}
export const ISSUE_STATUS_LABEL: Record<string, string> = { OPEN: '등록', IN_PROGRESS: '대응 중', CLOSED: '해결' }

export const DECISION_STATUS_LABEL: Record<string, string> = { VALID: '유효', CHANGED: '변경됨', DISCARDED: '폐기' }
export const DECISION_STATUS_COLOR: Record<string, string> = {
  VALID: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  CHANGED: 'bg-slate-100 text-slate-600 border-slate-200',
  DISCARDED: 'bg-slate-100 text-slate-400 border-slate-200 line-through',
}

/** 집행 항목 구분 (slice-budget.md §B) */
export const PAY_TYPES = ['ADVANCE', 'INTERIM', 'FINAL', 'OTHER'] as const
export const PAY_TYPE_LABEL: Record<string, string> = { ADVANCE: '선금', INTERIM: '중도금', FINAL: '잔금', OTHER: '기타' }

/** 집행 주체 (결정 B-4). 값이 없으면 미지정 */
export const EXECUTORS = ['OWN', 'PARTNER', 'JOINT', 'JV'] as const
export const EXECUTOR_LABEL: Record<string, string> = { OWN: '자사', PARTNER: '상대사', JOINT: '양사 공동', JV: '법인', NONE: '미지정' }

/** 집행 시기 (기준일 대비, 서버 계산) */
export const TIMING_LABEL: Record<string, string> = { BEFORE: '설립 전·선투자', AFTER: '설립 후', UNCLASSIFIED: '미분류' }

/** 집행 상태 (서버 계산) */
export const PAYMENT_STATUS_LABEL: Record<string, string> = { PLANNED: '예정', PAID: '집행', DELAYED: '지연' }
export const PAYMENT_STATUS_COLOR: Record<string, string> = {
  PLANNED: 'bg-slate-100 text-slate-600',
  PAID: 'bg-emerald-100 text-emerald-700',
  DELAYED: 'bg-red-100 text-red-700',
}

/** 정부사업 의무 일정 유형 (slice-evidence.md §A) */
export const OBLIGATION_TYPES = ['REPORT', 'SETTLEMENT', 'OUTCOME', 'OTHER'] as const
export const OBLIGATION_TYPE_LABEL: Record<string, string> = { REPORT: '보고', SETTLEMENT: '정산', OUTCOME: '성과 보고', OTHER: '기타' }
/** 캘린더 칩 색 (유형별) */
export const OBLIGATION_TYPE_COLOR: Record<string, string> = {
  REPORT: 'bg-blue-100 text-blue-800 border-blue-200',
  SETTLEMENT: 'bg-amber-100 text-amber-800 border-amber-200',
  OUTCOME: 'bg-emerald-100 text-emerald-800 border-emerald-200',
  OTHER: 'bg-slate-100 text-slate-700 border-slate-200',
}
/** 의무 일정 상태 (서버 계산) */
export const OBLIGATION_STATUS_LABEL: Record<string, string> = { PENDING: '대기', DONE: '완료', OVERDUE: '기한 초과' }
export const OBLIGATION_STATUS_COLOR: Record<string, string> = {
  PENDING: 'bg-slate-100 text-slate-600',
  DONE: 'bg-emerald-100 text-emerald-700',
  OVERDUE: 'bg-red-100 text-red-700',
}

/** 증빙 상태 (slice-evidence.md §D). 누락은 서버가 계산한 missing으로 따로 표시 */
export const EVIDENCE_STATUS_LABEL: Record<string, string> = {
  MISSING: '미제출', SUBMITTED: '제출', CONFIRMED: '확인완료', NOT_APPLICABLE: '해당없음',
}
export const EVIDENCE_STATUS_COLOR: Record<string, string> = {
  MISSING: 'bg-slate-100 text-slate-600',
  SUBMITTED: 'bg-blue-100 text-blue-700',
  CONFIRMED: 'bg-emerald-100 text-emerald-700',
  NOT_APPLICABLE: 'bg-slate-100 text-slate-400 line-through',
}
export const EVIDENCE_TARGET_LABEL: Record<string, string> = { PAYMENT: '집행', OBLIGATION: '의무 일정' }
