import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import type { Briefing, BriefingView } from '@/api/generated/model'
import { server } from '@/test/setup'
import { location, renderProjectPage } from '@/test/renderPage'
import { BriefingPage } from './index'

const briefing: Briefing = {
  generatedOn: '2026-12-13',
  overview: { projectId: 1, name: '가상 브리핑 사업', type: 'GOV', phase: '실행', startDate: '2026-03-01', endDate: '2027-02-28',
    summary: '가상 공정 데이터 통합', ownerDeptName: '가상팀', securityLevel: 'NORMAL',
    grant: { taskNo: 'FAKE-2026-001', agency: '가상전담기관', agreementStart: '2026-03-01', agreementEnd: '2027-02-28' } },
  status: { status: 'CAUTION', reasons: ['열린 상급 이슈 1건'], progress: 42,
    nextMilestone: { name: '가상 중간 점검', plannedDate: '2026-12-20', dDay: -7 },
    nextObligation: { obligationId: 3, title: '가상 중간보고', deadline: '2026-12-23', dDay: -10 } },
  events: [{ eventId: 31, date: '2026-11-20', type: 'DECISION', summary: '가상 솔루션 B로 변경' }],
  majorEventTotal: 4,
  decisions: [{ decisionId: 2, date: '2026-11-20', content: '가상 솔루션 B로 변경', background: '응답 지연', reason: '응답 속도 기준 충족', decider: '김가상' }],
  validDecisionTotal: 1,
  open: { issues: [{ issueId: 7, title: '가상 보안 요건', grade: 'HIGH', targetDate: '2026-12-10', assignee: '박가상', overdue: true }],
    openIssueTotal: 3, overdueObligations: 0, delayedTasks: 2, evidenceMissing: 1 },
  documents: [{ documentId: 5, title: '가상 성능 검토서', source: 'URL', location: 'https://intra.example/review', refCount: 2 }],
  folders: [{ folderId: 1, label: '증적자료', path: '/mnt/nas/가상/증적' }],
  people: [{ userId: 1, name: '김가상', dept: '가상팀', role: 'PM', recentActivity: 5 }],
}

const views: string[] = []
function serve(view: Partial<BriefingView>) {
  views.length = 0
  server.use(http.get('/api/v1/projects/1/briefing', ({ request }) => {
    views.push(new URL(request.url).searchParams.get('view') ?? '')
    return HttpResponse.json({ briefing, showing: 'LIVE', pinned: null, changesSincePin: 0, canPin: false, history: [], ...view })
  }))
}

const render = (q = '') => renderProjectPage('/projects/:projectId/briefing', <BriefingPage />, `/projects/1/briefing${q}`)

describe('BriefingPage', () => {
  it('6칸을 보여 주고 각 항목은 근거 화면으로 이어진다', async () => {
    serve({})
    render()
    expect(await screen.findByRole('heading', { name: /이 사업은 무엇인가/ })).toBeInTheDocument()
    expect(screen.getByText(/FAKE-2026-001/)).toBeInTheDocument()
    expect(screen.getByText('주의')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '가상 솔루션 B로 변경' })).toHaveAttribute('href', '/projects/1/decisions?decision=2')
    expect(screen.getByText('이유: 응답 속도 기준 충족')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '가상 보안 요건' })).toHaveAttribute('href', '/projects/1/issues?issue=7')
    expect(screen.getByText('2026.12.10 초과')).toBeInTheDocument()
    expect(screen.getByText('지연 업무 2건')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '가상 성능 검토서' })).toHaveAttribute('href', 'https://intra.example/review')
    expect(screen.getByText('김가상', { selector: 'span.font-medium' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('아직 PM이 검수해 고정한 본이 없습니다')
    expect(screen.queryByRole('button', { name: '이 내용으로 고정' })).not.toBeInTheDocument()
  })

  it('검수본이 있으면 먼저 보여 주고, 자동본 전환은 URL(view=live)', async () => {
    serve({ showing: 'PINNED', changesSincePin: 3,
      pinned: { briefingId: 1, pinnedAt: '2026-12-01T10:00:00+09:00', pinnedByName: '김가상', note: '협력사 먼저 만나기' },
      history: [{ briefingId: 1, pinnedAt: '2026-12-01T10:00:00+09:00', pinnedByName: '김가상' }] })
    const user = userEvent.setup()
    render()
    const banner = await screen.findByRole('status')
    expect(banner).toHaveTextContent('검수본')
    expect(banner).toHaveTextContent('고정 뒤 새 기록 3건')
    expect(banner).toHaveTextContent('PM 메모: 협력사 먼저 만나기')
    await user.click(within(banner).getByRole('button', { name: '지금 자동본 보기' }))
    expect(location.search).toContain('view=live')
    await vi.waitFor(() => expect(views).toContain('live'))
  })

  it('PM은 메모와 함께 고정한다', async () => {
    serve({ canPin: true })
    let body: unknown
    server.use(http.post('/api/v1/projects/1/briefing/pin', async ({ request }) => {
      body = await request.json()
      return HttpResponse.json({ briefing, showing: 'PINNED', canPin: true, history: [] })
    }))
    const user = userEvent.setup()
    render()
    await user.click(await screen.findByRole('button', { name: '이 내용으로 고정' }))
    const dialog = screen.getByRole('dialog', { name: '브리핑 고정' })
    await user.type(within(dialog).getByLabelText(/인수인계 메모/), '결정 로그부터 읽기')
    await user.click(within(dialog).getByRole('button', { name: '고정' }))
    await vi.waitFor(() => expect(body).toEqual({ note: '결정 로그부터 읽기' }))
    await vi.waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })
})
