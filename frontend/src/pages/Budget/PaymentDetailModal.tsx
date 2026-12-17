import { useState } from 'react'
import { useDeletePayment, useGetPayment } from '@/api/generated/budget/budget'
import type { BudgetLineResponse, PaymentResponse } from '@/api/generated/model'
import { Modal, dangerButtonClass, secondaryButtonClass } from '@/components/Modal'
import { DeleteConfirmModal } from '@/features/gantt/DeleteConfirmModal'
import { EvidenceChecklist } from '@/features/evidence/EvidenceChecklist'
import { CollabSection } from '@/features/records/CollabSection'
import { toErrorMessage } from '@/lib/api-error'
import { EXECUTOR_LABEL, PAY_TYPE_LABEL, PAYMENT_STATUS_COLOR, PAYMENT_STATUS_LABEL, TIMING_LABEL } from '@/lib/constants'
import { formatDate } from '@/lib/date'
import { formatMillion } from '@/lib/money'

/** 집행 항목 상세: 계획·실집행, 결재 문서, 증빙(공통 첨부)·댓글. 수정·삭제는 PM만 */
export function PaymentDetailModal({ projectId, paymentId, canEdit, lines, onEdit, onChanged, onClose }: {
  projectId: number; paymentId: number; canEdit: boolean
  /** 정부사업의 비목 (사내 사업이면 undefined) */
  lines?: BudgetLineResponse[]
  onEdit: (p: PaymentResponse) => void; onChanged: () => void; onClose: () => void
}) {
  const { data: p, isLoading, isError, error } = useGetPayment(projectId, paymentId)
  const [deleting, setDeleting] = useState(false)
  const del = useDeletePayment({ mutation: { onSuccess: () => { setDeleting(false); onChanged(); onClose() } } })

  const amount = (v?: number) => (p?.amountMasked ? '금액 비공개' : formatMillion(v))
  const row = (k: string, v: React.ReactNode) => (
    <div className="grid grid-cols-[7rem_1fr] gap-2 py-1.5 text-sm"><dt className="text-slate-500">{k}</dt><dd className="text-slate-900">{v}</dd></div>
  )

  return (
    <>
      <Modal title={p?.name ?? '집행 항목'} subtitle={p ? `${PAY_TYPE_LABEL[p.payType ?? ''] ?? p.payType} · ${TIMING_LABEL[p.timing ?? ''] ?? ''}` : undefined}
        onClose={onClose} widthClass="max-w-2xl"
        footer={canEdit && p ? <>
          {p.source === 'WA'
            ? <span className="mr-auto text-xs text-slate-500">법인카드 항목은 법인카드 탭에서 연결을 해제합니다</span>
            : <button type="button" onClick={() => setDeleting(true)} className={dangerButtonClass}>삭제</button>}
          <button type="button" onClick={() => onEdit(p)} className={secondaryButtonClass}>수정</button>
        </> : undefined}>
        {isLoading && <div className="m-6 h-32 animate-pulse rounded bg-slate-100" />}
        {isError && <p className="px-6 py-5 text-sm text-red-600">{toErrorMessage(error, '집행 항목을 불러오지 못했습니다.')}</p>}
        {p && (
          <>
            <dl className="px-6 py-4">
              {row('상태', <span className={`rounded-full px-2 py-0.5 text-xs ${PAYMENT_STATUS_COLOR[p.status ?? '']}`}>{PAYMENT_STATUS_LABEL[p.status ?? ''] ?? p.status}</span>)}
              {row('집행 주체', p.executorType ? EXECUTOR_LABEL[p.executorType] : <span className="text-amber-700">미지정</span>)}
              {row('계획', <>{formatDate(p.plannedDate)} · {p.plannedMillion == null && !p.amountMasked ? <span className="text-amber-700">계획금액 미정</span> : amount(p.plannedMillion)}</>)}
              {row('실집행', p.actualDate ? <>{formatDate(p.actualDate)} · {amount(p.actualMillion)}</> : '—')}
              {row('결재 문서', p.approvalDocUrl
                ? <a href={p.approvalDocUrl} target="_blank" rel="noreferrer" className="text-blue-600 hover:underline">{p.approvalDocNo || p.approvalDocUrl}</a>
                : (p.approvalDocNo || '—'))}
              {lines && row('비목', lines.find((l) => l.lineId === p.budgetLineId)?.name ?? <span className="text-amber-700">미연결</span>)}
              {row('출처', p.source === 'WA' ? 'WA 법인카드' : '수동 입력')}
              {p.memo && row('비고', <span className="whitespace-pre-wrap">{p.memo}</span>)}
              {p.incomplete && (
                <p className="mt-2 rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-800">
                  입력이 불완전해 합계·월별에서 빠져 있습니다{p.checkFlag ? ' (입력 확인 필요)' : ''}.
                </p>
              )}
            </dl>
            {lines && <EvidenceChecklist projectId={projectId} targetType="PAYMENT" targetId={paymentId} />}
            <CollabSection projectId={projectId} targetType="PAYMENT" targetId={paymentId} attachmentTitle={lines ? '관련 문서' : '증빙 문서'} />
          </>
        )}
      </Modal>
      {deleting && p && (
        <DeleteConfirmModal title="집행 항목 삭제" targetName={p.name ?? ''} isPending={del.isPending} error={del.error}
          warning="댓글·증빙 링크 연결도 함께 정리됩니다."
          onConfirm={(reason) => del.mutate({ projectId, paymentId, data: { reason } })} onClose={() => setDeleting(false)} />
      )}
    </>
  )
}
