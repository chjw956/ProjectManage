import { http, HttpResponse } from 'msw'
import type { WaCardResponse, WaDraftResponse, WaStatusResponse, WaTxnListResponse } from '@/api/generated/model'

/** WA 법인카드 기본: 꺼짐 (예산 화면에 탭이 없다). 켜진 화면은 각 테스트가 server.use로 바꾼다. 가상 카드·가맹점·금액만 */
export const waStatusOff: WaStatusResponse = { enabled: false, canManageCards: false, canSync: false, activeCards: 0, canDraft: false }

export const waStatusPm: WaStatusResponse = {
  enabled: true, canManageCards: true, canSync: true, activeCards: 1, lastSyncedAt: '2026-12-16T05:00:01+09:00',
  canDraft: true, draftUrl: 'https://gw.example.internal/fake/budget-draft',
}

export const waCardsFixture: WaCardResponse[] = [
  { cardId: 3, last4: '0001', holderUserId: 2, holderName: '이서연', alias: '가상 장비용', active: true, label: '0001 · 이서연 · 가상 장비용' },
  { cardId: 4, last4: '0009', holderName: '가상 공용', active: false, label: '0009 · 가상 공용' },
]

export const waTxnsFixture: WaTxnListResponse = {
  limitedView: false,
  needsBudgetLine: true,
  budgetLines: [{ lineId: 41, name: '가상 재료비' }, { lineId: 42, name: '가상 활동비' }],
  subItemSuggestions: ['가상 시약'],
  items: [
    { txnId: 7, usedOn: '2026-12-14', last4: '0001', cardId: 3, cardLabel: '0001 · 이서연 · 가상 장비용',
      merchant: '가상 연구소모품몰', amount: 348000, amountMasked: false, waStatus: 'PENDING', waDocNo: 'FAKE-WA-A-0102',
      accountName: '가상 소모품비', syncedAt: '2026-12-16T05:00:01+09:00', matched: false, stage: 'UNMATCHED', canEdit: true,
      draftBlock: '이 사업에 연결된 거래만 기안할 수 있습니다.' },
    { txnId: 6, usedOn: '2026-12-10', last4: '0001', cardId: 3, cardLabel: '0001 · 이서연 · 가상 장비용',
      merchant: '가상 부품상', amount: 1250000, amountMasked: false, waStatus: 'APPROVED', waDocNo: 'FAKE-WA-A-0101',
      syncedAt: '2026-12-16T05:00:01+09:00', matched: true, budgetLineId: 41, budgetLineName: '가상 재료비',
      summary: '가상 부품 구매', subItem: '가상 시약', paymentId: 90, stage: 'CONFIRMED', canEdit: true },
  ],
}

export const waDraftFixture: WaDraftResponse = {
  draftId: 5, status: 'DRAFTED', txnCount: 1, txns: [{ txnId: 6, usedOn: '2026-12-10', merchant: '가상 부품상', last4: '0001' }],
  drafterName: '이서연', sentVia: 'API', createdAt: '2026-12-16T10:00:00+09:00', canAct: true,
}

export const waHandlers = [
  http.get('/api/v1/projects/:projectId/wa/drafts', () => HttpResponse.json([])),
  http.get('/api/v1/projects/:projectId/wa/status', () => HttpResponse.json(waStatusOff)),
  http.get('/api/v1/projects/:projectId/wa/cards', () => HttpResponse.json(waCardsFixture)),
  http.get('/api/v1/projects/:projectId/wa/transactions', () => HttpResponse.json(waTxnsFixture)),
  http.put('/api/v1/projects/:projectId/wa/transactions/:txnId', () => HttpResponse.json(waTxnsFixture.items![0])),
  http.delete('/api/v1/projects/:projectId/wa/transactions/:txnId/match', () => new HttpResponse(null, { status: 204 })),
]
