import { HttpResponse, http } from 'msw'
import type { DecisionResponse, IssueResponse, TimelinePage, WeeklyOverview, WeeklyReport } from '@/api/generated/model'
import { openIssuesFixture } from '../fixtures/issues'

export const closedIssueFixture: IssueResponse = {
  issueId: 3, title: '가상 서버 사양 부족', grade: 'MID', status: 'CLOSED', assignee: '박태현', assigneeUserId: 3,
  occurredAt: '2026-10-20', targetDate: '2026-11-10', resolution: '가상 메모리 증설 완료', resolvedAt: '2026-11-06', overdue: false,
}

export const decisionsFixture: DecisionResponse[] = [
  { decisionId: 2, decisionDate: '2026-11-20', content: '가상 솔루션 B로 변경', background: '가상 성능 이슈',
    reason: '응답 속도 기준 충족', decider: '김민준', deciderUserId: 1, status: 'VALID',
    predecessor: { decisionId: 1, decisionDate: '2026-02-28', content: '가상 솔루션 A 채택', status: 'CHANGED' } },
  { decisionId: 1, decisionDate: '2026-02-28', content: '가상 솔루션 A 채택', reason: '비용이 가장 낮음',
    decider: '김민준', deciderUserId: 1, status: 'CHANGED',
    successor: { decisionId: 2, decisionDate: '2026-11-20', content: '가상 솔루션 B로 변경', status: 'VALID' } },
]

export const timelineFixture: TimelinePage = {
  total: 3, page: 0, size: 50,
  items: [
    { eventId: 30, eventDate: '2026-11-20', type: 'DECISION', summary: '결정 변경: 가상 솔루션 B로 변경', author: '김민준',
      source: 'MANUAL', importance: 2, reason: '응답 속도 기준 충족', afterState: '{"decision":"가상 솔루션 B로 변경"}',
      beforeState: '{"decision":"가상 솔루션 A 채택"}', refType: 'DECISION', refEntityId: 2,
      documents: [{ documentId: 5, title: '가상 성능 검토서', source: 'URL', location: 'https://wiki.example.local/perf' }] },
    { eventId: 29, eventDate: '2026-11-20', type: 'STATUS_CHANGED', summary: '카드: 상태 예정 → 진행중', author: '박태현',
      source: 'MANUAL', importance: 0, documents: [] },
    { eventId: 20, eventDate: '2026-11-02', type: 'SCHEDULE_CHANGED', summary: '설계 일정 변경', author: '김민준',
      source: 'MANUAL', importance: 1, reason: '가상 협력사 지연', documents: [] },
  ],
}

export const weeklyFixture: WeeklyOverview = {
  currentWeek: '2026-W49', currentWeekStart: '2026-11-30',
  history: [
    { updateId: 1, week: '2026-W48', weekStart: '2026-11-23', doneText: '- 가상 모듈 검토 요청', todoText: '- 통합 테스트',
      authorName: '김민준' },
  ],
}

export const weeklyReportFixture: WeeklyReport = {
  week: '2026-W49', weekStart: '2026-11-30', submittedCount: 1, missingProjects: ['가상 조용한 사업'],
  markdown: '# 주간 보고 2026-W49 (11/30 ~ 12/04)\n\n## 가상 사업\n\n**이번 주 한 일**\n\n- 가상 개발\n\n## 미작성\n\n- 가상 조용한 사업\n',
}

export const recordHandlers = [
  http.get('/api/v1/projects/:projectId/issues/:issueId', ({ params }) => {
    const all = [...openIssuesFixture, closedIssueFixture]
    const found = all.find((i) => String(i.issueId) === params.issueId)
    return found ? HttpResponse.json(found) : new HttpResponse(null, { status: 404 })
  }),
  http.get('/api/v1/projects/:projectId/decisions', ({ request }) => {
    const validOnly = new URL(request.url).searchParams.get('validOnly') === 'true'
    return HttpResponse.json(validOnly ? decisionsFixture.filter((d) => d.status === 'VALID') : decisionsFixture)
  }),
  http.get('/api/v1/projects/:projectId/decisions/:decisionId', ({ params }) =>
    HttpResponse.json(decisionsFixture.find((d) => String(d.decisionId) === params.decisionId))),
  http.get('/api/v1/projects/:projectId/timeline', () => HttpResponse.json(timelineFixture)),
  http.get('/api/v1/projects/:projectId/weekly', () => HttpResponse.json(weeklyFixture)),
  http.get('/api/v1/weekly-report', () => HttpResponse.json(weeklyReportFixture)),
]
