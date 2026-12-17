import { useState } from 'react'
import { useCreatePayment, useUpdatePayment } from '@/api/generated/budget/budget'
import type { BudgetLineResponse, PaymentResponse } from '@/api/generated/model'
import { FormError, Modal, ServerError, inputClass, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { EXECUTORS, EXECUTOR_LABEL, PAY_TYPES, PAY_TYPE_LABEL } from '@/lib/constants'

const num = (s: string) => (s.trim() === '' ? undefined : Number(s))
const str = (n?: number | null) => (n == null ? '' : String(n))
const toMillion = (s: string) => {
  const n = num(s)
  return n == null || Number.isNaN(n) ? '' : `≈ ${Math.round(n / 1_000_000).toLocaleString('ko-KR')}백만원`
}

/**
 * 집행 항목 등록·수정 (slice-budget.md §B). 금액은 원 단위로 받는다(결정 B-8).
 * 사유: 계획일·계획금액 변경, 이미 집행된 항목의 실집행 수정·취소면 필수 (서버도 검사한다).
 * 법인카드(WA)에서 생긴 항목은 날짜·금액·비목이 WA 기준이라 잠근다 (slice-wa.md 결정 C-22).
 */
export function PaymentFormModal({ projectId, payment, lines, onClose, onSaved }: {
  projectId: number; payment?: PaymentResponse
  /** 정부사업의 비목 (사내 사업이면 undefined → 비목 칸 없음) */
  lines?: BudgetLineResponse[]
  onClose: () => void; onSaved: (id?: number) => void
}) {
  const [name, setName] = useState(payment?.name ?? '')
  const [payType, setPayType] = useState(payment?.payType ?? 'ADVANCE')
  const [executor, setExecutor] = useState(payment?.executorType ?? '')
  const [plannedDate, setPlannedDate] = useState(payment?.plannedDate ?? '')
  const [plannedAmount, setPlannedAmount] = useState(str(payment?.plannedAmount))
  const [actualDate, setActualDate] = useState(payment?.actualDate ?? '')
  const [actualAmount, setActualAmount] = useState(str(payment?.actualAmount))
  const [checkFlag, setCheckFlag] = useState(payment?.checkFlag ?? false)
  const [docNo, setDocNo] = useState(payment?.approvalDocNo ?? '')
  const [docUrl, setDocUrl] = useState(payment?.approvalDocUrl ?? '')
  const [memo, setMemo] = useState(payment?.memo ?? '')
  const [lineId, setLineId] = useState(payment?.budgetLineId != null ? String(payment.budgetLineId) : '')
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const done = (id?: number) => { onSaved(id); onClose() }
  const create = useCreatePayment({ mutation: { onSuccess: (p) => done(p.paymentId) } })
  const update = useUpdatePayment({ mutation: { onSuccess: (p) => done(p.paymentId) } })
  const mutation = payment ? update : create

  const fromWa = payment?.source === 'WA'
  const wasPaid = !!payment?.actualDate
  const needsReason = !!payment && (
    plannedDate !== (payment.plannedDate ?? '') || num(plannedAmount) !== (payment.plannedAmount ?? undefined)
    || (wasPaid && (actualDate !== (payment.actualDate ?? '') || num(actualAmount) !== (payment.actualAmount ?? undefined))))
  const pairError = !!actualDate !== (actualAmount.trim() !== '') ? '실집행일과 집행금액은 함께 입력하세요' : null

  const submit = () => {
    setTouched(true)
    if (!name.trim() || !plannedDate || pairError || (needsReason && !reason.trim())) return
    const data = {
      name: name.trim(), payType, plannedDate,
      ...(executor ? { executorType: executor } : {}),
      ...(num(plannedAmount) != null ? { plannedAmount: num(plannedAmount) } : {}),
      ...(actualDate ? { actualDate, actualAmount: num(actualAmount) } : {}),
      checkFlag,
      ...(docNo.trim() ? { approvalDocNo: docNo.trim() } : {}),
      ...(docUrl.trim() ? { approvalDocUrl: docUrl.trim() } : {}),
      ...(memo.trim() ? { memo: memo.trim() } : {}),
      ...(reason.trim() ? { reason: reason.trim() } : {}),
      ...(lineId ? { budgetLineId: Number(lineId) } : {}),
    }
    if (payment) update.mutate({ projectId, paymentId: payment.paymentId!, data })
    else create.mutate({ projectId, data })
  }

  const label = (id: string, text: string, required = false) => (
    <label htmlFor={id} className="block text-sm font-medium text-gray-700">{text} {required && <span className="text-red-500">*</span>}</label>
  )

  return (
    <Modal title={payment ? '집행 항목 수정' : '새 집행 항목'} onClose={onClose} widthClass="max-w-2xl"
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" onClick={submit} disabled={mutation.isPending} className={primaryButtonClass}>저장</button>
      </>}>
      <div className="space-y-4 px-6 py-5">
        {fromWa && (
          <p role="note" className="rounded-lg border border-blue-100 bg-blue-50 px-4 py-2.5 text-sm text-blue-800">
            법인카드(WA)에서 생긴 항목입니다. 날짜·금액은 WA 값을 따르고, 비목은 예산 화면 법인카드 탭에서 바꿉니다.
          </p>
        )}
        <div>
          {label('pay-name', '항목명', true)}
          <input id="pay-name" value={name} onChange={(e) => setName(e.target.value)} className={inputClass} />
          <FormError message={touched && !name.trim() ? '항목명을 입력하세요' : null} />
        </div>
        <div className="grid grid-cols-2 gap-3">
          <div>
            {label('pay-type', '구분', true)}
            <select id="pay-type" value={payType} onChange={(e) => setPayType(e.target.value)} className={inputClass}>
              {PAY_TYPES.map((t) => <option key={t} value={t}>{PAY_TYPE_LABEL[t]}</option>)}
            </select>
          </div>
          <div>
            {label('pay-executor', '집행 주체')}
            <select id="pay-executor" value={executor} onChange={(e) => setExecutor(e.target.value)} className={inputClass}>
              <option value="">미지정</option>
              {EXECUTORS.map((t) => <option key={t} value={t}>{EXECUTOR_LABEL[t]}</option>)}
            </select>
          </div>
          <div>
            {label('pay-planned-date', '계획일', true)}
            <input id="pay-planned-date" disabled={fromWa} type="date" value={plannedDate} onChange={(e) => setPlannedDate(e.target.value)} className={inputClass} />
            <FormError message={touched && !plannedDate ? '계획일을 입력하세요' : null} />
          </div>
          <div>
            {label('pay-planned-amount', '계획금액(원)')}
            <input id="pay-planned-amount" disabled={fromWa} type="number" min={0} value={plannedAmount} onChange={(e) => setPlannedAmount(e.target.value)}
              placeholder="비우면 계획금액 미정" className={inputClass} />
            <p className="mt-1 text-xs text-slate-400">{toMillion(plannedAmount)}</p>
          </div>
          <div>
            {label('pay-actual-date', '실집행일')}
            <input id="pay-actual-date" disabled={fromWa} type="date" value={actualDate} onChange={(e) => setActualDate(e.target.value)} className={inputClass} />
          </div>
          <div>
            {label('pay-actual-amount', '집행금액(원)')}
            <input id="pay-actual-amount" disabled={fromWa} type="number" min={0} value={actualAmount} onChange={(e) => setActualAmount(e.target.value)} className={inputClass} />
            <p className="mt-1 text-xs text-slate-400">{toMillion(actualAmount)}</p>
          </div>
        </div>
        <FormError message={touched ? pairError : null} />
        <div className="grid grid-cols-2 gap-3">
          <div>
            {label('pay-doc-no', '결재 문서 번호')}
            <input id="pay-doc-no" value={docNo} onChange={(e) => setDocNo(e.target.value)} className={inputClass} />
          </div>
          <div>
            {label('pay-doc-url', '결재 문서 링크')}
            <input id="pay-doc-url" type="url" value={docUrl} onChange={(e) => setDocUrl(e.target.value)} placeholder="https://" className={inputClass} />
          </div>
        </div>
        {lines && (
          <div>
            {label('pay-line', '비목')}
            <select id="pay-line" disabled={fromWa} value={lineId} onChange={(e) => setLineId(e.target.value)} className={inputClass}>
              <option value="">미연결</option>
              {lines.map((l) => <option key={l.lineId} value={String(l.lineId)}>{l.name}</option>)}
            </select>
          </div>
        )}
        <div>
          {label('pay-memo', '비고')}
          <textarea id="pay-memo" rows={2} value={memo} onChange={(e) => setMemo(e.target.value)} className={inputClass} />
        </div>
        <label className="flex items-center gap-2 text-sm text-slate-700">
          <input type="checkbox" checked={checkFlag} onChange={(e) => setCheckFlag(e.target.checked)} />
          입력 확인 필요 (확인 전까지 합계에서 빠집니다)
        </label>
        {needsReason && (
          <div>
            {label('pay-reason', '변경 사유', true)}
            <textarea id="pay-reason" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass}
              placeholder="계획·실집행을 바꾸는 이유 (타임라인에 남습니다)" />
            <FormError message={touched && !reason.trim() ? '변경 사유를 입력하세요' : null} />
          </div>
        )}
        <p className="text-xs text-slate-500">증빙 문서는 저장한 뒤 상세 창에서 링크로 붙입니다.</p>
      </div>
      <ServerError message={mutation.error ? toErrorMessage(mutation.error) : null} />
    </Modal>
  )
}
