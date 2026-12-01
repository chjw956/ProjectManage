import { useState } from 'react'
import { useRequestAccess } from '@/api/generated/access-grant/access-grant'
import {
  FormError, Modal, ServerError, inputClass, primaryButtonClass, secondaryButtonClass,
} from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'

/** PMO의 기밀 사업 열람 요청 (사업 PM 승인, 최대 30일, 조회만) */
export function AccessRequestModal({ projectId, projectName, onClose }: {
  projectId: number; projectName?: string; onClose: () => void
}) {
  const [reason, setReason] = useState('')
  const [days, setDays] = useState(7)
  const [touched, setTouched] = useState(false)
  const [done, setDone] = useState(false)
  const request = useRequestAccess({ mutation: { onSuccess: () => setDone(true) } })

  const daysValid = Number.isInteger(days) && days >= 1 && days <= 30
  const submit = () => {
    setTouched(true)
    if (!reason.trim() || !daysValid) return
    request.mutate({ projectId, data: { reason: reason.trim(), days } })
  }

  return (
    <Modal
      title="기밀 사업 열람 요청"
      subtitle={projectName}
      onClose={onClose}
      footer={
        done ? (
          <button type="button" onClick={onClose} className={primaryButtonClass}>닫기</button>
        ) : (
          <>
            <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
            <button type="button" onClick={submit} disabled={request.isPending} className={primaryButtonClass}>
              {request.isPending ? '요청 중…' : '요청'}
            </button>
          </>
        )
      }
    >
      {done ? (
        <p className="px-6 py-5 text-sm text-slate-700">
          요청했습니다. 사업 PM이 승인하면 알림으로 알려 드립니다.
        </p>
      ) : (
        <div className="space-y-4 px-6 py-5">
          <p className="text-xs text-slate-500">
            승인되면 요청한 기간 동안 <strong>조회만</strong> 할 수 있고, 조회 기록은 감사 로그에 남습니다.
          </p>
          <div>
            <label htmlFor="access-reason" className="block text-sm font-medium text-gray-700">
              사유 <span className="text-red-500">*</span>
            </label>
            <textarea id="access-reason" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
            <FormError message={touched && !reason.trim() ? '사유를 입력하세요' : null} />
          </div>
          <div>
            <label htmlFor="access-days" className="block text-sm font-medium text-gray-700">기간 (일, 최대 30)</label>
            <input id="access-days" type="number" min={1} max={30} value={days}
              onChange={(e) => setDays(Number(e.target.value))} className={inputClass} />
            <FormError message={touched && !daysValid ? '1~30일 사이로 입력하세요' : null} />
          </div>
        </div>
      )}
      <ServerError message={request.error ? toErrorMessage(request.error) : null} />
    </Modal>
  )
}
