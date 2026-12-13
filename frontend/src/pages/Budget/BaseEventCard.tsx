import { useState } from 'react'
import { useSaveBaseEvent } from '@/api/generated/budget/budget'
import type { BaseEventResponse } from '@/api/generated/model'
import { FormError, ServerError, inputClass, primaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { formatDate } from '@/lib/date'

/**
 * 기준 이벤트 (예: JV 설립). 사업당 1개. 예정일이 바뀌면(미정 ↔ 날짜 포함) 사유 필수 → 타임라인 BASE_EVENT_CHANGED.
 * 이름·메모만 바꾸면 사유 없이 저장한다. 쓰기는 활성 PM만.
 */
export function BaseEventCard({ projectId, baseEvent, canEdit, onSaved }: {
  projectId: number; baseEvent?: BaseEventResponse; canEdit: boolean; onSaved: () => void
}) {
  const [name, setName] = useState(baseEvent?.name ?? 'JV 설립')
  const [date, setDate] = useState(baseEvent?.plannedDate ?? '')
  const [memo, setMemo] = useState(baseEvent?.memo ?? '')
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const save = useSaveBaseEvent({ mutation: { onSuccess: () => { setReason(''); setTouched(false); onSaved() } } })

  const dateChanged = (date || null) !== (baseEvent?.plannedDate ?? null)
  const dirty = dateChanged || name.trim() !== (baseEvent?.name ?? '') || memo.trim() !== (baseEvent?.memo ?? '')
  const submit = (nextDate: string) => {
    setTouched(true)
    const changed = (nextDate || null) !== (baseEvent?.plannedDate ?? null)
    if (!name.trim() || (changed && !reason.trim())) return
    save.mutate({ projectId, data: {
      name: name.trim(),
      ...(nextDate ? { plannedDate: nextDate } : {}),
      ...(memo.trim() ? { memo: memo.trim() } : {}),
      ...(reason.trim() ? { reason: reason.trim() } : {}),
    } })
  }

  const help = '확정 전이면 비워 두세요. 예정일을 기준으로 집행 시기가 자동 분류됩니다(실집행일, 없으면 계획일이 예정일보다 앞서면 설립 전·선투자, 같거나 뒤면 설립 후).'

  if (!canEdit) {
    return (
      <section className="rounded-xl border border-slate-200 bg-white p-5">
        <div className="flex flex-wrap items-baseline gap-3">
          <h2 className="text-base font-bold text-slate-900">{baseEvent?.name ?? '기준 이벤트 없음'}</h2>
          <span className="text-sm text-slate-700">{baseEvent?.plannedDate ? formatDate(baseEvent.plannedDate) : '미정'}</span>
          {baseEvent?.memo && <span className="text-sm text-slate-500">{baseEvent.memo}</span>}
        </div>
        <p className="mt-1 text-xs text-slate-500">{help} 기준일은 PM이 바꿉니다.</p>
      </section>
    )
  }

  return (
    <section className="rounded-xl border border-slate-200 bg-white p-5">
      <div className="flex flex-wrap items-baseline gap-3">
        <label htmlFor="be-name" className="sr-only">기준 이벤트 이름</label>
        <input id="be-name" value={name} onChange={(e) => setName(e.target.value)}
          className="w-40 border-b border-transparent text-base font-bold text-slate-900 hover:border-slate-300 focus:border-blue-500 focus:outline-none" />
        <p className="text-xs text-slate-500">{help}</p>
      </div>
      <FormError message={touched && !name.trim() ? '이름을 입력하세요' : null} />
      <div className="mt-3 flex flex-wrap items-end gap-3">
        <div>
          <label htmlFor="be-date" className="block text-xs text-slate-500">예정일</label>
          <input id="be-date" type="date" value={date} onChange={(e) => setDate(e.target.value)} className={inputClass} />
        </div>
        <div className="min-w-60 flex-1">
          <label htmlFor="be-memo" className="block text-xs text-slate-500">메모</label>
          <input id="be-memo" value={memo} onChange={(e) => setMemo(e.target.value)} className={inputClass} />
        </div>
        {dateChanged && (
          <div className="min-w-60 flex-1">
            <label htmlFor="be-reason" className="block text-xs text-slate-500">변경 사유 <span className="text-red-500">*</span></label>
            <input id="be-reason" value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass}
              placeholder="기준일을 바꾸는 이유 (타임라인에 남습니다)" />
          </div>
        )}
        <button type="button" onClick={() => submit(date)} disabled={!dirty || save.isPending} className={primaryButtonClass}>저장</button>
        {baseEvent?.plannedDate && (
          <button type="button" onClick={() => setDate('')} className="px-2 py-2 text-sm text-slate-700 hover:underline">미정으로 되돌리기</button>
        )}
      </div>
      <FormError message={touched && dateChanged && !reason.trim() ? '기준일을 바꾸려면 사유를 입력하세요' : null} />
      <ServerError message={save.error ? toErrorMessage(save.error) : null} />
    </section>
  )
}
