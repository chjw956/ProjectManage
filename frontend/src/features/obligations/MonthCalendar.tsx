import { useState } from 'react'
import { addDays, addMonths, endOfMonth, format, parseISO } from 'date-fns'
import type { ObligationResponse } from '@/api/generated/model'
import { OBLIGATION_STATUS_LABEL, OBLIGATION_TYPE_COLOR } from '@/lib/constants'
import { calendarRange } from './calendar-utils'

const WEEKDAYS = ['월', '화', '수', '목', '금', '토', '일']

/**
 * 월 캘린더 (의무 일정). 날짜 칸에 유형 색 칩, 완료는 취소선, 기한 초과는 빨간 테두리.
 * 월 이동은 부모가 URL(month)로 관리한다.
 */
export function MonthCalendar({ month, items, showProject, onMonthChange, onOpen }: {
  month: Date
  items: ObligationResponse[]
  showProject?: boolean
  onMonthChange: (month: string) => void
  onOpen: (o: ObligationResponse) => void
}) {
  const { from } = calendarRange(month)
  const first = parseISO(from)
  const days = Array.from({ length: 42 }, (_, i) => addDays(first, i))
  const byDate = new Map<string, ObligationResponse[]>()
  items.forEach((o) => {
    if (!o.deadline) return
    byDate.set(o.deadline, [...(byDate.get(o.deadline) ?? []), o])
  })
  const [today] = useState(() => format(new Date(), 'yyyy-MM-dd'))
  const monthEnd = endOfMonth(month)
  const navBtn = 'rounded-md border border-slate-200 bg-white px-3 py-1.5 text-sm text-slate-700 hover:bg-slate-50'

  return (
    <div>
      <div className="mb-3 flex items-center gap-2">
        <button type="button" aria-label="이전 달" onClick={() => onMonthChange(format(addMonths(month, -1), 'yyyy-MM'))} className={navBtn}>←</button>
        <button type="button" onClick={() => onMonthChange(format(new Date(), 'yyyy-MM'))} className={navBtn}>이번 달</button>
        <button type="button" aria-label="다음 달" onClick={() => onMonthChange(format(addMonths(month, 1), 'yyyy-MM'))} className={navBtn}>→</button>
        <h2 className="ml-2 text-base font-semibold text-slate-900">{format(month, 'yyyy년 M월')}</h2>
      </div>
      <div className="grid grid-cols-7 overflow-hidden rounded-xl border border-slate-200 bg-white text-sm">
        {WEEKDAYS.map((d) => (
          <div key={d} className="border-b border-slate-200 bg-slate-50 px-2 py-1.5 text-center text-xs font-semibold text-slate-600">{d}</div>
        ))}
        {days.map((d) => {
          const key = format(d, 'yyyy-MM-dd')
          const inMonth = d >= month && d <= monthEnd
          return (
            <div key={key} data-testid={`day-${key}`}
              className={`min-h-24 border-b border-r border-slate-100 p-1.5 ${inMonth ? '' : 'bg-slate-50/70 text-slate-400'}`}>
              <div className={`mb-1 text-xs ${key === today ? 'inline-block rounded-full bg-red-500 px-1.5 font-bold text-white' : ''}`}>{d.getDate()}</div>
              <div className="space-y-1">
                {(byDate.get(key) ?? []).map((o) => (
                  <button key={o.obligationId} type="button" onClick={() => onOpen(o)}
                    title={`${o.title} · ${OBLIGATION_STATUS_LABEL[o.status ?? ''] ?? ''}`}
                    className={`block w-full truncate rounded border px-1.5 py-0.5 text-left text-xs ${OBLIGATION_TYPE_COLOR[o.type ?? 'OTHER']}
                      ${o.status === 'DONE' ? 'line-through opacity-60' : ''} ${o.status === 'OVERDUE' ? 'ring-1 ring-red-500' : ''}`}>
                    {showProject && <span className="font-semibold">{o.projectName} · </span>}{o.title}
                  </button>
                ))}
              </div>
            </div>
          )
        })}
      </div>
    </div>
  )
}
