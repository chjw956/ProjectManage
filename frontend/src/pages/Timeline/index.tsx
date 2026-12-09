import { useEffect, useState } from 'react'
import { useParams, useSearchParams } from 'react-router-dom'
import { useListTimeline } from '@/api/generated/timeline/timeline'
import type { TimelineItem } from '@/api/generated/model'
import { toErrorMessage } from '@/lib/api-error'
import { EVENT_TYPE_GROUPS, EVENT_TYPE_LABEL } from '@/lib/constants'
import { formatDate } from '@/lib/date'

const PAGE_SIZE = 50

/** before/after JSON을 "키: 값" 목록으로. JSON이 아니면 원문 그대로 */
function stateLines(json?: string): string[] {
  if (!json) return []
  try {
    const v: unknown = JSON.parse(json)
    if (v && typeof v === 'object' && !Array.isArray(v)) {
      return Object.entries(v as Record<string, unknown>).map(([k, val]) => `${k}: ${val == null ? '—' : String(val)}`)
    }
    return [String(v)]
  } catch {
    return [json]
  }
}

function EventRow({ e }: { e: TimelineItem }) {
  const [open, setOpen] = useState(false)
  const before = stateLines(e.beforeState)
  const after = stateLines(e.afterState)
  const hasDiff = before.length > 0 || after.length > 0
  return (
    <li className="flex gap-3 py-3">
      <span className={`mt-0.5 h-fit shrink-0 rounded px-1.5 py-0.5 text-xs font-medium ${
        (e.importance ?? 1) >= 2 ? 'bg-blue-50 text-blue-700' : 'bg-slate-100 text-slate-500'}`}>
        {EVENT_TYPE_LABEL[e.type ?? ''] ?? e.type}
      </span>
      <div className="min-w-0 flex-1">
        <p className={`text-sm ${(e.importance ?? 1) >= 2 ? 'font-semibold text-slate-900' : (e.importance === 0 ? 'text-slate-500' : 'text-slate-800')}`}>
          {e.summary}
        </p>
        {e.reason && <p className="mt-0.5 text-xs text-slate-600"><span className="text-slate-400">사유 </span>{e.reason}</p>}
        <div className="mt-0.5 flex flex-wrap items-center gap-x-3 text-xs text-slate-400">
          {e.author && <span>{e.author}{e.source === 'AUTO' ? ' (자동)' : ''}</span>}
          {hasDiff && (
            <button type="button" aria-expanded={open} onClick={() => setOpen(!open)} className="text-blue-600 hover:underline">
              {open ? '변경 내용 접기' : '변경 전·후 보기'}
            </button>
          )}
          {(e.documents ?? []).map((d) => (
            d.source === 'URL'
              ? <a key={d.documentId} href={d.location} target="_blank" rel="noreferrer" className="text-blue-600 hover:underline">📎 {d.title}</a>
              : <span key={d.documentId} title={d.location} className="text-slate-500">📎 {d.title} (NAS)</span>
          ))}
        </div>
        {open && (
          <div className="mt-2 grid grid-cols-2 gap-2 text-xs">
            <div className="rounded bg-slate-50 p-2"><p className="mb-1 font-medium text-slate-500">변경 전</p>{before.map((l) => <p key={l}>{l}</p>)}{before.length === 0 && <p>—</p>}</div>
            <div className="rounded bg-blue-50 p-2"><p className="mb-1 font-medium text-slate-500">변경 후</p>{after.map((l) => <p key={l}>{l}</p>)}{after.length === 0 && <p>—</p>}</div>
          </div>
        )}
      </div>
    </li>
  )
}

/** 필터 줄 입력: 공용 inputClass는 block w-full이라 한 줄에 놓이지 않는다 */
const filterInputClass =
  'rounded-md border border-gray-300 px-2 py-1 text-sm focus:border-blue-500 focus:outline-none'

