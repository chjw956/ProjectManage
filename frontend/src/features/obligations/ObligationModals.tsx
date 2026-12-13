import { useState } from 'react'
import {
  useCompleteObligation, useCreateObligation, useDeleteObligation, useReopenObligation, useUpdateObligation,
} from '@/api/generated/obligation/obligation'
import type { ObligationResponse } from '@/api/generated/model'
import {
  FormError, Modal, ServerError, dangerButtonClass, inputClass, primaryButtonClass, secondaryButtonClass,
} from '@/components/Modal'
import { EvidenceChecklist } from '@/features/evidence/EvidenceChecklist'
import { DeleteConfirmModal } from '@/features/gantt/DeleteConfirmModal'
import { toErrorMessage } from '@/lib/api-error'
import {
  OBLIGATION_STATUS_COLOR, OBLIGATION_STATUS_LABEL, OBLIGATION_TYPES, OBLIGATION_TYPE_LABEL,
} from '@/lib/constants'
import { displayDDay, formatDate } from '@/lib/date'

function Label({ id, text, required }: { id: string; text: string; required?: boolean }) {
  return <label htmlFor={id} className="block text-sm font-medium text-gray-700">{text} {required && <span className="text-red-500">*</span>}</label>
}

/** 의무 일정 등록·수정. 수정에서 기한이 바뀌면 사유 필수 */
export function ObligationFormModal({ projectId, obligation, onClose, onSaved }: {
  projectId: number; obligation?: ObligationResponse; onClose: () => void; onSaved: () => void
}) {
  const [type, setType] = useState(obligation?.type ?? 'REPORT')
  const [title, setTitle] = useState(obligation?.title ?? '')
  const [deadline, setDeadline] = useState(obligation?.deadline ?? '')
  const [memo, setMemo] = useState(obligation?.memo ?? '')
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const done = { mutation: { onSuccess: () => { onSaved(); onClose() } } }
  const create = useCreateObligation(done)
  const update = useUpdateObligation(done)
  const mutation = obligation ? update : create
  const needsReason = !!obligation && deadline !== obligation.deadline

  const submit = () => {
    setTouched(true)
    if (!title.trim() || !deadline || (needsReason && !reason.trim())) return
    const data = {
      type, title: title.trim(), deadline,
      ...(memo.trim() ? { memo: memo.trim() } : {}),
      ...(reason.trim() ? { reason: reason.trim() } : {}),
    }
    if (obligation) update.mutate({ projectId, obligationId: obligation.obligationId!, data })
    else create.mutate({ projectId, data })
  }

  return (
    <Modal title={obligation ? '의무 일정 수정' : '의무 일정 등록'} onClose={onClose}
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" onClick={submit} disabled={mutation.isPending} className={primaryButtonClass}>저장</button>
      </>}>
      <div className="space-y-4 px-6 py-5">
        <div className="grid grid-cols-2 gap-3">
          <div>
            <Label id="obl-type" text="유형" required />
            <select id="obl-type" value={type} onChange={(e) => setType(e.target.value)} className={inputClass}>
              {OBLIGATION_TYPES.map((t) => <option key={t} value={t}>{OBLIGATION_TYPE_LABEL[t]}</option>)}
            </select>
          </div>
          <div>
            <Label id="obl-deadline" text="기한" required />
            <input id="obl-deadline" type="date" value={deadline} onChange={(e) => setDeadline(e.target.value)} className={inputClass} />
            <FormError message={touched && !deadline ? '기한을 입력하세요' : null} />
          </div>
        </div>
        <div>
          <Label id="obl-title" text="명칭" required />
          <input id="obl-title" value={title} onChange={(e) => setTitle(e.target.value)} placeholder="예: 1차년도 중간보고" className={inputClass} />
          <FormError message={touched && !title.trim() ? '명칭을 입력하세요' : null} />
        </div>
        <div>
          <Label id="obl-memo" text="메모" />
          <textarea id="obl-memo" rows={2} value={memo} onChange={(e) => setMemo(e.target.value)} className={inputClass} />
        </div>
        {needsReason && (
          <div>
            <Label id="obl-reason" text="기한 변경 사유" required />
            <textarea id="obl-reason" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass}
              placeholder="예: 전담기관 기한 연장 공문 (타임라인에 남습니다)" />
            <FormError message={touched && !reason.trim() ? '기한 변경 사유를 입력하세요' : null} />
          </div>
        )}
      </div>
      <ServerError message={mutation.error ? toErrorMessage(mutation.error) : null} />
    </Modal>
  )
}

