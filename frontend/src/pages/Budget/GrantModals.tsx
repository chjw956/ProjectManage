import { useState } from 'react'
import { useCreateBudgetLine, useSaveGrant, useUpdateBudgetLine } from '@/api/generated/gov-grant/gov-grant'
import type { BudgetLineResponse, GrantResponse } from '@/api/generated/model'
import { FormError, Modal, ServerError, inputClass, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'

const num = (s: string) => (s.trim() === '' ? undefined : Number(s))
const str = (n?: number | null) => (n == null ? '' : String(n))
const million = (s: string) => {
  const n = num(s)
  return n == null || Number.isNaN(n) ? '' : `≈ ${Math.round(n / 1_000_000).toLocaleString('ko-KR')}백만원`
}

function Field({ id, label, required, hint, children }: {
  id: string; label: string; required?: boolean; hint?: string; children: React.ReactNode
}) {
  return (
    <div>
      <label htmlFor={id} className="block text-sm font-medium text-gray-700">{label} {required && <span className="text-red-500">*</span>}</label>
      {children}
      {hint && <p className="mt-1 text-xs text-slate-400">{hint}</p>}
    </div>
  )
}

/** 협약 정보 저장. 기존 협약의 기간·금액이 바뀌면 사유 필수 (승인일은 사유에 적는다) */
export function GrantFormModal({ projectId, grant, onClose, onSaved }: {
  projectId: number; grant?: GrantResponse; onClose: () => void; onSaved: () => void
}) {
  const [taskNo, setTaskNo] = useState(grant?.taskNo ?? '')
  const [agency, setAgency] = useState(grant?.agency ?? '')
  const [start, setStart] = useState(grant?.agreementStart ?? '')
  const [end, setEnd] = useState(grant?.agreementEnd ?? '')
  const [gov, setGov] = useState(str(grant?.govAmount))
  const [company, setCompany] = useState(str(grant?.companyAmount))
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const save = useSaveGrant({ mutation: { onSuccess: () => { onSaved(); onClose() } } })

  const needsReason = !!grant && (start !== (grant.agreementStart ?? '') || end !== (grant.agreementEnd ?? '')
    || num(gov) !== (grant.govAmount ?? undefined) || num(company) !== (grant.companyAmount ?? undefined))
  const periodError = start && end && end < start ? '협약 종료일은 시작일 이후여야 합니다' : null

  const submit = () => {
    setTouched(true)
    if (periodError || (needsReason && !reason.trim())) return
    save.mutate({ projectId, data: {
      ...(taskNo.trim() ? { taskNo: taskNo.trim() } : {}),
      ...(agency.trim() ? { agency: agency.trim() } : {}),
      ...(start ? { agreementStart: start } : {}),
      ...(end ? { agreementEnd: end } : {}),
      ...(num(gov) != null ? { govAmount: num(gov) } : {}),
      ...(num(company) != null ? { companyAmount: num(company) } : {}),
      ...(reason.trim() ? { reason: reason.trim() } : {}),
    } })
  }

  return (
    <Modal title={grant ? '협약 정보 수정' : '협약 정보 등록'} onClose={onClose} widthClass="max-w-xl"
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" onClick={submit} disabled={save.isPending} className={primaryButtonClass}>저장</button>
      </>}>
      <div className="grid grid-cols-2 gap-3 px-6 py-5">
        <Field id="grant-no" label="과제번호"><input id="grant-no" value={taskNo} onChange={(e) => setTaskNo(e.target.value)} className={inputClass} /></Field>
        <Field id="grant-agency" label="전담기관"><input id="grant-agency" value={agency} onChange={(e) => setAgency(e.target.value)} className={inputClass} /></Field>
        <Field id="grant-start" label="협약 시작일"><input id="grant-start" type="date" value={start} onChange={(e) => setStart(e.target.value)} className={inputClass} /></Field>
        <Field id="grant-end" label="협약 종료일"><input id="grant-end" type="date" value={end} onChange={(e) => setEnd(e.target.value)} className={inputClass} /></Field>
        <Field id="grant-gov" label="정부출연금(원)" hint={million(gov)}>
          <input id="grant-gov" type="number" min={0} value={gov} onChange={(e) => setGov(e.target.value)} className={inputClass} />
        </Field>
        <Field id="grant-company" label="기업부담금(원)" hint={million(company)}>
          <input id="grant-company" type="number" min={0} value={company} onChange={(e) => setCompany(e.target.value)} className={inputClass} />
        </Field>
        <div className="col-span-2"><FormError message={touched ? periodError : null} /></div>
        {needsReason && (
          <div className="col-span-2">
            <Field id="grant-reason" label="변경 사유" required hint="협약 변경 승인일도 함께 적어 주세요. 타임라인에 남습니다.">
              <textarea id="grant-reason" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
            </Field>
            <FormError message={touched && !reason.trim() ? '변경 사유를 입력하세요' : null} />
          </div>
        )}
      </div>
      <ServerError message={save.error ? toErrorMessage(save.error) : null} />
    </Modal>
  )
}

/** 비목 등록·수정. 수정에서 예산이 바뀌면 사유 필수 */
export function BudgetLineFormModal({ projectId, line, onClose, onSaved }: {
  projectId: number; line?: BudgetLineResponse; onClose: () => void; onSaved: () => void
}) {
  const [name, setName] = useState(line?.name ?? '')
  const [budget, setBudget] = useState(str(line?.budget))
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const done = { mutation: { onSuccess: () => { onSaved(); onClose() } } }
  const create = useCreateBudgetLine(done)
  const update = useUpdateBudgetLine(done)
  const mutation = line ? update : create
  const needsReason = !!line && num(budget) !== (line.budget ?? undefined)

  const submit = () => {
    setTouched(true)
    const b = num(budget)
    if (!name.trim() || b == null || (needsReason && !reason.trim())) return
    const data = { name: name.trim(), budget: b, ...(reason.trim() ? { reason: reason.trim() } : {}) }
    if (line) update.mutate({ projectId, lineId: line.lineId!, data })
    else create.mutate({ projectId, data })
  }

  return (
    <Modal title={line ? '비목 수정' : '비목 추가'} onClose={onClose}
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" onClick={submit} disabled={mutation.isPending} className={primaryButtonClass}>저장</button>
      </>}>
      <div className="space-y-4 px-6 py-5">
        <Field id="line-name" label="비목" required>
          <input id="line-name" value={name} onChange={(e) => setName(e.target.value)} placeholder="예: 인건비" className={inputClass} />
          <FormError message={touched && !name.trim() ? '비목 이름을 입력하세요' : null} />
        </Field>
        <Field id="line-budget" label="예산(원)" required hint={million(budget)}>
          <input id="line-budget" type="number" min={0} value={budget} onChange={(e) => setBudget(e.target.value)} className={inputClass} />
          <FormError message={touched && num(budget) == null ? '예산을 입력하세요' : null} />
        </Field>
        {needsReason && (
          <Field id="line-reason" label="변경 사유" required>
            <textarea id="line-reason" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass}
              placeholder="예산을 바꾸는 이유 (타임라인에 남습니다)" />
            <FormError message={touched && !reason.trim() ? '변경 사유를 입력하세요' : null} />
          </Field>
        )}
      </div>
      <ServerError message={mutation.error ? toErrorMessage(mutation.error) : null} />
    </Modal>
  )
}
