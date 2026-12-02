import { useState } from 'react'
import { FormError, Modal, inputClass, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { TASK_STATUS_LABEL } from '@/lib/constants'

/** 업무 카드 상태 되돌림 사유 (정방향은 사유 없음, 결정 D-5) */
export function RollbackReasonModal({ cardName, from, to, onCancel, onConfirm }: {
  cardName: string; from: string; to: string; onCancel: () => void; onConfirm: (reason: string) => void
}) {
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const submit = () => {
    setTouched(true)
    if (reason.trim()) onConfirm(reason.trim())
  }
  return (
    <Modal title="상태 되돌리기" subtitle={cardName} onClose={onCancel}
      footer={
        <>
          <button type="button" onClick={onCancel} className={secondaryButtonClass}>취소</button>
          <button type="button" onClick={submit} className={primaryButtonClass}>되돌리기</button>
        </>
      }>
      <div className="space-y-3 px-6 py-5">
        <p className="text-sm text-slate-700">
          <strong>{TASK_STATUS_LABEL[from]}</strong> → <strong>{TASK_STATUS_LABEL[to]}</strong> 로 되돌립니다. 사유는 타임라인에 남습니다.
        </p>
        <label htmlFor="rollback-reason" className="block text-sm font-medium text-gray-700">
          되돌리는 사유 <span className="text-red-500">*</span>
        </label>
        <textarea id="rollback-reason" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
        <FormError message={touched && !reason.trim() ? '사유를 입력하세요' : null} />
      </div>
    </Modal>
  )
}
