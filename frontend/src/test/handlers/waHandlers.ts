import { http, HttpResponse } from 'msw'
import type { WaCardResponse, WaStatusResponse, WaTxnListResponse } from '@/api/generated/model'

/** WA 법인카드 기본: 꺼짐 (예산 화면에 탭이 없다). 켜진 화면은 각 테스트가 server.use로 바꾼다. 가상 카드·가맹점·금액만 */
export const waStatusOff: WaStatusResponse = { enabled: false, canManageCards: false, canSync: false, activeCards: 0 }

export const waStatusPm: WaStatusResponse = {
  enabled: true, canManageCards: true, canSync: true, activeCards: 1, lastSyncedAt: '2026-12-16T05:00:01+09:00',
}

export const waCardsFixture: WaCardResponse[] = [
  { cardId: 3, last4: '0001', holderUserId: 2, holderName: '이서연', alias: '가상 장비용', active: true, label: '0001 · 이서연 · 가상 장비용' },
  { cardId: 4, last4: '0009', holderName: '가상 공용', active: false, label: '0009 · 가상 공용' },
]

export const waTxnsFixture: WaTxnListResponse = {
  limitedView: false,
  items: [
    { txnId: 7, usedAt: '2026-12-14T12:00:00+09:00', last4: '0001', cardId: 3, cardLabel: '0001 · 이서연 · 가상 장비용',
      merchant: '가상 연구소모품몰', amount: 348000, amountMasked: false, waStatus: 'PENDING', waDocNo: 'FAKE-WA-A-0102',
      syncedAt: '2026-12-16T05:00:01+09:00' },
    { txnId: 6, usedAt: '2026-12-10T09:30:00+09:00', last4: '0001', cardId: 3, cardLabel: '0001 · 이서연 · 가상 장비용',
      merchant: '가상 부품상', amount: 1250000, amountMasked: false, waStatus: 'APPROVED', waDocNo: 'FAKE-WA-A-0101',
      syncedAt: '2026-12-16T05:00:01+09:00' },
  ],
}

export const waHandlers = [
  http.get('/api/v1/projects/:projectId/wa/status', () => HttpResponse.json(waStatusOff)),
  http.get('/api/v1/projects/:projectId/wa/cards', () => HttpResponse.json(waCardsFixture)),
  http.get('/api/v1/projects/:projectId/wa/transactions', () => HttpResponse.json(waTxnsFixture)),
]
