import { useState } from 'react'
import { useCreateDecision } from '@/api/generated/decision/decision'
import type { DecisionResponse, MemberResponse } from '@/api/generated/model'
import { FormError, Modal, ServerError, inputClass, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'

/** 결정 등록. replaces를 주면 그 결정을 바꾸는 새 결정(이전 결정은 "변경됨"). 선택 이유 필수 */
export function DecisionFormModal({ projectId, replaces, members, meUserId, onClose, onSaved }: {
  projectId: number; replaces?: DecisionResponse; members: MemberResponse[]; meUserId?: number
  onClose: () => void; onSaved: (id?: number) => void
}) {
  const [decisionDate, setDecisionDate] = useState(() => new Date().toISOString().slice(0, 10))
  const [content, setContent] = useState('')
  const [background, setBackground] = useState(replaces?.background ?? '')
  const [alternatives, setAlternatives] = useState('')
  const [reason, setReason] = useState('')
  const [impact, setImpact] = useState(replaces?.impact ?? '')
  const [decider, setDecider] = useState(meUserId != null ? String(meUserId) : '')
  const [touched, setTouched] = useState(false)
  const create = useCreateDecision({ mutation: { onSuccess: (d) => { onSaved(d.decisionId); onClose() } } })

  const submit = () => {
    setTouched(true)
    if (!content.trim() || !reason.trim()) return
    create.mutate({ projectId, data: {
      decisionDate, content: content.trim(), reason: reason.trim(),
      ...(background.trim() ? { background: background.trim() } : {}),
      ...(alternatives.trim() ? { alternatives: alternatives.trim() } : {}),
      ...(impact.trim() ? { impact: impact.trim() } : {}),
      ...(decider ? { deciderUserId: Number(decider) } : {}),
      ...(replaces ? { replacesDecisionId: replaces.decisionId } : {}),
    } })
  }
  const field = (id: string, label: string, value: string, set: (v: string) => void, opts: { required?: boolean; rows?: number; hint?: string } = {}) => (
    <div>
      <label htmlFor={id} className="block text-sm font-medium text-gray-700">
        {label} {opts.required && <span className="text-red-500">*</span>}
        {opts.hint && <span className="ml-1 text-xs font-normal text-slate-400">{opts.hint}</span>}
      </label>
      <textarea id={id} rows={opts.rows ?? 2} value={value} onChange={(e) => set(e.target.value)} className={inputClass} />
      {opts.required && <FormError message={touched && !value.trim() ? `${label}을(를) 입력하세요` : null} />}
    </div>
  )

  return (
    <Modal title={replaces ? '결정 변경' : '결정 등록'} subtitle={replaces ? `이전 결정: ${replaces.content}` : undefined}
      onClose={onClose} widthClass="max-w-2xl"
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" onClick={submit} disabled={create.isPending} className={primaryButtonClass}>{replaces ? '변경 등록' : '등록'}</button>
      </>}>
      <div className="space-y-4 px-6 py-5">
        {replaces && (
          <p className="rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-800">
            결정은 고치지 않고 새 결정으로 바꿉니다. 등록하면 이전 결정은 "변경됨"이 되고 이 결정과 연결됩니다.
          </p>
        )}
        <div className="grid grid-cols-2 gap-3">
          <div>
            <label htmlFor="dec-date" className="block text-sm font-medium text-gray-700">결정 일자</label>
            <input id="dec-date" type="date" value={decisionDate} onChange={(e) => setDecisionDate(e.target.value)} className={inputClass} />
          </div>
          <div>
            <label htmlFor="dec-decider" className="block text-sm font-medium text-gray-700">결정자</label>
            <select id="dec-decider" value={decider} onChange={(e) => setDecider(e.target.value)} className={inputClass}>
              {members.map((m) => <option key={m.userId} value={String(m.userId)}>{m.displayName}</option>)}
            </select>
          </div>
        </div>
        {field('dec-content', '결정 내용', content, setContent, { required: true, hint: '"무엇을 + 결과"로' })}
        {field('dec-background', '배경', background, setBackground, { hint: '당시 상황' })}
        {field('dec-alternatives', '검토한 대안', alternatives, setAlternatives)}
        {field('dec-reason', '선택 이유', reason, setReason, { required: true, rows: 3 })}
        {field('dec-impact', '영향 범위', impact, setImpact, { rows: 1 })}
        <p className="text-xs text-slate-500">근거 문서는 등록한 뒤 상세 창에서 붙입니다.</p>
      </div>
      <ServerError message={create.error ? toErrorMessage(create.error) : null} />
    </Modal>
  )
}
