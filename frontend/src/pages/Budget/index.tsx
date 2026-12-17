import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { useGetBudget } from '@/api/generated/budget/budget'
import { useGetGrant } from '@/api/generated/gov-grant/gov-grant'
import { useGetHome } from '@/api/generated/project/project'
import { useWaStatus } from '@/api/generated/wa/wa'
import type { GetBudgetParams, PaymentResponse } from '@/api/generated/model'
import { primaryButtonClass } from '@/components/Modal'
import { BudgetSchedule } from '@/features/budget-schedule/BudgetSchedule'
import { WaCardPanel } from '@/features/wa-card/WaCardPanel'
import { paymentMeta } from '@/features/budget-schedule/payment-meta'
import { toErrorMessage } from '@/lib/api-error'
import {
  EXECUTORS, EXECUTOR_LABEL, PAY_TYPES, PAY_TYPE_LABEL, PAYMENT_STATUS_COLOR, PAYMENT_STATUS_LABEL, TIMING_LABEL,
} from '@/lib/constants'
import { formatDate } from '@/lib/date'
import { formatMillion, formatPercent } from '@/lib/money'
import { BaseEventCard } from './BaseEventCard'
import { MonthlyTables } from './MonthlyTables'
import { PaymentDetailModal } from './PaymentDetailModal'
import { PaymentFormModal } from './PaymentFormModal'

const FILTER_KEYS = ['q', 'payType', 'executor', 'timing', 'status'] as const

/**
 * 예산 집행 현황 (design 4.11, slice-budget.md §C). 필터·보기 모드·열린 항목은 URL에 둔다.
 * 계산 값(상태·시기·합계·집행률·월별)은 서버 응답을 그대로 표시한다.
 */
