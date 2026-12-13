import { http, HttpResponse } from 'msw'
import type { ObligationList, ObligationResponse } from '@/api/generated/model'

const base = { projectId: 1, projectName: '가상 정부과제' }

export const obligationsFixture: ObligationResponse[] = [
  { ...base, obligationId: 1, type: 'REPORT', title: '가상 착수 보고', deadline: '2026-04-15', doneDate: '2026-04-14',
    submissionUrl: 'https://gw.example.internal/fake/1', status: 'DONE', dDay: 242 },
  { ...base, obligationId: 2, type: 'SETTLEMENT', title: '가상 중간 정산', deadline: '2026-12-05',
    status: 'OVERDUE', dDay: 8 },
  { ...base, obligationId: 3, type: 'REPORT', title: '가상 중간보고', deadline: '2026-12-23',
    status: 'PENDING', dDay: -10 },
]

export const obligationListFixture: ObligationList = { items: obligationsFixture, canEdit: true, hasGrant: true }

export const obligationHandlers = [
  http.get('/api/v1/projects/:projectId/obligations', () => HttpResponse.json(obligationListFixture)),
  http.get('/api/v1/obligations', () => HttpResponse.json(obligationsFixture)),
]
