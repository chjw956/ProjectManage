import { useState } from 'react'
import { useParams, useSearchParams } from 'react-router-dom'
import { useListDecisions } from '@/api/generated/decision/decision'
import type { DecisionResponse } from '@/api/generated/model'
import { primaryButtonClass } from '@/components/Modal'
import { useProjectAccess } from '@/features/collab/useProjectAccess'
import { useInvalidateRecords } from '@/features/records/useInvalidateRecords'
import { toErrorMessage } from '@/lib/api-error'
import { DECISION_STATUS_COLOR, DECISION_STATUS_LABEL } from '@/lib/constants'
import { formatDate } from '@/lib/date'
import { DecisionDetailModal } from './DecisionDetailModal'
import { DecisionFormModal } from './DecisionFormModal'

/** 결정 로그 (design 4.4, slice-collab-work §E). 중간 투입자의 "왜?"에 답한다 */
export function DecisionsPage() {
  const { projectId: pid } = useParams<{ projectId: string }>()
  const projectId = Number(pid)
  const [params, setParams] = useSearchParams()
  const validOnly = params.get('valid') === '1'
  const openId = params.get('decision') ? Number(params.get('decision')) : null
  const setParam = (k: string, v: string | null) => {
    const next = new URLSearchParams(params)
    if (v) next.set(k, v)
    else next.delete(k)
    setParams(next, { replace: true })
  }
  const { data, isLoading, isError, error } = useListDecisions(projectId, { validOnly })
  const { me, members, isPm } = useProjectAccess(projectId)
  const invalidate = useInvalidateRecords(projectId)
  const [form, setForm] = useState<{ replaces?: DecisionResponse } | null>(null)

  return (
    <div className="flex flex-1 flex-col p-6">
      <div className="mb-4 flex flex-wrap items-end gap-3">
        <div className="mr-auto">
          <h1 className="text-xl font-bold text-slate-900">결정 로그</h1>
          <p className="mt-1 text-xs text-slate-500">결정은 이유와 함께 남깁니다. 바꿀 때는 새 결정으로 잇고, 등록·변경·폐기는 PM이 합니다.</p>
        </div>
        <label className="flex items-center gap-2 text-sm text-slate-600">
          <input type="checkbox" checked={validOnly} onChange={(e) => setParam('valid', e.target.checked ? '1' : null)} />
          유효한 결정만
        </label>
        {isPm && <button type="button" onClick={() => setForm({})} className={primaryButtonClass}>+ 결정 등록</button>}
      </div>

      {isLoading && <div className="h-40 animate-pulse rounded-xl bg-slate-100" />}
      {isError && <p className="text-sm text-red-600">{toErrorMessage(error, '결정 로그를 불러오지 못했습니다.')}</p>}
      {data && data.length === 0 && (
        <p className="rounded-xl border border-dashed border-slate-300 py-12 text-center text-sm text-slate-400">기록된 결정이 없습니다.</p>
      )}
      {data && data.length > 0 && (
        <ol className="space-y-3">
          {data.map((d) => (
            <li key={d.decisionId} className={`rounded-xl border border-slate-200 bg-white p-4 ${d.status !== 'VALID' ? 'opacity-70' : ''}`}>
              <div className="flex items-start gap-3">
                <span className="shrink-0 text-xs text-slate-500">{formatDate(d.decisionDate)}</span>
                <button type="button" onClick={() => setParam('decision', String(d.decisionId))}
                  className="flex-1 text-left text-sm font-semibold text-slate-900 hover:text-blue-600 hover:underline">
                  {d.content}
                </button>
                <span className={`shrink-0 rounded-full border px-2 py-0.5 text-xs font-medium ${DECISION_STATUS_COLOR[d.status ?? '']}`}>
                  {DECISION_STATUS_LABEL[d.status ?? ''] ?? d.status}
                </span>
              </div>
              {d.reason && <p className="mt-2 line-clamp-2 text-sm text-slate-600"><span className="text-xs text-slate-400">이유 </span>{d.reason}</p>}
              <p className="mt-1 text-xs text-slate-400">
                결정자 {d.decider ?? '—'}
                {d.successor && <> · 후속: {d.successor.content}</>}
                {d.predecessor && <> · 이전: {d.predecessor.content}</>}
              </p>
            </li>
          ))}
        </ol>
      )}

      {openId != null && (
        <DecisionDetailModal projectId={projectId} decisionId={openId} isPm={isPm}
          onOpen={(id) => setParam('decision', String(id))}
          onReplace={(d) => setForm({ replaces: d })}
          onChanged={invalidate} onClose={() => setParam('decision', null)} />
      )}
      {form && (
        <DecisionFormModal projectId={projectId} replaces={form.replaces} members={members} meUserId={me?.userId}
          onSaved={(id) => { invalidate(); if (id) setParam('decision', String(id)) }} onClose={() => setForm(null)} />
      )}
    </div>
  )
}