/** 히스토리 타임라인 (design 4.3, slice-collab-work §F). 필터는 URL에 둔다 */
export function TimelinePage() {
  const { projectId: pid } = useParams<{ projectId: string }>()
  const projectId = Number(pid)
  const [params, setParams] = useSearchParams()
  const major = params.get('major') === '1'
  const groups = (params.get('groups') ?? '').split(',').filter(Boolean)
  const q = params.get('q') ?? ''
  const from = params.get('from') ?? ''
  const to = params.get('to') ?? ''
  const page = Number(params.get('page') ?? '0')
  const set = (patch: Record<string, string | null>, keepPage = false) => {
    const next = new URLSearchParams(params)
    Object.entries(patch).forEach(([k, v]) => (v ? next.set(k, v) : next.delete(k)))
    if (!keepPage) next.delete('page')
    setParams(next, { replace: true })
  }

  // 검색어는 입력이 멈춘 뒤 반영
  const [qInput, setQInput] = useState(q)
  useEffect(() => {
    const t = setTimeout(() => { if (qInput !== q) set({ q: qInput.trim() || null }) }, 300)
    return () => clearTimeout(t)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [qInput])

  const types = EVENT_TYPE_GROUPS.filter((g) => groups.includes(g.key)).flatMap((g) => g.types)
  const { data, isLoading, isError, error } = useListTimeline(projectId, {
    ...(major ? { major: true } : {}),
    ...(types.length ? { types } : {}),
    ...(q ? { q } : {}),
    ...(from ? { from } : {}),
    ...(to ? { to } : {}),
    page, size: PAGE_SIZE,
  })

  const byDate = new Map<string, TimelineItem[]>()
  ;(data?.items ?? []).forEach((e) => {
    const k = e.eventDate ?? ''
    byDate.set(k, [...(byDate.get(k) ?? []), e])
  })
  const total = data?.total ?? 0
  const lastPage = Math.max(0, Math.ceil(total / PAGE_SIZE) - 1)

  return (
    <div className="flex flex-1 flex-col p-6">
      <div className="mb-4">
        <h1 className="text-xl font-bold text-slate-900">타임라인</h1>
        <p className="mt-1 text-xs text-slate-500">사업에서 일어난 일을 시간순으로 봅니다. 굵은 항목은 주요 사건(착수·결정·주간 업데이트·상급 이슈)입니다.</p>
      </div>

      <div className="mb-4 flex flex-wrap items-center gap-2 rounded-xl border border-slate-200 bg-white p-3">
        <label className="flex items-center gap-1.5 text-sm text-slate-700">
          <input type="checkbox" checked={major} onChange={(e) => set({ major: e.target.checked ? '1' : null })} />
          주요 이벤트만
        </label>
        <span className="mx-1 h-5 w-px bg-slate-200" />
        <div role="group" aria-label="유형 필터" className="flex flex-wrap gap-1">
          {EVENT_TYPE_GROUPS.map((g) => {
            const on = groups.includes(g.key)
            return (
              <button key={g.key} type="button" aria-pressed={on}
                onClick={() => set({ groups: (on ? groups.filter((x) => x !== g.key) : [...groups, g.key]).join(',') || null })}
                className={`rounded-full border px-2.5 py-0.5 text-xs ${on ? 'border-blue-500 bg-blue-50 text-blue-700' : 'border-slate-300 text-slate-600 hover:bg-slate-50'}`}>
                {g.label}
              </button>
            )
          })}
        </div>
        <div className="ml-auto flex flex-wrap items-center gap-2">
          <input aria-label="시작일" type="date" value={from} onChange={(e) => set({ from: e.target.value || null })} className={`${filterInputClass} w-36`} />
          <span className="text-slate-400">~</span>
          <input aria-label="종료일" type="date" value={to} onChange={(e) => set({ to: e.target.value || null })} className={`${filterInputClass} w-36`} />
          <input aria-label="키워드 검색" placeholder="요약·사유 검색" value={qInput} onChange={(e) => setQInput(e.target.value)}
            className={`${filterInputClass} w-44`} />
        </div>
      </div>

      {isLoading && <div className="h-40 animate-pulse rounded-xl bg-slate-100" />}
      {isError && <p className="text-sm text-red-600">{toErrorMessage(error, '타임라인을 불러오지 못했습니다.')}</p>}
      {data && total === 0 && (
        <p className="rounded-xl border border-dashed border-slate-300 py-12 text-center text-sm text-slate-400">조건에 맞는 이벤트가 없습니다.</p>
      )}
      {data && total > 0 && (
        <>
          <p className="mb-2 text-xs text-slate-500">{total}건</p>
          <div className="space-y-4">
            {[...byDate.entries()].map(([date, events]) => (
              <section key={date} aria-label={formatDate(date)} className="rounded-xl border border-slate-200 bg-white px-5 py-2">
                <h2 className="border-b border-slate-100 py-2 text-xs font-semibold text-slate-500">{formatDate(date)}</h2>
                <ul className="divide-y divide-slate-50">{events.map((e) => <EventRow key={e.eventId} e={e} />)}</ul>
              </section>
            ))}
          </div>
          {lastPage > 0 && (
            <div className="mt-4 flex items-center justify-center gap-3 text-sm">
              <button type="button" disabled={page <= 0} onClick={() => set({ page: page - 1 > 0 ? String(page - 1) : null }, true)}
                className="rounded border border-slate-300 px-3 py-1 disabled:opacity-40">이전</button>
              <span className="text-slate-500">{page + 1} / {lastPage + 1}</span>
              <button type="button" disabled={page >= lastPage} onClick={() => set({ page: String(page + 1) }, true)}
                className="rounded border border-slate-300 px-3 py-1 disabled:opacity-40">다음</button>
            </div>
          )}
        </>
      )}
    </div>
  )
}
