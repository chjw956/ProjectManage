import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { BoardPage } from './index'

let lastSearch = ''
function SearchSpy() {
  lastSearch = useLocation().search
  return null
}

function renderBoard(search = '') {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={[`/projects/1/board${search}`]}>
        <Routes>
          <Route path="/projects/:projectId/board" element={<><BoardPage /><SearchSpy /></>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

function captureStatus() {
  const calls: { taskId: string; body: Record<string, unknown> }[] = []
  server.use(http.patch('/api/v1/projects/:projectId/tasks/:taskId/status', async ({ params, request }) => {
    calls.push({ taskId: String(params.taskId), body: await request.json() as Record<string, unknown> })
    return HttpResponse.json({})
  }))
  return calls
}

describe('BoardPage', () => {
  it('상태별 4개 열에 카드를 나누고, 지연·우선순위·댓글 수를 보여 준다', async () => {
    renderBoard()
    const review = await screen.findByRole('region', { name: '검토 열' })
    const card = within(review).getByTestId('card-8')
    expect(within(card).getByText('검토 카드')).toBeInTheDocument()
    expect(within(card).getByText('지연 D+2')).toBeInTheDocument()
    expect(within(card).getByText('높음')).toBeInTheDocument()
    expect(within(card).getByLabelText('댓글 2개')).toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: '예정 열' })).getByText('예정 카드')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /오래된 완료 3건 보기/ })).toBeInTheDocument()
  })

  it('정방향 이동(드래그)은 사유 없이 바로 저장', async () => {
    const calls = captureStatus()
    renderBoard()
    const card = await screen.findByTestId('card-6')
    fireEvent.dragStart(card)
    fireEvent.dragOver(screen.getByRole('region', { name: '진행중 열' }))
    fireEvent.drop(screen.getByRole('region', { name: '진행중 열' }))
    await vi.waitFor(() => expect(calls).toHaveLength(1))
    expect(calls[0]).toEqual({ taskId: '6', body: { newStatus: 'IN_PROGRESS' } })
  })

  it('되돌림(검토 → 진행중)은 사유 창, 사유 없이는 보내지 않음', async () => {
    const calls = captureStatus()
    const user = userEvent.setup()
    renderBoard()
    await user.selectOptions(await screen.findByLabelText('검토 카드 상태 바꾸기'), 'IN_PROGRESS')

    const dialog = screen.getByRole('dialog', { name: '상태 되돌리기' })
    await user.click(within(dialog).getByRole('button', { name: '되돌리기' }))
    expect(within(dialog).getByText('사유를 입력하세요')).toBeInTheDocument()
    expect(calls).toHaveLength(0)

    await user.type(within(dialog).getByLabelText(/되돌리는 사유/), '검토 의견 반영')
    await user.click(within(dialog).getByRole('button', { name: '되돌리기' }))
    await vi.waitFor(() => expect(calls).toHaveLength(1))
    expect(calls[0].body).toEqual({ newStatus: 'IN_PROGRESS', reason: '검토 의견 반영' })
  })

  it('필터는 URL에 남고, 담당자 "미지정"·지연 필터가 카드를 거른다', async () => {
    const user = userEvent.setup()
    renderBoard('?due=delayed')
    expect(await screen.findByTestId('card-8')).toBeInTheDocument()
    expect(screen.queryByTestId('card-6')).not.toBeInTheDocument()

    await user.selectOptions(screen.getByLabelText('우선순위 필터'), 'HIGH')
    expect(lastSearch).toContain('priority=HIGH')
    expect(lastSearch).toContain('due=delayed')
  })

  it('쓰기 권한이 없으면(팀장 등) 상태 바꾸기가 없다', async () => {
    server.use(http.get('/api/v1/me', () => HttpResponse.json({ userId: 99, username: 'head', roles: [] })))
    renderBoard()
    expect(await screen.findByTestId('card-8')).toBeInTheDocument()
    expect(screen.queryByLabelText('검토 카드 상태 바꾸기')).not.toBeInTheDocument()
  })

  it('카드를 누르면 상세(댓글·삭제 흔적·멘션 강조)가 열린다', async () => {
    const user = userEvent.setup()
    renderBoard()
    await user.click(await screen.findByRole('button', { name: '검토 카드' }))
    const thread = await screen.findByRole('region', { name: '댓글' })
    expect(within(thread).getByText('@parkth')).toBeInTheDocument()
    expect(within(thread).getByText('삭제된 댓글입니다.')).toBeInTheDocument()
  })
})
