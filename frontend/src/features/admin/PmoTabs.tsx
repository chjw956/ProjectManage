import { useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { useTemplateFromProject } from '@/api/generated/project-template/project-template'
import { useProjects } from '@/api/generated/admin-console/admin-console'
import { useMine } from '@/api/generated/access-grant/access-grant'
import type { AdminProjectRow } from '@/api/generated/model'
import { EmptyState } from '@/components/EmptyState'
import { StatusLight } from '@/components/StatusLight'
import { inputClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { displayDDay, formatDate } from '@/lib/date'
import { ArchiveModal } from './ProjectManageModals'

const LEVEL_LABEL: Record<string, string> = { NORMAL: '일반', CONFIDENTIAL: '대외비', SECRET: '기밀' }
const GRANT_LABEL: Record<string, string> = { REQUESTED: '승인 대기', APPROVED: '승인', REJECTED: '거절', REVOKED: '회수' }

/**
 * 전체 사업 표 (PMO, slice-admin.md §B). 필터는 URL(q·type·archived).
 * 값은 서버 계산을 그대로 보여 준다. 금액은 없고 집행률만.
 */
export function AdminProjectsTab() {
  const [params, setParams] = useSearchParams()
  const q = params.get('q') ?? ''
  const type = params.get('type') ?? ''
  const archived = params.get('archived') ?? 'active'
  const [archiving, setArchiving] = useState<AdminProjectRow | null>(null)
  // 기존 사업에서 템플릿 초안 만들기 (결정 A-8) → 템플릿 탭에서 다듬는다
  const fromProject = useTemplateFromProject({
    mutation: { onSuccess: (d) => setParams({ tab: 'templates', template: String(d.templateId) }) },
  })
  const { data, isLoading, isError } = useProjects({
    ...(q ? { q } : {}), ...(type ? { type } : {}), archived,
  })
  const setParam = (key: string, value: string) => setParams((prev) => {
    const next = new URLSearchParams(prev)
    if (value) next.set(key, value)
    else next.delete(key)
    return next
  }, { replace: true })

  return (
    <section className="space-y-3">
      <div className="flex flex-wrap items-center gap-2">
        <input aria-label="사업명 검색" placeholder="사업명 검색" value={q} onChange={(e) => setParam('q', e.target.value)}
          className={`${inputClass} !mt-0 max-w-xs`} />
        <select aria-label="유형" value={type} onChange={(e) => setParam('type', e.target.value)} className={`${inputClass} !mt-0 w-28`}>
          <option value="">전체 유형</option><option value="INTERNAL">사내</option><option value="GOV">정부</option>
        </select>
        <select aria-label="보관" value={archived} onChange={(e) => setParam('archived', e.target.value === 'active' ? '' : e.target.value)}
          className={`${inputClass} !mt-0 w-32`}>
          <option value="active">진행 중</option><option value="archived">보관됨</option><option value="all">전체</option>
        </select>
        {data && <span className="text-sm text-slate-500">{data.length}건</span>}
      </div>

      {isLoading && <div className="h-40 animate-pulse rounded-lg bg-slate-100" />}
      {isError && <p className="rounded-lg border border-red-200 bg-red-50 p-4 text-sm text-red-700">사업 목록을 불러오지 못했습니다.</p>}
      {data && data.length === 0 && <EmptyState message="조건에 맞는 사업이 없습니다." />}
      {data && data.length > 0 && (
        <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs text-slate-500">
              <tr>
                <th className="px-3 py-2 text-left">사업</th><th className="text-left">주관 부서</th><th className="text-left">PM</th>
                <th className="text-left">상태</th><th className="text-right">진척률</th><th className="text-right">의무 일정</th>
                <th className="text-right">증빙 누락</th><th className="text-right">집행률</th><th className="text-right">최근 기록</th><th />
              </tr>
            </thead>
            <tbody>
              {data.map((r) => (
                <tr key={r.projectId} className="border-t border-slate-100">
                  <td className="px-3 py-2">
                    <div className="flex items-center gap-1.5">
                      {r.masked ? <span className="font-medium">{r.name}</span>
                        : <Link to={`/projects/${r.projectId}/home`} className="font-medium text-blue-700 hover:underline">{r.name}</Link>}
                      {r.masked && <span className="rounded-full bg-slate-800 px-1.5 text-[10px] text-white">기밀</span>}
                      {r.archived && <span className="rounded-full bg-slate-200 px-1.5 text-[10px] text-slate-600">보관됨</span>}
                    </div>
                    {!r.masked && (
                      <div className="text-xs text-slate-500">
                        {r.type === 'GOV' ? '정부' : '사내'} · {LEVEL_LABEL[r.securityLevel ?? 'NORMAL']}
                      </div>
                    )}
                  </td>
                  <td>{r.ownerDeptName ?? '-'}</td>
                  <td>
                    {r.masked ? '-' : (r.pms ?? []).length === 0
                      ? <span className="font-medium text-red-600">PM 없음</span>
                      : (r.pms ?? []).map((p) => p.displayName).join(', ')}
                  </td>
                  <td><StatusLight status={r.status ?? 'NORMAL'} /></td>
                  <td className="text-right">{r.progress != null ? `${r.progress}%` : '-'}</td>
                  <td className="text-right">{r.nextObligationDDay != null ? displayDDay(r.nextObligationDDay) : '-'}</td>
                  <td className={`text-right ${(r.evidenceMissing ?? 0) > 0 ? 'font-medium text-red-600' : ''}`}>{r.evidenceMissing ?? '-'}</td>
                  <td className="text-right">{r.executionRate != null ? `${r.executionRate}%` : '-'}</td>
                  <td className="text-right">{formatDate(r.lastEventDate)}</td>
                  <td className="whitespace-nowrap px-3 text-right text-xs">
                    {r.canManage && (
                      <>
                        <Link to={`/projects/${r.projectId}/members`} className="text-blue-600 hover:underline">PM·참여자</Link>
                        <button type="button" disabled={fromProject.isPending}
                          onClick={() => fromProject.mutate({ projectId: r.projectId!, data: {} })}
                          className="ml-2 text-slate-600 hover:underline">템플릿으로</button>
                        <button type="button" onClick={() => setArchiving(r)} className="ml-2 text-slate-600 hover:underline">보관</button>
                      </>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {fromProject.error != null && (
        <p role="alert" className="text-sm text-red-700">템플릿을 만들지 못했습니다: {toErrorMessage(fromProject.error)}</p>
      )}
      {archiving && (
        <ArchiveModal projectId={archiving.projectId!} projectName={archiving.name} mode="archive" onClose={() => setArchiving(null)} />
      )}
      <p className="text-xs text-slate-500">
        보관 해제는 사업 홈의 "보관 해제" 버튼으로 합니다. 기밀 사업은 PM이 승인한 열람 권한이 있을 때만 내용을 볼 수 있습니다.
      </p>
    </section>
  )
}

/** 내가 보낸 기밀 열람 요청 (PMO) */
export function AccessRequestsTab() {
  const { data, isLoading, isError } = useMine()
  if (isLoading) return <div className="h-24 animate-pulse rounded-lg bg-slate-100" />
  if (isError) return <p className="text-sm text-red-700">열람 요청을 불러오지 못했습니다.</p>
  if (!data || data.length === 0) return <EmptyState message="보낸 열람 요청이 없습니다. 대시보드의 기밀 사업 카드에서 요청합니다." />
  return (
    <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white">
      <table className="w-full text-sm">
        <thead className="bg-slate-50 text-xs text-slate-500">
          <tr><th className="px-3 py-2 text-left">사업</th><th className="text-left">사유</th><th className="text-right">기간</th>
            <th className="text-left">상태</th><th className="text-left">처리</th><th className="text-left">만료</th></tr>
        </thead>
        <tbody>
          {data.map(({ projectName, grant }) => (
            <tr key={grant?.grantId} className="border-t border-slate-100">
              <td className="px-3 py-2">{projectName}</td>
              <td>{grant?.requestedReason}</td>
              <td className="text-right">{grant?.requestedDays}일</td>
              <td>
                {GRANT_LABEL[grant?.status ?? ''] ?? grant?.status}
                {grant?.active && <span className="ml-1 rounded-full bg-emerald-50 px-1.5 text-xs text-emerald-700">유효</span>}
              </td>
              <td className="text-xs text-slate-500">
                {grant?.decidedByName ? `${grant.decidedByName} · ${formatDate(grant.decidedAt?.slice(0, 10))}` : '-'}
                {grant?.decisionComment && ` · ${grant.decisionComment}`}
                {grant?.revokedReason && ` · 회수: ${grant.revokedReason}`}
              </td>
              <td className="text-xs">{grant?.expiresAt ? formatDate(grant.expiresAt.slice(0, 10)) : '-'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
