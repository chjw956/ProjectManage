import { http, HttpResponse } from 'msw'
import type { AdminStatus, StatusResponse } from '@/api/generated/model'

/** 증적 챗봇 기본: 꺼짐 (메뉴·바로가기가 보이지 않는다). 켜진 화면은 각 테스트가 server.use로 바꾼다 */
export const docqaStatusOff: StatusResponse = {
  enabled: false, indexed: 0, pending: 0, failed: 0, skipped: 0, reasonDisabled: 'OFF', canReindex: false, suggestions: [],
}

export const docqaStatusOn: StatusResponse = {
  enabled: true, indexed: 12, pending: 1, failed: 2, skipped: 3, lastIndexedAt: '2026-12-16T03:00:05+09:00',
  reasonDisabled: undefined, canReindex: true,
  suggestions: ['증빙 누락 보여줘', '다음 보고 기한 언제야?'],
}

export const docqaAdminFixture: AdminStatus = {
  enabled: true, queueLength: 1, failedTotal: 2,
  projects: [{ projectId: 2, indexed: 12, pending: 1, failed: 2, skipped: 3, chunks: 340 }],
  questions: { since: '2026-12-16T09:00:00+09:00', total: 7, unrecognized: 2, byIntent: { EVIDENCE_MISSING: 4, FILE_SEARCH: 3 } },
}

export const docqaHandlers = [
  http.get('/api/v1/projects/:projectId/docqa/status', () => HttpResponse.json(docqaStatusOff)),
  http.get('/api/v1/admin/docqa', () => HttpResponse.json(docqaAdminFixture)),
  http.post('/api/v1/admin/docqa/estimate', () => HttpResponse.json({
    projects: [{ projectId: 2, files: 20, supported: 15, unsupported: 3, tooLarge: 1, overLimit: 1, supportedBytes: 5242880 }],
    byExtension: { pdf: 10, hwp: 5, zip: 3 }, totalBytes: 10485760, supportedBytes: 5242880,
  })),
]
