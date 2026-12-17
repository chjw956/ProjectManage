import { useState } from 'react'
import { useDeleteBudgetLine } from '@/api/generated/gov-grant/gov-grant'
import type { BudgetLineResponse, GrantOverview } from '@/api/generated/model'
import { secondaryButtonClass } from '@/components/Modal'
import { DeleteConfirmModal } from '@/features/gantt/DeleteConfirmModal'
import { formatDate } from '@/lib/date'
import { formatMillion, formatPercent } from '@/lib/money'
import { BudgetLineFormModal, GrantFormModal } from './GrantModals'

function RateBar({ rate }: { rate?: number | null }) {
  const w = Math.min(100, Math.max(0, rate ?? 0))
  const over = (rate ?? 0) > 100
  return (
    <span className="inline-flex items-center justify-end gap-2">
      <span className="h-1.5 w-20 overflow-hidden rounded-full bg-slate-200" aria-hidden="true">
        <span className={`block h-full rounded-full ${over ? 'bg-red-500' : 'bg-blue-600'}`} style={{ width: `${w}%` }} />
      </span>
      <span className={`w-14 text-right tabular-nums ${over ? 'text-red-600' : ''}`}>{formatPercent(rate)}</span>
    </span>
  )
}

/**
 * 정부사업 섹션 (결정 B-9): 협약 카드 + 비목별 예산·집행. 정부사업에서만 보인다.
 * 값은 모두 서버 계산. 금액 권한이 없으면 금액은 "—", 집행률·건수만 보인다.
 */
