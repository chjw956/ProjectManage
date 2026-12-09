import { useState } from 'react'
import { useDiscardDecision, useGetDecision } from '@/api/generated/decision/decision'
import type { DecisionRef, DecisionResponse } from '@/api/generated/model'
import { FormError, Modal, ServerError, dangerButtonClass, inputClass, secondaryButtonClass } from '@/components/Modal'
import { CollabSection } from '@/features/records/CollabSection'
import { toErrorMessage } from '@/lib/api-error'
import { DECISION_STATUS_COLOR, DECISION_STATUS_LABEL } from '@/lib/constants'
import { formatDate } from '@/lib/date'

function RefLink({ label, d, onOpen }: { label: string; d: DecisionRef; onOpen: (id: number) => void }) {
  return (
    <p className="text-sm">
      <span className="text-xs text-slate-500">{label} </span>
      <button type="button" onClick={() => onOpen(d.decisionId!)} className="text-blue-600 hover:underline">
        {formatDate(d.decisionDate)} {d.content}
      </button>
    </p>
  )
}

function Block({ title, text }: { title: string; text?: string }) {
  if (!text) return null
  return (
    <div>
      <h3 className="text-xs font-medium text-slate-500">{title}</h3>
      <p className="mt-1 whitespace-pre-wrap text-sm text-slate-800">{text}</p>
    </div>
  )
}

/** 결정 상세: 배경·대안·이유, 이전/후속 결정, 근거 문서, 댓글. 변경·폐기는 활성 PM만 */
export function DecisionDetailModal({ projectId, decisionId, isPm, onOpen, onReplace, onChanged, onClose }: {
  projectId: number; decisionId: number; isPm: boolean; onOpen: (id: number) => void
  onReplace: (d: DecisionResponse) => void; onChanged: () => void; onClose: () => void
}) {
  const { data: d, isLoading, isError } = useGetDecision(projectId, decisionId)
  const [discarding, setDiscarding] = useState(false)
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const discard = useDiscardDecision({ mutation: { onSuccess: () => { onChanged(); setDiscarding(false) } } })

  return (
    <Modal title={d?.content ?? '결정'} subtitle={d ? `${formatDate(d.decisionDate)} · 결정자 ${d.decider ?? '—'}` : '결정'}
      onClose={onClose} widthClass="max-w-2xl">
      {isLoading && <div className="m-6 h-24 animate-pulse rounded bg-slate-100" />}
      {isError && <p className="px-6 py-5 text-sm text-red-600">결정을 불러오지 못했습니다.</p>}
      {d && (
        <>
          <div className="space-y-4 px-6 py-5">
            <div className="flex items-center gap-2">
              <span className={`rounded-full border px-2 py-0.5 text-xs font-medium ${DECISION_STATUS_COLOR[d.status ?? '']}`}>
                {DECISION_STATUS_LABEL[d.status ?? ''] ?? d.status}
              </span>
              {isPm && d.status === 'VALID' && !discarding && (
                <div className="ml-auto flex gap-2">
                  <button type="button" onClick={() => onReplace(d)} className={secondaryButtonClass}>변경</button>
                  <button type="button" onClick={() => setDiscarding(true)} className={secondaryButtonClass}>폐기</button>
                </div>
              )}
            </div>
            <Block title="배경" text={d.background} />
            <Block title="검토한 대안" text={d.alternatives} />
            <Block title="선택 이유" text={d.reason} />
            <Block title="영향 범위" text={d.impact} />
            {d.discardedReason && <Block title="폐기 사유" text={d.discardedReason} />}
            {(d.predecessor || d.successor) && (
              <div className="space-y-1 rounded-md bg-slate-50 px-3 py-2">
                {d.predecessor && <RefLink label="이전 결정" d={d.predecessor} onOpen={onOpen} />}
                {d.successor && <RefLink label="후속 결정" d={d.successor} onOpen={onOpen} />}
              </div>
            )}
            {discarding && (
              <div className="rounded-md border border-red-200 p-3">
                <label htmlFor="dec-discard" className="block text-sm font-medium text-gray-700">폐기 사유 <span className="text-red-500">*</span></label>
                <textarea id="dec-discard" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
                <FormError message={touched && !reason.trim() ? '사유를 입력하세요' : null} />
                <div className="mt-2 flex justify-end gap-2">
                  <button type="button" onClick={() => setDiscarding(false)} className={secondaryButtonClass}>취소</button>
                  <button type="button" className={dangerButtonClass}
                    onClick={() => { setTouched(true); if (reason.trim()) discard.mutate({ projectId, decisionId, data: { reason: reason.trim() } }) }}>
                    폐기
                  </button>
                </div>
              </div>
            )}
          </div>
          <ServerError message={discard.error ? toErrorMessage(discard.error) : null} />
          <CollabSection projectId={projectId} targetType="DECISION" targetId={decisionId} attachmentTitle="근거 문서·댓글" />
        </>
      )}
    </Modal>
  )
}