/** 의무 일정 상세: 완료 처리(완료일·제출본 링크), 완료 취소(사유), 수정·삭제. 쓰기는 PM만 */
export function ObligationDetailModal({ projectId, obligation: o, canEdit, showProject, onEdit, onChanged, onClose }: {
  projectId: number; obligation: ObligationResponse; canEdit: boolean; showProject?: boolean
  onEdit: () => void; onChanged: () => void; onClose: () => void
}) {
  const [mode, setMode] = useState<'view' | 'complete' | 'reopen' | 'delete'>('view')
  const [doneDate, setDoneDate] = useState(() => new Date().toLocaleDateString('sv-SE'))
  const [url, setUrl] = useState('')
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const after = { mutation: { onSuccess: () => { onChanged(); onClose() } } }
  const complete = useCompleteObligation(after)
  const reopen = useReopenObligation(after)
  const del = useDeleteObligation(after)
  const id = o.obligationId!

  const row = (k: string, v: React.ReactNode) => (
    <div className="grid grid-cols-[6rem_1fr] gap-2 py-1.5 text-sm"><dt className="text-slate-500">{k}</dt><dd className="text-slate-900">{v}</dd></div>
  )

  if (mode === 'delete') {
    return (
      <DeleteConfirmModal title="의무 일정 삭제" targetName={o.title ?? ''} details={`기한 ${formatDate(o.deadline)}`}
        isPending={del.isPending} error={del.error}
        onConfirm={(r) => del.mutate({ projectId, obligationId: id, data: { reason: r } })} onClose={() => setMode('view')} />
    )
  }

  const footer = !canEdit ? undefined
    : mode === 'complete' ? <>
        <button type="button" onClick={() => setMode('view')} className={secondaryButtonClass}>뒤로</button>
        <button type="button" disabled={complete.isPending} className={primaryButtonClass}
          onClick={() => complete.mutate({ projectId, obligationId: id, data: { doneDate, ...(url.trim() ? { submissionUrl: url.trim() } : {}) } })}>
          완료 처리
        </button>
      </>
    : mode === 'reopen' ? <>
        <button type="button" onClick={() => setMode('view')} className={secondaryButtonClass}>뒤로</button>
        <button type="button" disabled={reopen.isPending} className={dangerButtonClass}
          onClick={() => { setTouched(true); if (reason.trim()) reopen.mutate({ projectId, obligationId: id, data: { reason: reason.trim() } }) }}>
          완료 취소
        </button>
      </>
    : <>
        <button type="button" onClick={() => setMode('delete')} className="mr-auto text-sm text-red-600 hover:underline">삭제</button>
        <button type="button" onClick={onEdit} className={secondaryButtonClass}>수정</button>
        {o.status === 'DONE'
          ? <button type="button" onClick={() => setMode('reopen')} className={secondaryButtonClass}>완료 취소</button>
          : <button type="button" onClick={() => setMode('complete')} className={primaryButtonClass}>완료 처리</button>}
      </>

  const error = complete.error ?? reopen.error
  return (
    <Modal widthClass="max-w-2xl" title={o.title} subtitle={`${showProject ? `${o.projectName} · ` : ''}${OBLIGATION_TYPE_LABEL[o.type ?? ''] ?? o.type}`}
      onClose={onClose} footer={footer}>
      <dl className="px-6 py-4">
        {row('상태', <>
          <span className={`rounded-full px-2 py-0.5 text-xs ${OBLIGATION_STATUS_COLOR[o.status ?? '']}`}>{OBLIGATION_STATUS_LABEL[o.status ?? ''] ?? o.status}</span>
          {o.status !== 'DONE' && <span className={`ml-2 text-xs font-semibold ${(o.dDay ?? 0) > 0 ? 'text-red-600' : 'text-blue-600'}`}>{displayDDay(o.dDay ?? 0)}</span>}
        </>)}
        {row('기한', formatDate(o.deadline))}
        {o.doneDate && row('완료일', formatDate(o.doneDate))}
        {o.submissionUrl && row('제출본', <a href={o.submissionUrl} target="_blank" rel="noreferrer" className="break-all text-blue-600 hover:underline">{o.submissionUrl}</a>)}
        {o.memo && row('메모', <span className="whitespace-pre-wrap">{o.memo}</span>)}
      </dl>
      {mode === 'view' && <EvidenceChecklist projectId={projectId} targetType="OBLIGATION" targetId={id} />}
      {mode === 'complete' && (
        <div className="space-y-3 border-t border-slate-100 px-6 py-4">
          <div>
            <Label id="obl-done" text="완료일" />
            <input id="obl-done" type="date" value={doneDate} onChange={(e) => setDoneDate(e.target.value)} className={inputClass} />
          </div>
          <div>
            <Label id="obl-url" text="제출본 링크" />
            <input id="obl-url" type="url" value={url} onChange={(e) => setUrl(e.target.value)} placeholder="https://" className={inputClass} />
          </div>
          <p className="text-xs text-slate-500">완료 처리는 타임라인에 주요 사건으로 남습니다.</p>
        </div>
      )}
      {mode === 'reopen' && (
        <div className="border-t border-slate-100 px-6 py-4">
          <Label id="obl-reopen" text="완료 취소 사유" required />
          <textarea id="obl-reopen" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
          <FormError message={touched && !reason.trim() ? '완료 취소 사유를 입력하세요' : null} />
        </div>
      )}
      <ServerError message={error ? toErrorMessage(error) : null} />
    </Modal>
  )
}
