import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useParams, useSearchParams } from 'react-router-dom'
import { useGetGrant } from '@/api/generated/gov-grant/gov-grant'
import { useListObligations } from '@/api/generated/obligation/obligation'
import type { ObligationResponse } from '@/api/generated/model'
import { primaryButtonClass } from '@/components/Modal'
import { calendarRange, monthStart } from '@/features/obligations/calendar-utils'
import { MonthCalendar } from '@/features/obligations/MonthCalendar'
import { ObligationDetailModal, ObligationFormModal } from '@/features/obligations/ObligationModals'
import { toErrorMessage } from '@/lib/api-error'
import { OBLIGATION_STATUS_COLOR, OBLIGATION_STATUS_LABEL, OBLIGATION_TYPE_LABEL } from '@/lib/constants'
import { displayDDay, formatDate } from '@/lib/date'
import { EvidenceTab } from '@/features/evidence/EvidenceTab'
import { GovGrantSection } from './GovGrantSection'

/**
 * 정부사업 (design 4.6, slice-evidence.md 결정 V-2). 탭: 의무 일정 / 증빙 / 협약·비목.
 * 탭·보기 모드·달·열린 일정은 URL에 둔다. 정부사업이 아니면 서버가 404.
 */
export function GovPage() {
  const { projectId: pid } = useParams<{ projectId: string }>()
  const projectId = Number(pid)
  const [params, setParams] = useSearchParams()
  const setParam = (k: string, v: string | null) => {
    const next = new URLSearchParams(params)
    if (v) next.set(k, v)
    else next.delete(k)
    setParams(next, { replace: true })
  }
  const tab = params.get('tab') === 'grant' ? 'grant' : params.get('tab') === 'evidence' ? 'evidence' : 'obligations'
  const queryClient = useQueryClient()
  const invalidate = () => {
    const prefixes = ['grant', 'obligations', 'budget', 'timeline', 'evidence'].map((s) => `/api/v1/projects/${projectId}/${s}`)
    void queryClient.invalidateQueries({
      predicate: (q) => typeof q.queryKey[0] === 'string'
        && (prefixes.some((p) => (q.queryKey[0] as string).startsWith(p)) || q.queryKey[0] === '/api/v1/obligations'),
    })
  }
  const tabClass = (on: boolean) =>
    `border-b-2 px-4 py-2 text-sm ${on ? 'border-blue-600 font-semibold text-blue-700' : 'border-transparent text-slate-600 hover:text-slate-900'}`

  return (
    <div className="flex flex-1 flex-col gap-5 p-6">
      <div>
        <h1 className="text-xl font-bold text-slate-900">정부사업</h1>
        <p className="mt-1 text-xs text-slate-500">보고·정산 의무 일정, 집행·의무 일정별 증빙, 협약·비목 예산을 관리합니다. 기한을 넘기면 사업 상태가 "위험"이 됩니다.</p>
      </div>
      <div role="tablist" className="flex border-b border-slate-200">
        <button type="button" role="tab" aria-selected={tab === 'obligations'} onClick={() => setParam('tab', null)} className={tabClass(tab === 'obligations')}>의무 일정</button>
        <button type="button" role="tab" aria-selected={tab === 'evidence'} onClick={() => setParam('tab', 'evidence')} className={tabClass(tab === 'evidence')}>증빙</button>
        <button type="button" role="tab" aria-selected={tab === 'grant'} onClick={() => setParam('tab', 'grant')} className={tabClass(tab === 'grant')}>협약·비목</button>
      </div>
      {tab === 'grant' ? <GrantTab projectId={projectId} onChanged={invalidate} />
        : tab === 'evidence' ? <EvidenceTab projectId={projectId} params={params} setParam={setParam} />
        : <ObligationsTab projectId={projectId} params={params} setParam={setParam} onChanged={invalidate} />}
    </div>
  )
}

function GrantTab({ projectId, onChanged }: { projectId: number; onChanged: () => void }) {
  const { data, isLoading, isError, error } = useGetGrant(projectId)
  if (isLoading) return <div className="h-40 animate-pulse rounded-xl bg-slate-100" />
  if (isError) return <p className="text-sm text-red-600">{toErrorMessage(error, '협약 정보를 불러오지 못했습니다.')}</p>
  return data ? <GovGrantSection projectId={projectId} data={data} onChanged={onChanged} /> : null
}

