import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { server } from '@/test/setup'
import { LoginPage } from './index'

function renderAt(path: string) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/projects/:id/home" element={<p>사업 홈 화면</p>} />
          <Route path="/dashboard" element={<p>대시보드 화면</p>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('LoginPage', () => {
  beforeEach(() => {
    server.use(http.get('/api/auth/config', () => HttpResponse.json({ mode: 'form' })))
  })

  it('로그인하면 원래 가려던 화면으로 간다', async () => {
    let body: unknown
    server.use(http.post('/api/auth/login', async ({ request }) => {
      body = await request.json()
      return new HttpResponse(null, { status: 204 })
    }))
    const user = userEvent.setup()
    renderAt('/login?next=%2Fprojects%2F3%2Fhome')
    await user.type(await screen.findByLabelText('아이디'), ' kminj ')
    await user.type(screen.getByLabelText('비밀번호'), '가상비밀번호')
    await user.click(screen.getByRole('button', { name: '로그인' }))
    expect(await screen.findByText('사업 홈 화면')).toBeInTheDocument()
    expect(body).toEqual({ username: 'kminj', password: '가상비밀번호' })
  })

  it('틀리면 서버 문구를 보여 주고, 다른 사이트 주소로는 보내지 않는다', async () => {
    let calls = 0
    server.use(http.post('/api/auth/login', () => {
      calls += 1
      return calls === 1
        ? HttpResponse.json({ detail: '아이디 또는 비밀번호가 맞지 않습니다.' }, { status: 401 })
        : new HttpResponse(null, { status: 204 })
    }))
    const user = userEvent.setup()
    renderAt('/login?next=%2F%2Fevil.example')
    await user.type(await screen.findByLabelText('아이디'), 'kminj')
    await user.type(screen.getByLabelText('비밀번호'), 'x')
    await user.click(screen.getByRole('button', { name: '로그인' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('아이디 또는 비밀번호가 맞지 않습니다.')
    await user.click(screen.getByRole('button', { name: '로그인' }))
    expect(await screen.findByText('대시보드 화면')).toBeInTheDocument()
  })

  it('빈 칸이면 보내지 않는다', async () => {
    const user = userEvent.setup()
    renderAt('/login')
    await user.click(await screen.findByRole('button', { name: '로그인' }))
    expect(await screen.findByText('아이디를 입력하세요.')).toBeInTheDocument()
    expect(screen.getByText('비밀번호를 입력하세요.')).toBeInTheDocument()
  })

  it('로그인 방식이 설정되지 않았으면 안내만', async () => {
    server.use(http.get('/api/auth/config', () => HttpResponse.json({ mode: 'none' })))
    renderAt('/login')
    expect(await screen.findByText(/로그인 방식이 설정되지 않았습니다/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '로그인' })).not.toBeInTheDocument()
  })
})