export function GovGrantSection({ projectId, data, onChanged }: {
  projectId: number; data: GrantOverview; onChanged: () => void
}) {
  const [grantForm, setGrantForm] = useState(false)
  const [lineForm, setLineForm] = useState<{ line?: BudgetLineResponse } | null>(null)
  const [deleting, setDeleting] = useState<BudgetLineResponse | null>(null)
  const del = useDeleteBudgetLine({ mutation: { onSuccess: () => { setDeleting(null); onChanged() } } })
  const g = data.grant
  const lines = data.lines ?? []
  const amount = (v?: number | null) => (data.amountVisible ? formatMillion(v) : '—')
  const th = 'px-4 py-2.5 text-xs font-semibold text-slate-600'

  return (
    <section className="rounded-xl border border-slate-200 bg-white p-5">
      <div className="flex flex-wrap items-start gap-3">
        <div className="mr-auto">
          <h2 className="text-base font-bold text-slate-900">협약·비목</h2>
          <p className="mt-1 text-xs text-slate-500">협약 정보와 비목별 예산 대비 집행. 비목 집행액은 비목에 연결한 집행 항목의 집행금액 합입니다.</p>
        </div>
        {data.canEditGrant && (
          <button type="button" onClick={() => setGrantForm(true)} className={secondaryButtonClass}>{g ? '협약 수정' : '협약 등록'}</button>
        )}
      </div>

      {g ? (
        <dl className="mt-4 grid grid-cols-2 gap-x-6 gap-y-2 text-sm md:grid-cols-3">
          <div><dt className="text-xs text-slate-500">과제번호</dt><dd className="text-slate-900">{g.taskNo ?? '—'}</dd></div>
          <div><dt className="text-xs text-slate-500">전담기관</dt><dd className="text-slate-900">{g.agency ?? '—'}</dd></div>
          <div><dt className="text-xs text-slate-500">협약 기간</dt><dd className="text-slate-900">{formatDate(g.agreementStart)} ~ {formatDate(g.agreementEnd)}</dd></div>
          <div><dt className="text-xs text-slate-500">정부출연금</dt><dd className="text-slate-900">{amount(g.govMillion)}</dd></div>
          <div><dt className="text-xs text-slate-500">기업부담금</dt><dd className="text-slate-900">{amount(g.companyMillion)}</dd></div>
          <div><dt className="text-xs text-slate-500">총사업비</dt><dd className="font-semibold text-slate-900">{amount(g.totalMillion)}</dd></div>
        </dl>
      ) : (
        <p className="mt-4 rounded-lg border border-dashed border-slate-300 py-6 text-center text-sm text-slate-400">
          협약 정보가 없습니다.{data.canEditGrant ? ' 협약을 등록하면 비목을 추가할 수 있습니다.' : ''}
        </p>
      )}

      {g && (
        <div className="mt-5">
          <div className="mb-2 flex items-center gap-3">
            <h3 className="mr-auto text-sm font-semibold text-slate-700">비목별 집행</h3>
            {data.canEditLines && (
              <button type="button" onClick={() => setLineForm({})} className="text-sm font-medium text-blue-600 hover:underline">+ 비목 추가</button>
            )}
          </div>
          {data.mismatch && (
            <p role="alert" className="mb-2 rounded-lg bg-amber-50 px-4 py-2 text-sm text-amber-900">
              비목 예산 합계({formatMillion(data.budgetMillion)})가 총사업비({formatMillion(g.totalMillion)})와 다릅니다.
            </p>
          )}
          {((data.unlinkedCount ?? 0) > 0 || (data.excludedCount ?? 0) > 0) && (
            <p className="mb-2 text-xs text-slate-500">
              {(data.unlinkedCount ?? 0) > 0 && <>비목에 연결되지 않은 집행 {data.unlinkedCount}건</>}
              {(data.unlinkedCount ?? 0) > 0 && (data.excludedCount ?? 0) > 0 && ' · '}
              {(data.excludedCount ?? 0) > 0 && <>입력이 불완전해 집행액에서 뺀 {data.excludedCount}건</>}
            </p>
          )}
          {lines.length === 0 ? (
            <p className="rounded-lg border border-dashed border-slate-300 py-6 text-center text-sm text-slate-400">등록된 비목이 없습니다.</p>
          ) : (
            <table className="w-full text-sm">
              <thead className="bg-slate-50">
                <tr>
                  <th className={`${th} text-left`}>비목</th><th className={`${th} text-right`}>예산</th>
                  <th className={`${th} text-right`}>집행액</th><th className={`${th} text-right`}>잔액</th>
                  <th className={`${th} text-right`} title="법인카드 거래 중 비목에 연결됐고 아직 WA 결재 전인 금액">예정</th>
                  <th className={`${th} text-right`} title="예산 − 집행액 − 예정">예상 잔액</th>
                  <th className={`${th} text-right`}>집행률</th><th className={`${th} text-right`}>집행 건수</th><th className={`${th} text-right`}>증빙 누락</th>
                  {data.canEditLines && <th className={th}><span className="sr-only">관리</span></th>}
                </tr>
              </thead>
              <tbody>
                {lines.map((l) => (
                  <tr key={l.lineId} className="border-t border-slate-100">
                    <td className="px-4 py-3 font-medium text-slate-900">{l.name}</td>
                    <td className="px-4 py-3 text-right">{amount(l.budgetMillion)}</td>
                    <td className="px-4 py-3 text-right">{amount(l.executedMillion)}</td>
                    <td className={`px-4 py-3 text-right ${(l.remainingMillion ?? 0) < 0 ? 'text-red-600' : ''}`}>{amount(l.remainingMillion)}</td>
                    <td className="px-4 py-3 text-right text-slate-600">{amount(l.pendingMillion)}</td>
                    <td className={`px-4 py-3 text-right ${(l.expectedRemainingMillion ?? 0) < 0 ? 'text-red-600' : ''}`}>{amount(l.expectedRemainingMillion)}</td>
                    <td className="px-4 py-3 text-right"><RateBar rate={l.executionRate} /></td>
                    <td className="px-4 py-3 text-right">{l.paidCount}</td>
                    <td className={`px-4 py-3 text-right ${(l.evidenceMissing ?? 0) > 0 ? 'font-semibold text-red-600' : 'text-slate-400'}`}>{l.evidenceMissing ?? 0}</td>
                    {data.canEditLines && (
                      <td className="whitespace-nowrap px-4 py-3 text-right text-xs">
                        <button type="button" onClick={() => setLineForm({ line: l })} className="text-slate-600 hover:underline">수정</button>
                        <button type="button" onClick={() => setDeleting(l)} className="ml-2 text-red-600 hover:underline">삭제</button>
                      </td>
                    )}
                  </tr>
                ))}
                <tr className="border-t-2 border-slate-200 font-semibold">
                  <td className="px-4 py-3">합계</td>
                  <td className="px-4 py-3 text-right">{amount(data.budgetMillion)}</td>
                  <td className="px-4 py-3 text-right">{amount(data.executedMillion)}</td>
                  <td className="px-4 py-3 text-right">{amount(data.remainingMillion)}</td>
                  <td className="px-4 py-3 text-right">{amount(data.pendingMillion)}</td>
                  <td className={`px-4 py-3 text-right ${(data.expectedRemainingMillion ?? 0) < 0 ? 'text-red-600' : ''}`}>{amount(data.expectedRemainingMillion)}</td>
                  <td className="px-4 py-3 text-right"><RateBar rate={data.executionRate} /></td>
                  <td />
                  <td className="px-4 py-3 text-right">{lines.reduce((n, l) => n + (l.evidenceMissing ?? 0), 0)}</td>
                  {data.canEditLines && <td />}
                </tr>
              </tbody>
            </table>
          )}
        </div>
      )}

      {grantForm && <GrantFormModal projectId={projectId} grant={g} onClose={() => setGrantForm(false)} onSaved={onChanged} />}
      {lineForm && <BudgetLineFormModal projectId={projectId} line={lineForm.line} onClose={() => setLineForm(null)} onSaved={onChanged} />}
      {deleting && (
        <DeleteConfirmModal title="비목 삭제" targetName={deleting.name ?? ''} isPending={del.isPending} error={del.error}
          warning={deleting.paidCount ? `연결된 집행 ${deleting.paidCount}건은 지우지 않고 "미연결"이 됩니다.` : undefined}
          onConfirm={(reason) => del.mutate({ projectId, lineId: deleting.lineId!, data: { reason } })}
          onClose={() => setDeleting(null)} />
      )}
    </section>
  )
}
