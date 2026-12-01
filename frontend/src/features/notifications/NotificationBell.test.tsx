import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { NotificationBell } from './NotificationBell'

function renderBell() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={['/']}>
        <Routes>
          <Route path="/" element={<NotificationBell />} />
          <Route path="/projects/:id/home" element={<p>사업 홈 화면</p>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('NotificationBell', () => {
  it('읽지 않은 알림 수를 배지로 보여 준다', async () => {
    renderBell()
    expect(await screen.findByTestId('notification-badge')).toHaveTextContent('2')
  })

  it('열면 목록이 보이고, "모두 읽음"이 API를 부른다', async () => {
    let calledReadAll = false
    server.use(http.patch('/api/v1/notifications/read-all', () => {
      calledReadAll = true
      return new HttpResponse(null, { status: 204 })
    }))
    const user = userEvent.setup()
    renderBell()
    await user.click(await screen.findByRole('button', { name: '알림 2건' }))

    const panel = screen.getByRole('dialog', { name: '알림 목록' })
    expect(within(panel).getByText(/담당자로 지정되었습니다/)).toBeInTheDocument()
    expect(within(panel).getByText('배정')).toBeInTheDocument()

    await user.click(within(panel).getByRole('button', { name: '모두 읽음' }))
    expect(calledReadAll).toBe(true)
  })

  it('알림을 누르면 읽음 처리하고 그 사업 홈으로 이동한다', async () => {
    const read: string[] = []
    server.use(http.patch('/api/v1/notifications/:id/read', ({ params }) => {
      read.push(String(params.id))
      return new HttpResponse(null, { status: 204 })
    }))
    const user = userEvent.setup()
    renderBell()
    await user.click(await screen.findByRole('button', { name: '알림 2건' }))
    await user.click(screen.getByText(/담당자로 지정되었습니다/))

    expect(await screen.findByText('사업 홈 화면')).toBeInTheDocument()
    expect(read).toEqual(['1'])
  })

  it('알림이 없으면 배지 없이 안내 문구를 보여 준다', async () => {
    server.use(http.get('/api/v1/notifications', () => HttpResponse.json([])))
    const user = userEvent.setup()
    renderBell()
    await user.click(await screen.findByRole('button', { name: '알림 0건' }))
    expect(screen.queryByTestId('notification-badge')).not.toBeInTheDocument()
    expect(screen.getByText('새 알림이 없습니다.')).toBeInTheDocument()
  })
})
