import { HttpResponse, http } from 'msw'
import type { BudgetOverview, PaymentResponse } from '@/api/generated/model'

/** 가상 사업·금액 (실제 사업 정보 아님) */
export const paymentsFixture: PaymentResponse[] = [
  { paymentId: 1, name: '가상 AI 서버 도입', payType: 'ADVANCE', executorType: 'OWN', plannedDate: '2026-04-30',
    plannedAmount: 100000000, plannedMillion: 100, actualDate: '2026-04-28', actualAmount: 100000000, actualMillion: 100,
    status: 'PAID', timing: 'BEFORE', checkFlag: false, incomplete: false, source: 'MANUAL', amountMasked: false },
  { paymentId: 4, name: '가상 데이터 라벨링 용역', payType: 'INTERIM', executorType: 'PARTNER', plannedDate: '2026-10-31',
    plannedAmount: 60000000, plannedMillion: 60, status: 'DELAYED', timing: 'BEFORE', checkFlag: false, incomplete: false,
    source: 'MANUAL', amountMasked: false },
  { paymentId: 9, name: '가상 성능 검증 시험', payType: 'FINAL', executorType: 'JV', plannedDate: '2027-02-20',
    status: 'PLANNED', timing: 'AFTER', checkFlag: false, incomplete: true, source: 'MANUAL', amountMasked: false },
]

export const budgetFixture: BudgetOverview = {
  baseEvent: { baseEventId: 1, name: 'JV 설립', plannedDate: '2027-01-15', memo: '가상 법인 설립 가정' },
  totalCount: 3,
  items: paymentsFixture,
  summary: { plannedMillion: 160, executedMillion: 100, executionRate: 62.5, delayed: 1, amountMasked: false },
  inputCheck: { needsCheck: 0, plannedAmountMissing: 1, executorMissing: 0, incompleteCount: 1 },
  monthly: [
    { month: '2026-04', plannedMillion: 100, executedMillion: 100, cumPlannedMillion: 100, cumExecutedMillion: 100,
      remainingMillion: 0, cumRate: 100, baseEventMonth: false },
    { month: '2026-10', plannedMillion: 60, cumPlannedMillion: 160, cumExecutedMillion: 100, remainingMillion: 60,
      cumRate: 62.5, baseEventMonth: false },
    { month: '2027-01', cumPlannedMillion: 160, cumExecutedMillion: 100, remainingMillion: 60, cumRate: 62.5, baseEventMonth: true },
  ],
  canEdit: true,
  amountVisible: true,
}

/** 금액 권한이 없는 참여자가 받는 응답 */
export const maskedBudgetFixture: BudgetOverview = {
  ...budgetFixture,
  items: paymentsFixture.map((p) => ({ ...p, plannedAmount: undefined, plannedMillion: undefined,
    actualAmount: undefined, actualMillion: undefined, amountMasked: true })),
  summary: { executionRate: 62.5, delayed: 1, amountMasked: true },
  monthly: budgetFixture.monthly!.map((m) => ({ month: m.month, cumRate: m.cumRate, baseEventMonth: m.baseEventMonth })),
  canEdit: false,
  amountVisible: false,
}

export const budgetHandlers = [
  http.get('/api/v1/projects/:projectId/budget', () => HttpResponse.json(budgetFixture)),
  http.get('/api/v1/projects/:projectId/payments/:paymentId', ({ params }) => {
    const p = paymentsFixture.find((x) => x.paymentId === Number(params.paymentId))
    return p ? HttpResponse.json(p) : new HttpResponse(null, { status: 404 })
  }),
]
