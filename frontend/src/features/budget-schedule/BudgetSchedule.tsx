import { useRef, useState } from 'react'
import type { BaseEventResponse, PaymentResponse } from '@/api/generated/model'
import { buildTimeline, datePct, tickLabel, todayIso } from '@/features/gantt/gantt-utils'
import {
  PAY_TYPES, PAY_TYPE_LABEL, PAYMENT_STATUS_COLOR, PAYMENT_STATUS_LABEL, WEEK_COL_WIDTH_PX,
} from '@/lib/constants'
import { formatDate } from '@/lib/date'
import { paymentMeta } from './payment-meta'

const ROW_H = 60
const GROUP_H = 44
const LEFT_W = 340

/**
 * 예산 집행 일정 보기 (design 4.11). 구분별 그룹 + 항목 행,
 * 계획일 = 테두리 마름모, 실집행일 = 채운 원, 오늘 = 빨간 세로선, 기준 이벤트 = 보라 점선.
 * scale: week(1주 고정 폭, 가로 스크롤) / fit(전체 기간을 화면 폭에 맞춤)
 */
export function BudgetSchedule({ items, baseEvent, scale, onScaleChange, onOpen }: {
  items: PaymentResponse[]
  baseEvent?: BaseEventResponse
  scale: 'week' | 'fit'
  onScaleChange: (s: 'week' | 'fit') => void
  onOpen: (paymentId: number) => void
}) {
  const [collapsed, setCollapsed] = useState<Set<string>>(new Set())
  const scrollRef = useRef<HTMLDivElement>(null)
  const today = todayIso()
  const tl = buildTimeline([...items.flatMap((p) => [p.plannedDate, p.actualDate]), baseEvent?.plannedDate, today], today)
  const widthPx = scale === 'week' ? tl.ticks.length * WEEK_COL_WIDTH_PX : undefined
  const groups = PAY_TYPES.map((t) => ({ type: t, rows: items.filter((p) => p.payType === t) })).filter((g) => g.rows.length > 0)

  const scrollBy = (weeks: number) => scrollRef.current?.scrollBy({ left: weeks * WEEK_COL_WIDTH_PX, behavior: 'smooth' })
  const scrollToToday = () => {
    const el = scrollRef.current
    if (el && widthPx) el.scrollTo({ left: (datePct(today, tl) / 100) * widthPx - el.clientWidth / 3, behavior: 'smooth' })
  }
  const toggle = (t: string) => setCollapsed((prev) => {
    const next = new Set(prev)
    if (next.has(t)) next.delete(t)
    else next.add(t)
    return next
  })
  const navBtn = 'rounded-md border border-slate-200 bg-white px-3 py-1.5 text-sm text-slate-700 hover:bg-slate-50 disabled:opacity-40'
  const tab = (on: boolean) => `rounded-md px-3 py-1.5 text-sm ${on ? 'bg-white font-semibold text-blue-700 shadow-sm' : 'text-slate-600'}`

  const marker = (date: string | undefined, kind: 'plan' | 'actual', label: string) => {
    if (!date) return null
    const style = { left: `${datePct(date, tl) + 100 / tl.totalDays / 2}%` }
    return kind === 'plan'
      ? <span title={label} aria-label={label} style={style} className="absolute top-1/2 h-3 w-3 -translate-x-1/2 -translate-y-1/2 rotate-45 border-2 border-blue-700 bg-white" />
      : <span title={label} aria-label={label} style={style} className="absolute top-1/2 h-3 w-3 -translate-x-1/2 -translate-y-1/2 rounded-full bg-emerald-600" />
  }

  return (
    <div>
      <div className="mb-3 flex flex-wrap items-center gap-2">
        <button type="button" aria-label="이전" onClick={() => scrollBy(-4)} disabled={scale !== 'week'} className={navBtn}>←</button>
        <button type="button" onClick={scrollToToday} disabled={scale !== 'week'} className={navBtn}>오늘</button>
        <button type="button" aria-label="다음" onClick={() => scrollBy(4)} disabled={scale !== 'week'} className={navBtn}>→</button>
        <div className="flex rounded-lg bg-slate-100 p-1">
          <button type="button" onClick={() => onScaleChange('week')} className={tab(scale === 'week')}>주 단위</button>
          <button type="button" onClick={() => onScaleChange('fit')} className={tab(scale === 'fit')}>기간 축소</button>
        </div>
        <button type="button" onClick={() => setCollapsed(new Set())} className="px-2 text-sm text-slate-700 hover:underline">전체 펼치기</button>
        <button type="button" onClick={() => setCollapsed(new Set(PAY_TYPES))} className="px-2 text-sm text-slate-700 hover:underline">전체 접기</button>
        <span className="ml-auto flex items-center gap-3 text-xs text-slate-500">
          <span className="inline-block h-2.5 w-2.5 rotate-45 border-2 border-blue-700" /> 계획일
          <span className="inline-block h-2.5 w-2.5 rounded-full bg-emerald-600" /> 실집행일
          <span className="inline-block h-3 border-l-2 border-red-500" /> 오늘
          <span className="inline-block h-3 border-l-2 border-dashed border-violet-500" /> 기준 이벤트
        </span>
      </div>

      <div className="flex overflow-hidden rounded-xl border border-slate-200 bg-white">
        {/* 왼쪽 고정: 구분 / 항목 */}
        <div className="shrink-0 border-r border-slate-200" style={{ width: LEFT_W }}>
          <div className="flex h-14 items-center border-b border-slate-200 bg-slate-50 px-4 text-xs font-semibold text-slate-600">구분 / 항목</div>
          {groups.map((g) => (
            <div key={g.type}>
              <button type="button" onClick={() => toggle(g.type)} aria-expanded={!collapsed.has(g.type)}
                className="flex w-full items-center gap-2 border-b border-slate-100 bg-slate-50/60 px-4 text-left text-sm font-semibold text-slate-800" style={{ height: GROUP_H }}>
                <span className="text-xs text-slate-400">{collapsed.has(g.type) ? '▸' : '▾'}</span>
                {PAY_TYPE_LABEL[g.type]}
                <span className="ml-auto rounded-full bg-slate-200 px-2 text-xs font-medium text-slate-700">{g.rows.length}</span>
              </button>
              {!collapsed.has(g.type) && g.rows.map((p) => (
                <div key={p.paymentId} className="flex flex-col justify-center border-b border-slate-100 px-4" style={{ height: ROW_H }}>
                  <div className="flex items-center gap-2">
                    <button type="button" onClick={() => onOpen(p.paymentId!)} className="truncate text-sm font-medium text-slate-900 hover:text-blue-600 hover:underline">{p.name}</button>
                    <span className={`shrink-0 rounded-full px-2 py-0.5 text-xs ${PAYMENT_STATUS_COLOR[p.status ?? '']}`}>{PAYMENT_STATUS_LABEL[p.status ?? ''] ?? p.status}</span>
                  </div>
                  <p className="truncate text-xs text-slate-500">{paymentMeta(p)}</p>
                </div>
              ))}
            </div>
          ))}
        </div>

        {/* 오른쪽: 타임라인 */}
        <div ref={scrollRef} className="min-w-0 flex-1 overflow-x-auto">
          <div className="relative" style={{ width: widthPx ?? '100%' }}>
            <div className="relative h-14 border-b border-slate-200 bg-slate-50">
              {tl.ticks.map((t, i) => {
                const label = tickLabel(tl.ticks, i, scale === 'week')
                return (
                  <div key={t} className="absolute top-0 h-full border-l border-slate-200" style={{ left: `${(i / tl.ticks.length) * 100}%` }}>
                    {label && <span className={`absolute whitespace-nowrap pl-1 text-[11px] ${label.isMonth ? 'top-1 font-semibold text-slate-700' : 'top-7 text-slate-500'}`}>{label.text}</span>}
                  </div>
                )
              })}
            </div>
            {groups.map((g) => (
              <div key={g.type}>
                <div className="border-b border-slate-100 bg-slate-50/60" style={{ height: GROUP_H }} />
                {!collapsed.has(g.type) && g.rows.map((p) => (
                  <div key={p.paymentId} className="relative border-b border-slate-100" style={{ height: ROW_H }}>
                    {marker(p.plannedDate, 'plan', `계획일 ${formatDate(p.plannedDate)}`)}
                    {marker(p.actualDate, 'actual', `실집행일 ${formatDate(p.actualDate)}`)}
                  </div>
                ))}
              </div>
            ))}
            {/* 오늘선·기준 이벤트 점선 */}
            <div aria-hidden="true" className="pointer-events-none absolute bottom-0 top-0 border-l-2 border-red-500" style={{ left: `${datePct(today, tl)}%` }} />
            {baseEvent?.plannedDate && (
              <div className="pointer-events-none absolute bottom-0 top-0 border-l-2 border-dashed border-violet-500" style={{ left: `${datePct(baseEvent.plannedDate, tl)}%` }}>
                <span className="absolute top-14 ml-1 whitespace-nowrap rounded bg-violet-600 px-1.5 py-0.5 text-[11px] text-white">{baseEvent.name}</span>
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}