function ObligationsTab({ projectId, params, setParam, onChanged }: {
  projectId: number; params: URLSearchParams; setParam: (k: string, v: string | null) => void; onChanged: () => void
}) {
  const { data, isLoading, isError, error } = useListObligations(projectId)
  const [form, setForm] = useState<{ obligation?: ObligationResponse } | null>(null)
  const view = params.get('view') === 'calendar' ? 'calendar' : 'list'
  const month = monthStart(params.get('month'))
  const openId = params.get('obligation') ? Number(params.get('obligation')) : null
  const items = data?.items ?? []
  const open = items.find((o) => o.obligationId === openId)
  const tab = (on: boolean) => `rounded-md px-3 py-1.5 text-sm ${on ? 'bg-white font-semibold text-blue-700 shadow-sm' : 'text-slate-600'}`
  const range = calendarRange(month)

  if (isLoading) return <div className="h-40 animate-pulse rounded-xl bg-slate-100" />
  if (isError) return <p className="text-sm text-red-600">{toErrorMessage(error, '의무 일정을 불러오지 못했습니다.')}</p>

  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <div className="flex rounded-lg bg-slate-100 p-1">
          <button type="button" onClick={() => setParam('view', null)} className={tab(view === 'list')}>목록</button>
          <button type="button" onClick={() => setParam('view', 'calendar')} className={tab(view === 'calendar')}>캘린더</button>
        </div>
        <span className="text-sm text-slate-600">
          {items.length}건 · 기한 초과 <strong className="text-red-600">{items.filter((o) => o.status === 'OVERDUE').length}</strong>건
        </span>
        {data?.canEdit && data.hasGrant && (
          <button type="button" onClick={() => setForm({})} className={`${primaryButtonClass} ml-auto`}>+ 의무 일정</button>
        )}
      </div>

      {!data?.hasGrant ? (
        <p className="rounded-xl border border-dashed border-slate-300 py-12 text-center text-sm text-slate-400">
          협약 정보가 없습니다. "협약·비목" 탭에서 협약을 먼저 등록하세요.
        </p>
      ) : view === 'calendar' ? (
        <MonthCalendar month={month}
          items={items.filter((o) => o.deadline && o.deadline >= range.from && o.deadline <= range.to)}
          onMonthChange={(m) => setParam('month', m)} onOpen={(o) => setParam('obligation', String(o.obligationId))} />
      ) : items.length === 0 ? (
        <p className="rounded-xl border border-dashed border-slate-300 py-12 text-center text-sm text-slate-400">등록된 의무 일정이 없습니다.</p>
      ) : (
        <div className="overflow-x-auto rounded-xl border border-slate-200 bg-white">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs text-slate-600">
              <tr>
                <th className="px-4 py-2.5 text-left">기한</th><th className="px-4 py-2.5 text-left">D-day</th>
                <th className="px-4 py-2.5 text-left">유형</th><th className="px-4 py-2.5 text-left">명칭</th>
                <th className="px-4 py-2.5 text-left">상태</th><th className="px-4 py-2.5 text-left">완료일</th>
              </tr>
            </thead>
            <tbody>
              {items.map((o) => (
                <tr key={o.obligationId} className={`border-t border-slate-100 ${o.status === 'OVERDUE' ? 'bg-red-50/50' : ''}`}>
                  <td className="px-4 py-3">{formatDate(o.deadline)}</td>
                  <td className={`px-4 py-3 text-xs font-semibold ${(o.dDay ?? 0) > 0 ? 'text-red-600' : 'text-blue-600'}`}>
                    {o.status === 'DONE' ? '' : displayDDay(o.dDay ?? 0)}
                  </td>
                  <td className="px-4 py-3 text-slate-600">{OBLIGATION_TYPE_LABEL[o.type ?? ''] ?? o.type}</td>
                  <td className="px-4 py-3">
                    <button type="button" onClick={() => setParam('obligation', String(o.obligationId))}
                      className="font-medium text-slate-900 hover:text-blue-600 hover:underline">{o.title}</button>
                  </td>
                  <td className="px-4 py-3">
                    <span className={`rounded-full px-2 py-0.5 text-xs ${OBLIGATION_STATUS_COLOR[o.status ?? '']}`}>{OBLIGATION_STATUS_LABEL[o.status ?? ''] ?? o.status}</span>
                  </td>
                  <td className="px-4 py-3">{o.doneDate ? formatDate(o.doneDate) : ''}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {open && !form && (
        <ObligationDetailModal projectId={projectId} obligation={open} canEdit={!!data?.canEdit}
          onEdit={() => setForm({ obligation: open })} onChanged={onChanged} onClose={() => setParam('obligation', null)} />
      )}
      {form && (
        <ObligationFormModal projectId={projectId} obligation={form.obligation} onClose={() => setForm(null)} onSaved={onChanged} />
      )}
    </>
  )
}
