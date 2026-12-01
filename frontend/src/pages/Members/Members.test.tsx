import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { grantsFixture, pmoMeFixture } from '@/test/handlers/collabHandlers'
import { MembersPage } from './index'

function renderPage() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={['/projects/1/members']}>
        <Routes><Route path="/projects/:projectId/members" element={<MembersPage />} /></Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('MembersPage', () => {
  it('활성 참여자 표, 종료된 참여는 접어서 보여 준다', async () => {
    const user = userEvent.setup()
    renderPage()
    expect(await screen.findByText('김민준')).toBeInTheDocument()
    expect(screen.getByText('박태현')).toBeInTheDocument()
    expect(screen.queryByText('한예린')).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: /종료된 참여 1건/ }))
    expect(screen.getByText('한예린')).toBeInTheDocument()
  })

  it('PM이면 참여자 추가: 검색해서 고르고 역할을 정해 요청한다 (사유는 선택)', async () => {
    let body: unknown
    server.use(http.post('/api/v1/projects/1/members', async ({ request }) => {
      body = await request.json()
      return HttpResponse.json({}, { status: 201 })
    }))
    const user = userEvent.setup()
    renderPage()
    await user.click(await screen.findByRole('button', { name: '+ 참여자 추가' }))
    await user.type(screen.getByLabelText(/사용자 검색/), '정하')
    await user.click(await screen.findByRole('option', { name: /정하늘/ }))
    await user.selectOptions(screen.getByLabelText('역할'), 'APPROVER')
    await user.click(screen.getByRole('button', { name: '추가' }))

    await vi.waitFor(() => expect(body).toMatchObject({ userId: 5, role: 'APPROVER' }))
    expect((body as { reason?: string }).reason).toBeUndefined()
  })

  it('참여 정보 변경은 사유 없이는 보내지 않는다', async () => {
    let called = false
    server.use(http.patch('/api/v1/projects/1/members/:id', () => {
      called = true
      return HttpResponse.json({})
    }))
    const user = userEvent.setup()
    renderPage()
    await user.click(await screen.findByRole('button', { name: '박태현 참여 정보 변경' }))
    await user.selectOptions(screen.getByLabelText('역할'), 'PM')
    await user.click(screen.getByRole('button', { name: '저장' }))
    expect(screen.getByText('변경 사유를 입력하세요')).toBeInTheDocument()
    expect(called).toBe(false)

    await user.type(screen.getByLabelText(/변경 사유/), '공동 PM')
    await user.click(screen.getByRole('button', { name: '저장' }))
    await vi.waitFor(() => expect(called).toBe(true))
  })

  it('관리 권한이 없으면(참여자) 추가·변경 버튼이 없다', async () => {
    server.use(http.get('/api/v1/me', () => HttpResponse.json({ userId: 3, username: 'parkth', displayName: '박태현', roles: [] })))
    renderPage()
    expect(await screen.findByText('김민준')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ 참여자 추가' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /참여 정보 변경/ })).not.toBeInTheDocument()
  })

  it('PMO는 PM이 아니어도 관리 버튼이 보이지만 열람 요청 승인 패널은 PM에게만', async () => {
    server.use(
      http.get('/api/v1/me', () => HttpResponse.json(pmoMeFixture)),
      http.get('/api/v1/projects/1/access-grants', () => HttpResponse.json(grantsFixture)),
    )
    renderPage()
    expect(await screen.findByRole('button', { name: '+ 참여자 추가' })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: '기밀 열람 요청' })).not.toBeInTheDocument()
  })

  it('PM에게 열람 요청 패널: 승인을 누르면 APPROVE로 요청', async () => {
    let body: unknown
    server.use(
      http.get('/api/v1/projects/1/access-grants', () => HttpResponse.json(grantsFixture)),
      http.patch('/api/v1/projects/1/access-grants/5', async ({ request }) => {
        body = await request.json()
        return HttpResponse.json({})
      }),
    )
    const user = userEvent.setup()
    renderPage()
    const panel = await screen.findByRole('region', { name: '기밀 열람 요청' })
    expect(within(panel).getByText('윤서준')).toBeInTheDocument()
    await user.click(within(panel).getByRole('button', { name: '승인' }))
    await vi.waitFor(() => expect(body).toMatchObject({ decision: 'APPROVE' }))
  })

  it('조회 권한이 없으면(403) 서버 메시지를 보여 준다', async () => {
    server.use(http.get('/api/v1/projects/1/members', () =>
      HttpResponse.json({ status: 403, detail: '사업 접근 권한이 없습니다: 1' }, { status: 403 })))
    renderPage()
    expect(await screen.findByText('사업 접근 권한이 없습니다: 1')).toBeInTheDocument()
  })
})
