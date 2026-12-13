import { http, HttpResponse } from 'msw'
import type { EvidenceOverview, EvidenceTypeResponse } from '@/api/generated/model'

export const evidenceOverviewFixture: EvidenceOverview = {
  items: [
    { evidenceItemId: 1, targetType: 'PAYMENT', targetId: 2, targetName: '가상 서버 도입 선금', targetDate: '2026-04-28',
      budgetLineId: 4, budgetLineName: '가상 장비비', evidenceTypeId: 1, typeName: '세금계산서', status: 'CONFIRMED',
      missing: false, confirmedByName: '가상PM', confirmedAt: '2026-05-02T10:00:00+09:00', fileCount: 1 },
    { evidenceItemId: 2, targetType: 'PAYMENT', targetId: 2, targetName: '가상 서버 도입 선금', targetDate: '2026-04-28',
      budgetLineId: 4, budgetLineName: '가상 장비비', evidenceTypeId: 3, typeName: '검수조서', status: 'MISSING',
      missing: true, fileCount: 0 },
    { evidenceItemId: 3, targetType: 'OBLIGATION', targetId: 2, targetName: '가상 중간 정산', targetDate: '2026-12-05',
      evidenceTypeId: 4, typeName: '결과보고서', status: 'SUBMITTED', missing: false, fileCount: 1 },
  ],
  summary: { total: 3, missing: 1, submitted: 1, confirmed: 1, notApplicable: 0, obligationMissing: 0 },
  byLine: [{ lineId: 4, lineName: '가상 장비비', missing: 1 }],
  canEdit: true, canWrite: true, canConfirm: true, canExport: true,
}

export const evidenceTypesFixture: EvidenceTypeResponse[] = [
  { evidenceTypeId: 1, code: 'TAX_INVOICE', name: '세금계산서', defaultTarget: 'PAYMENT', sortOrder: 10, active: true },
  { evidenceTypeId: 4, code: 'RESULT_REPORT', name: '결과보고서', defaultTarget: 'OBLIGATION', sortOrder: 40, active: true },
  { evidenceTypeId: 7, code: 'CONTRACT', name: '계약서', sortOrder: 70, active: true },
]

export const evidenceHandlers = [
  http.get('/api/v1/projects/:projectId/evidence', ({ request }) => {
    const url = new URL(request.url)
    const type = url.searchParams.get('targetType')
    const id = Number(url.searchParams.get('targetId'))
    if (!type) return HttpResponse.json(evidenceOverviewFixture)
    return HttpResponse.json({
      ...evidenceOverviewFixture,
      items: evidenceOverviewFixture.items!.filter((i) => i.targetType === type && i.targetId === id),
    })
  }),
  http.get('/api/v1/evidence-types', () => HttpResponse.json(evidenceTypesFixture)),
]
