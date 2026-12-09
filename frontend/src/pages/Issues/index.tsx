import { useState } from 'react'
import { useParams, useSearchParams } from 'react-router-dom'
import { useListIssues } from '@/api/generated/issue/issue'
import type { IssueResponse } from '@/api/generated/model'
import { primaryButtonClass } from '@/components/Modal'
import { useProjectAccess } from '@/features/collab/useProjectAccess'
import { useInvalidateRecords } from '@/features/records/useInvalidateRecords'
import { toErrorMessage } from '@/lib/api-error'
import { ISSUE_GRADE_COLOR, ISSUE_GRADE_LABEL, ISSUE_STATUS_LABEL } from '@/lib/constants'
import { formatDate } from '@/lib/date'
import { IssueDetailModal } from './IssueDetailModal'
import { IssueFormModal } from './IssueFormModal'

const FILTERS = [
  { key: 'open', label: '해결 전' },
  { key: 'closed', label: '해결됨' },
  { key: 'all', label: '전체' },
]

/** 이슈·리스크 레지스터 (design 4.5, slice-collab-work §D) */
export function IssuesPage() {
  const { projectId: pid } = useParams<{ projectId: string }>()
  const projectId = Number(pid)
  const [params, setParams] = useSearchParams()
  const status = params.get('status') ?? 'open'
  const openId = params.get('issue') ? Number(params.get('issue')) : null
  const setParam = (k: string, v: string | null) => {
    const next = new URLSearchParams(params)
    if (v) next.set(k, v)
    else next.delete(k)
    setParams(next, { replace: true })
  }
  const { data, isLoading, isError, error } = useListIssues(projectId, { status })
  const { members, canWrite } = useProjectAccess(projectId)
  const invalidate = useInvalidateRecords(projectId)
  const [form, setForm] = useState<{ issue?: IssueResponse } | null>(null)

  return (
    <div className="flex flex-1 flex-col p-6">
      <div className="mb-4 flex flex-wrap items-end gap-3">
        <div className="mr-auto">
          <h1 className="text-xl font-bold text-slate-900">이슈·리스크</h1>
          <p className="mt-1 text-xs text-slate-500">등록·해결·재개와 등급·목표일·담당 변경은 타임라인에 남습니다. 해결할 때는 해결 내용을 적습니다.</p>
        </div>
        <div role="group" aria-label="이슈 상태 필터" className="flex rounded-md border border-slate-300 text-sm">
          {FILTERS.map((f) => (
            <button key={f.key} type="button" aria-pressed={status === f.key} onClick={() => setParam('status', f.key === 'open' ? null : f.key)}
              className={`px-3 py-1 ${status === f.key ? 'bg-slate-800 text-white' : 'text-slate-600 hover:bg-slate-50'}`}>
              {f.label}
            </button>
          ))}
        </div>
        {canWrite && <button type="button" onClick={() => setForm({})} className={primaryButtonClass}>+ 이슈 등록</button>}
      </div>

      {isLoading && <div className="h-40 animate-pulse rounded-xl bg-slate-100" />}
      {isError && <p className="text-sm text-red-600">{toErrorMessage(error, '이슈를 불러오지 못했습니다.')}</p>}
      {data && data.length === 0 && (
        <p className="rounded-xl border border-dashed border-slate-300 py-12 text-center text-sm text-slate-400">
          {status === 'closed' ? '해결된 이슈가 없습니다.' : '등록된 이슈가 없습니다.'}
        </p>
      )}
      {data && data.length > 0 && (
        <div className="overflow-hidden rounded-xl border border-slate-200 bg-white">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-left text-xs text-slate-500">
              <tr>
                <th className="px-4 py-2 font-medium">등급</th>
                <th className="px-4 py-2 font-medium">이슈</th>
                <th className="px-4 py-2 font-medium">상태</th>
                <th className="px-4 py-2 font-medium">담당</th>
                <th className="px-4 py-2 font-medium">발생일</th>
                <th className="px-4 py-2 font-medium">목표일</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {data.map((i) => (
                <tr key={i.issueId} className="hover:bg-slate-50">
                  <td className="px-4 py-2">
                    <span className={`rounded-full border px-2 py-0.5 text-xs font-medium ${ISSUE_GRADE_COLOR[i.grade ?? '']}`}>
                      {ISSUE_GRADE_LABEL[i.grade ?? ''] ?? i.grade}
                    </span>
                  </td>
                  <td className="px-4 py-2">
                    <button type="button" onClick={() => setParam('issue', String(i.issueId))}
                      className="text-left font-medium text-slate-800 hover:text-blue-600 hover:underline">{i.title}</button>
                  </td>
                  <td className="px-4 py-2 text-slate-600">{ISSUE_STATUS_LABEL[i.status ?? ''] ?? i.status}</td>
                  <td className="px-4 py-2 text-slate-600">{i.assignee || '미지정'}</td>
                  <td className="px-4 py-2 text-slate-600">{formatDate(i.occurredAt)}</td>
                  <td className={`px-4 py-2 ${i.overdue ? 'font-medium text-red-600' : 'text-slate-600'}`}>
                    {formatDate(i.targetDate)}{i.overdue && <span className="ml-1 text-xs">(기한 초과)</span>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {openId != null && (
        <IssueDetailModal projectId={projectId} issueId={openId} canWrite={canWrite}
          onEdit={(issue) => setForm({ issue })}
          onChanged={invalidate} onClose={() => setParam('issue', null)} />
      )}
      {form && (
        <IssueFormModal projectId={projectId} issue={form.issue} members={members}
          onSaved={invalidate} onClose={() => setForm(null)} />
      )}
    </div>
  )
}