export function BudgetPage() {
  const { projectId: pid } = useParams<{ projectId: string }>()
  const projectId = Number(pid)
  const [params, setParams] = useSearchParams()
  const setParam = (k: string, v: string | null) => {
    const next = new URLSearchParams(params)
    if (v) next.set(k, v)
    else next.delete(k)
    setParams(next, { replace: true })
  }
  const filter: GetBudgetParams = Object.fromEntries(
    FILTER_KEYS.map((k) => [k, params.get(k) ?? undefined]).filter(([, v]) => v),
  )
  const view = params.get('view') === 'list' ? 'list' : 'schedule'
  const scale = params.get('scale') === 'week' ? 'week' : 'fit'
  const openId = params.get('payment') ? Number(params.get('payment')) : null

  const { data: wa } = useWaStatus(projectId, { query: { retry: false } })
  // 법인카드 탭은 WA 연동이 켜진 사업에서만 (기밀 사업은 403이라 data가 없다)
  const cardTab = wa?.enabled === true && params.get('tab') === 'card'
  const { data, isLoading, isError, error } = useGetBudget(projectId, filter, { query: { enabled: !cardTab } })
  const { data: home } = useGetHome(projectId)
  const isGov = home?.type === 'GOV'
  const { data: grant } = useGetGrant(projectId, { query: { enabled: isGov } })
  const lines = isGov ? (grant?.lines ?? []) : undefined
  const queryClient = useQueryClient()
  // 예산 화면·항목 상세·타임라인(집행 이벤트)을 함께 새로 읽는다
  const invalidate = () => {
    const prefixes = ['budget', 'payments/', 'grant', 'timeline'].map((s) => `/api/v1/projects/${projectId}/${s}`)
    void queryClient.invalidateQueries({
      predicate: (q) => typeof q.queryKey[0] === 'string' && prefixes.some((p) => (q.queryKey[0] as string).startsWith(p)),
    })
  }
  const [form, setForm] = useState<{ payment?: PaymentResponse } | null>(null)

  const items = data?.items ?? []
  const select = (key: string, all: string, options: [string, string][]) => (
    <select aria-label={all} value={params.get(key) ?? ''} onChange={(e) => setParam(key, e.target.value || null)}
      className="rounded-md border border-slate-300 bg-white px-3 py-2 text-sm">
      <option value="">{all}</option>
      {options.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
    </select>
  )
  const tab = (on: boolean) => `rounded-md px-3 py-1.5 text-sm ${on ? 'bg-white font-semibold text-blue-700 shadow-sm' : 'text-slate-600'}`
  const card = (label: string, value: string, tone = 'text-slate-900') => (
    <div className="rounded-xl border border-slate-200 bg-white p-5">
      <p className="text-xs text-slate-500">{label}</p>
      <p className={`mt-2 text-2xl font-bold ${tone}`}>{value}</p>
    </div>
  )
  const check = data?.inputCheck

  return (
    <div className="flex flex-1 flex-col gap-5 p-6">
      <div className="flex flex-wrap items-end gap-3">
        <div className="mr-auto">
          <h1 className="text-xl font-bold text-slate-900">예산 집행 현황</h1>
          <p className="mt-1 text-xs text-slate-500">공정과 무관하게 선금·중도금·잔금 집행 일정과 현황을 관리합니다. 등록·수정은 PM이 합니다.</p>
        </div>
        {!cardTab && data?.canEdit && <button type="button" onClick={() => setForm({})} className={primaryButtonClass}>+ 새 집행 항목</button>}
      </div>

      {wa?.enabled && (
        <div role="tablist" className="flex w-fit gap-1 rounded-lg bg-slate-100 p-1">
          <button type="button" role="tab" aria-selected={!cardTab} onClick={() => setParam('tab', null)} className={tab(!cardTab)}>집행 현황</button>
          <button type="button" role="tab" aria-selected={cardTab} onClick={() => setParam('tab', 'card')} className={tab(cardTab)}>법인카드</button>
        </div>
      )}
      {cardTab && wa && <WaCardPanel projectId={projectId} status={wa} />}

      {!cardTab && isLoading && <div className="h-60 animate-pulse rounded-xl bg-slate-100" />}
      {!cardTab && isError && <p className="text-sm text-red-600">{toErrorMessage(error, '예산 집행 현황을 불러오지 못했습니다.')}</p>}

      {!cardTab && data && (
        <>
          {isGov && (
            <p className="rounded-lg border border-blue-100 bg-blue-50 px-4 py-2.5 text-sm text-blue-800">
              정부사업 협약·비목별 예산과 집행률은{' '}
              <Link to={`/projects/${projectId}/gov?tab=grant`} className="font-semibold underline">정부사업 화면</Link>에서 봅니다.
            </p>
          )}

          <BaseEventCard key={`${data.baseEvent?.baseEventId}-${data.baseEvent?.plannedDate}-${data.baseEvent?.name}-${data.baseEvent?.memo}`}
            projectId={projectId} baseEvent={data.baseEvent} canEdit={!!data.canEdit} onSaved={invalidate} />

          <div className="flex flex-wrap items-center gap-2">
            <input aria-label="항목 검색" placeholder="항목 검색" defaultValue={params.get('q') ?? ''}
              onKeyDown={(e) => { if (e.key === 'Enter') setParam('q', e.currentTarget.value.trim() || null) }}
              onBlur={(e) => setParam('q', e.currentTarget.value.trim() || null)}
              className="w-56 rounded-md border border-slate-300 bg-white px-3 py-2 text-sm" />
            {select('payType', '전체 구분', PAY_TYPES.map((t) => [t, PAY_TYPE_LABEL[t]]))}
            {select('executor', '전체 주체', [...EXECUTORS, 'NONE'].map((t) => [t, EXECUTOR_LABEL[t]]))}
            {select('timing', '전체 시기', Object.entries(TIMING_LABEL))}
            {select('status', '전체 상태', Object.entries(PAYMENT_STATUS_LABEL))}
            <div className="flex rounded-lg bg-slate-100 p-1">
              <button type="button" onClick={() => setParam('view', 'list')} className={tab(view === 'list')}>목록</button>
              <button type="button" onClick={() => setParam('view', null)} className={tab(view === 'schedule')}>일정</button>
            </div>
            <span className="text-sm text-slate-700">{items.length} / {data.totalCount}건</span>
          </div>
          <p className="-mt-3 text-xs text-slate-500">
            조회 조건에 해당하는 합계 · 단위: 백만원 · 집행률 = 집행 총액 ÷ 계획 총액
            {!data.amountVisible && ' · 금액은 PM·승인권자·재무·PMO만 볼 수 있어 집행률·건수만 표시합니다'}
          </p>

          {check && (check.needsCheck ?? 0) + (check.plannedAmountMissing ?? 0) + (check.executorMissing ?? 0) > 0 && (
            <p role="status" className="rounded-lg bg-amber-50 px-4 py-3 text-sm text-amber-900">
              입력 확인 {check.needsCheck}건 · 계획금액 미정 {check.plannedAmountMissing}건 · 집행 주체 미지정 {check.executorMissing}건.
              입력이 불완전한 {check.incompleteCount}건은 합계에서 제외합니다.
            </p>
          )}

          <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
            {card('계획 총액', data.amountVisible ? formatMillion(data.summary?.plannedMillion) : '비공개', data.amountVisible ? undefined : 'text-slate-400')}
            {card('집행 총액', data.amountVisible ? formatMillion(data.summary?.executedMillion) : '비공개', data.amountVisible ? undefined : 'text-slate-400')}
            {card('집행률', formatPercent(data.summary?.executionRate))}
            {card('지연 건수', String(data.summary?.delayed ?? 0), (data.summary?.delayed ?? 0) > 0 ? 'text-red-600' : undefined)}
          </div>
          {data.balance && (wa?.enabled || (data.balance.pendingCount ?? 0) > 0) && (
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-3" aria-label="잔액">
              {card('잔액 (사업 전체)', data.amountVisible ? formatMillion(data.balance.remainingMillion) : '비공개',
                data.amountVisible ? ((data.balance.remainingMillion ?? 0) < 0 ? 'text-red-600' : undefined) : 'text-slate-400')}
              {card(`법인카드 집행 예정 (${data.balance.pendingCount ?? 0}건)`,
                data.amountVisible ? formatMillion(data.balance.pendingMillion) : '비공개', data.amountVisible ? undefined : 'text-slate-400')}
              {card('예상 잔액', data.amountVisible ? formatMillion(data.balance.expectedRemainingMillion) : '비공개',
                data.amountVisible ? ((data.balance.expectedRemainingMillion ?? 0) < 0 ? 'text-red-600' : undefined) : 'text-slate-400')}
            </div>
          )}

          {items.length === 0 ? (
            <p className="rounded-xl border border-dashed border-slate-300 py-12 text-center text-sm text-slate-400">
              {data.totalCount ? '조건에 맞는 집행 항목이 없습니다.' : '등록된 집행 항목이 없습니다.'}
            </p>
          ) : view === 'schedule' ? (
            <BudgetSchedule items={items} baseEvent={data.baseEvent} scale={scale}
              onScaleChange={(s) => setParam('scale', s === 'week' ? 'week' : null)}
              onOpen={(id) => setParam('payment', String(id))} />
          ) : (
            <div className="overflow-x-auto rounded-xl border border-slate-200 bg-white">
              <table className="w-full text-sm">
                <thead className="bg-slate-50 text-xs text-slate-600">
                  <tr>
                    <th className="px-4 py-2.5 text-left">구분</th><th className="px-4 py-2.5 text-left">항목</th>
                    <th className="px-4 py-2.5 text-left">계획일</th><th className="px-4 py-2.5 text-right">계획금액</th>
                    <th className="px-4 py-2.5 text-left">실집행일</th><th className="px-4 py-2.5 text-right">집행금액</th>
                    <th className="px-4 py-2.5 text-left">상태</th>
                  </tr>
                </thead>
                <tbody>
                  {items.map((p) => (
                    <tr key={p.paymentId} className="border-t border-slate-100">
                      <td className="px-4 py-3 text-slate-600">{PAY_TYPE_LABEL[p.payType ?? ''] ?? p.payType}</td>
                      <td className="px-4 py-3">
                        <button type="button" onClick={() => setParam('payment', String(p.paymentId))}
                          className="font-medium text-slate-900 hover:text-blue-600 hover:underline">{p.name}</button>
                        <p className="text-xs text-slate-500">{paymentMeta(p)}</p>
                      </td>
                      <td className="px-4 py-3">{formatDate(p.plannedDate)}</td>
                      <td className="px-4 py-3 text-right">{p.amountMasked ? '—' : formatMillion(p.plannedMillion)}</td>
                      <td className="px-4 py-3">{formatDate(p.actualDate)}</td>
                      <td className="px-4 py-3 text-right">{p.amountMasked ? '—' : formatMillion(p.actualMillion)}</td>
                      <td className="px-4 py-3">
                        <span className={`rounded-full px-2 py-0.5 text-xs ${PAYMENT_STATUS_COLOR[p.status ?? '']}`}>{PAYMENT_STATUS_LABEL[p.status ?? ''] ?? p.status}</span>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          <MonthlyTables monthly={data.monthly ?? []} baseEvent={data.baseEvent} />
        </>
      )}

      {openId != null && !form && (
        <PaymentDetailModal projectId={projectId} paymentId={openId} canEdit={!!data?.canEdit} lines={lines}
          onEdit={(p) => setForm({ payment: p })} onChanged={invalidate} onClose={() => setParam('payment', null)} />
      )}
      {form && (
        <PaymentFormModal projectId={projectId} payment={form.payment} lines={lines} onClose={() => setForm(null)}
          onSaved={(id) => { invalidate(); if (id) setParam('payment', String(id)) }} />
      )}
    </div>
  )
}
