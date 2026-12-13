import { useState } from 'react'
import { Link } from 'react-router-dom'
import { OpenIssuesModal } from '@/features/issue-register/OpenIssuesModal'
import { displayDDay, formatDate } from '@/lib/date'
import type { ProjectSummaryResponse } from '@/api/generated/model'
import { useMe } from '@/api/generated/me/me'
import { AccessRequestModal } from '@/features/access/AccessRequestModal'

interface ProjectCardProps {
  project: ProjectSummaryResponse
}

const SIGNAL_STYLE = {
  DANGER:  { dot: 'bg-red-500',    badge: 'bg-red-50 text-red-700 border-red-200',    label: '위험' },
  CAUTION: { dot: 'bg-orange-400', badge: 'bg-orange-50 text-orange-700 border-orange-200', label: '주의' },
  NORMAL:  { dot: 'bg-emerald-500',badge: 'bg-emerald-50 text-emerald-700 border-emerald-200', label: '정상' },
} as const

const BORDER_LEFT = {
  DANGER:  'border-l-red-500',
  CAUTION: 'border-l-orange-400',
  NORMAL:  'border-l-emerald-500',
} as const

/**
 * 기밀 사업의 비참여자(소관 팀장·관리자)용 카드: 이름과 상태 신호만 보여 주고,
 * 사업 홈·WBS·이슈로 이동하지 않는다 (백엔드에서 403).
 */
function MaskedProjectCard({ projectId, name, signalKey }: {
  projectId?: number; name?: string; signalKey: keyof typeof SIGNAL_STYLE
}) {
  const signal = SIGNAL_STYLE[signalKey]
  const { data: me } = useMe()
  const isPmo = (me?.roles ?? []).includes('PMO')
  const [requesting, setRequesting] = useState(false)
  return (
    <div
      data-testid="masked-project-card"
      className={`bg-white rounded-xl border border-slate-200 border-l-4 ${BORDER_LEFT[signalKey]} shadow-sm flex flex-col`}
    >
      <div className="p-5 pb-4">
        <div className="flex items-start justify-between gap-2 mb-3">
          <span className="text-xs font-medium px-2 py-0.5 rounded-full bg-slate-800 text-white">기밀</span>
          <span className={`flex items-center gap-1.5 text-xs font-medium px-2 py-0.5 rounded-full border ${signal.badge}`}>
            <span className={`w-1.5 h-1.5 rounded-full ${signal.dot}`} />
            {signal.label}
          </span>
        </div>
        <h2 className="text-base font-semibold text-slate-900 leading-snug">{name}</h2>
      </div>
      <div className="mt-auto px-5 py-3 border-t border-slate-100 bg-slate-50 rounded-b-xl flex items-center justify-between gap-2 text-xs text-slate-500">
        <span>기밀 사업입니다. 상세 내용은 참여자만 볼 수 있습니다.</span>
        {isPmo && projectId != null && (
          <button type="button" onClick={() => setRequesting(true)}
            className="shrink-0 rounded-md border border-slate-300 bg-white px-2 py-1 font-medium text-slate-700 hover:bg-slate-100">
            열람 요청
          </button>
        )}
      </div>
      {requesting && projectId != null && (
        <AccessRequestModal projectId={projectId} projectName={name} onClose={() => setRequesting(false)} />
      )}
    </div>
  )
}

export function ProjectCard({ project }: ProjectCardProps) {
  const { projectId, name, type, phase, progress, openIssueCount, statusSignal, nextMilestone, nextObligation, evidenceMissing, masked, archived } = project

  const signalKey = (statusSignal?.status ?? 'NORMAL') as keyof typeof SIGNAL_STYLE
  const signal = SIGNAL_STYLE[signalKey]
  const typeLabel = (type ?? 'INTERNAL') === 'GOV' ? '정부' : '사내'
  const [issuesOpen, setIssuesOpen] = useState(false)
  const issueCount = openIssueCount ?? 0

  if (masked) {
    return <MaskedProjectCard projectId={projectId} name={name} signalKey={signalKey} />
  }

  return (
    <div className={`bg-white rounded-xl border border-slate-200 border-l-4 ${BORDER_LEFT[signalKey]} shadow-sm hover:shadow-md transition-shadow flex flex-col ${archived ? 'opacity-70' : ''}`}>
      {/* 카드 헤더 */}
      <div className="p-5 pb-4">
        <div className="flex items-start justify-between gap-2 mb-3">
          <div className="flex items-center gap-2 flex-wrap">
            <span className="text-xs font-medium px-2 py-0.5 rounded-full bg-slate-100 text-slate-600">
              {typeLabel}
            </span>
            <span className="text-xs text-slate-500">{phase}</span>
            {archived && (
              <span className="text-xs font-medium px-2 py-0.5 rounded-full bg-slate-200 text-slate-600">보관됨</span>
            )}
          </div>
          {/* 상태 신호 배지 */}
          <span className={`flex items-center gap-1.5 text-xs font-medium px-2 py-0.5 rounded-full border ${signal.badge}`}>
            <span className={`w-1.5 h-1.5 rounded-full ${signal.dot}`} />
            {signal.label}
          </span>
        </div>

        <h2 className="text-base font-semibold text-slate-900 leading-snug">{name}</h2>

        {/* 상태 사유 */}
        {(statusSignal?.reasons ?? []).length > 0 && (
          <p className="mt-1 text-xs text-slate-500 truncate">
            {statusSignal?.reasons?.[0]}
          </p>
        )}
      </div>

      {/* 진척률 */}
      <div className="px-5 pb-4">
        <div className="flex justify-between text-xs text-slate-500 mb-1.5">
          <span>진척률</span>
          <span className="font-semibold text-slate-700">{progress ?? 0}%</span>
        </div>
        <div className="h-2 w-full overflow-hidden rounded-full bg-slate-100">
          <div
            className="h-full rounded-full bg-blue-500 transition-all duration-500"
            style={{ width: `${progress ?? 0}%` }}
          />
        </div>
      </div>

      {/* 구분선 */}
      <div className="border-t border-slate-100" />

      {/* 다음 마일스톤 + 이슈 */}
      <div className="px-5 py-3 flex items-center justify-between gap-2">
        <div className="text-xs text-slate-500 min-w-0">
          {nextMilestone ? (
            <div className="flex items-center gap-1.5 min-w-0">
              <svg width="12" height="12" viewBox="0 0 12 12" fill="none" className="shrink-0 text-slate-400">
                <path d="M6 1L7.5 4.5H11L8.25 6.75L9.5 10.5L6 8.5L2.5 10.5L3.75 6.75L1 4.5H4.5L6 1Z" fill="currentColor" />
              </svg>
              <span className="truncate font-medium text-slate-700">{nextMilestone.name}</span>
              <span className="shrink-0">{formatDate(nextMilestone.plannedDate)}</span>
            </div>
          ) : (
            <span>다음 마일스톤 없음</span>
          )}
        </div>
        {nextMilestone && (
          <span
            className={`text-xs font-bold shrink-0 ${
              (nextMilestone.dDay ?? 0) > 0 ? 'text-red-500' : 'text-blue-600'
            }`}
          >
            {displayDDay(nextMilestone.dDay ?? 0)}
          </span>
        )}
      </div>

      {/* 정부사업 의무 일정: 기한 초과 빨강, 14일 이내 주황 */}
      {nextObligation && (
        <div className="-mt-1 flex items-center justify-between gap-2 px-5 pb-3 text-xs">
          <span className="min-w-0 truncate text-slate-500">
            의무 일정 <span className="font-medium text-slate-700">{nextObligation.title}</span>
          </span>
          <span
            data-testid="obligation-badge"
            className={`shrink-0 rounded-full px-2 py-0.5 font-bold ${
              (nextObligation.dDay ?? 0) > 0 ? 'bg-red-100 text-red-700'
                : (nextObligation.dDay ?? 0) >= -14 ? 'bg-orange-100 text-orange-700' : 'bg-slate-100 text-slate-600'
            }`}
          >
            {(nextObligation.dDay ?? 0) > 0 ? `기한 초과 ${nextObligation.dDay}일` : displayDDay(nextObligation.dDay ?? 0)}
          </span>
        </div>
      )}

      {(evidenceMissing ?? 0) > 0 && (
        <div className="-mt-1 px-5 pb-3 text-xs">
          <span data-testid="evidence-badge" className="rounded-full bg-red-50 px-2 py-0.5 font-semibold text-red-700">증빙 누락 {evidenceMissing}</span>
        </div>
      )}

      {/* 푸터 */}
      <div className="px-5 py-3 border-t border-slate-100 bg-slate-50 rounded-b-xl flex items-center justify-between">
        <button
          type="button"
          onClick={() => setIssuesOpen(true)}
          disabled={issueCount === 0}
          aria-label={`열린 이슈 ${issueCount}건 보기`}
          className="flex items-center gap-1 rounded text-xs text-slate-500 hover:text-slate-800 hover:underline disabled:cursor-default disabled:no-underline disabled:hover:text-slate-500"
        >
          <svg width="13" height="13" viewBox="0 0 13 13" fill="none" className="text-slate-400">
            <circle cx="6.5" cy="6.5" r="5.5" stroke="currentColor" strokeWidth="1.2" />
            <path d="M6.5 3.5V6.5L8.5 8" stroke="currentColor" strokeWidth="1.2" strokeLinecap="round" />
          </svg>
          열린 이슈{' '}
          <span className={`font-bold ${issueCount > 0 ? 'text-orange-500' : 'text-slate-700'}`}>
            {issueCount}
          </span>
          건
        </button>
        <div className="flex items-center gap-3">
          <Link
            to={`/projects/${projectId}/home`}
            className="flex items-center gap-1 text-xs font-medium text-slate-500 hover:text-slate-800 transition-colors"
          >
            사업 홈
            <svg width="12" height="12" viewBox="0 0 12 12" fill="none">
              <path d="M2.5 6H9.5M9.5 6L6.5 3M9.5 6L6.5 9" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
            </svg>
          </Link>
          <Link
            to={`/projects/${projectId}/wbs`}
            className="flex items-center gap-1 text-xs font-medium text-blue-600 hover:text-blue-800 transition-colors"
          >
            WBS/간트
            <svg width="12" height="12" viewBox="0 0 12 12" fill="none">
              <path d="M2.5 6H9.5M9.5 6L6.5 3M9.5 6L6.5 9" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
            </svg>
          </Link>
        </div>
      </div>

      {issuesOpen && projectId != null && (
        <OpenIssuesModal projectId={projectId} projectName={name} onClose={() => setIssuesOpen(false)} />
      )}
    </div>
  )
}
