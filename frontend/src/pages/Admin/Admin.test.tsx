import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { http, HttpResponse } from 'msw'
import { MemoryRouter } from 'react-router-dom'
import { server } from '@/test/setup'
import { meFixture } from '@/test/handlers/collabHandlers'
import { AdminPage } from './index'

const asRoles = (roles: string[]) =>
  server.use(http.get('/api/v1/me', () => HttpResponse.json({ ...meFixture, roles })))

const renderPage = (url = '/admin') => render(
  <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <MemoryRouter initialEntries={[url]}><AdminPage /></MemoryRouter>
  </QueryClientProvider>,
)

describe('AdminPage', () => {
  it('PMO는 사업·증빙 유형·기밀 열람 요청 탭만 본다. 사업 표: PM 없음 경고, 기밀 마스킹, 집행률', async () => {
    asRoles(['PMO'])
    renderPage()
    expect(await screen.findByRole('tab', { name: '사업' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.queryByRole('tab', { name: '감사 로그' })).not.toBeInTheDocument()
    expect(screen.queryByRole('tab', { name: '사용자·역할' })).not.toBeInTheDocument()

    const row = (await screen.findByText('가상 정부과제')).closest('tr')!
    expect(within(row).getByText('PM 없음')).toBeInTheDocument()
    expect(within(row).getByText('D-10')).toBeInTheDocument()
    expect(screen.getByText('30.7%')).toBeInTheDocument()
    const secretRow = screen.getByText('가상 기밀 사업').closest('tr')!
    expect(within(secretRow).queryByRole('link')).not.toBeInTheDocument()
    expect(within(secretRow).queryByRole('button', { name: '보관' })).not.toBeInTheDocument()
  })

  it('보관 확인 창은 사유가 있어야 보낸다', async () => {
    asRoles(['PMO'])
    const bodies: unknown[] = []
    server.use(http.post('/api/v1/projects/:id/archive', async ({ request }) => {
      bodies.push(await request.json())
      return new HttpResponse(null, { status: 204 })
    }))
    const user = userEvent.setup()
    renderPage()
    const row = (await screen.findByText('가상 사내 사업')).closest('tr')!
    await user.click(within(row).getByRole('button', { name: '보관' }))
    const submit = screen.getByRole('button', { name: '사업 보관(종료)' })
    expect(submit).toBeDisabled()
    await user.type(screen.getByRole('textbox', { name: /사유/ }), '사업 종료')
    await user.click(submit)
    expect(bodies).toEqual([{ reason: '사업 종료' }])
  })

  it('SYS_ADMIN은 사업 탭이 없고, 역할 변경은 사유가 필요하며 본인 SYS_ADMIN은 해제할 수 없다', async () => {
    asRoles(['SYS_ADMIN'])
    const bodies: unknown[] = []
    server.use(http.put('/api/v1/admin/users/:id/roles', async ({ request }) => {
      bodies.push(await request.json())
      return HttpResponse.json({})
    }))
    const user = userEvent.setup()
    renderPage('/admin?tab=users')
    expect(await screen.findByRole('tab', { name: '사용자·역할' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.queryByRole('tab', { name: '사업' })).not.toBeInTheDocument()

    const me = (await screen.findByText('김민준')).closest('tr')!
    await user.click(within(me).getByRole('button', { name: '역할 변경' }))
    expect(screen.getByRole('checkbox', { name: /시스템 관리자/ })).toBeDisabled()
    await user.click(screen.getByRole('checkbox', { name: /PMO/ }))
    await user.click(screen.getByRole('button', { name: '저장' }))
    expect(await screen.findByText('사유를 입력하세요.')).toBeInTheDocument()
    expect(bodies).toHaveLength(0)
    await user.type(screen.getByRole('textbox', { name: /사유/ }), '가상 지정')
    await user.click(screen.getByRole('button', { name: '저장' }))
    await screen.findByRole('tab', { name: '사용자·역할' })
    expect(bodies).toEqual([{ roles: ['SYS_ADMIN', 'PMO'], reason: '가상 지정' }])
  })

  it('감사 로그: 필터는 URL 값으로 조회하고 상세를 펼친다', async () => {
    asRoles(['SYS_ADMIN'])
    const urls: string[] = []
    server.use(http.get('/api/v1/admin/audit-logs', async ({ request }) => {
      urls.push(request.url)
      const { auditPageFixture } = await import('@/test/handlers/adminHandlers')
      return HttpResponse.json(auditPageFixture)
    }))
    const user = userEvent.setup()
    renderPage('/admin?tab=audit&from=2026-12-01&to=2026-12-12&action=READ')
    expect(await screen.findByText('#1 가상 사내 사업')).toBeInTheDocument()
    expect(urls[0]).toContain('from=2026-12-01')
    expect(urls[0]).toContain('action=READ')
    await user.click(screen.getByRole('button', { name: '상세' }))
    expect(screen.getByText(/가상 지정/)).toBeInTheDocument()
  })

  it('e-HR 탭은 실행 이력을 보여 주고, 미리 보기는 dryRun=true로 실행한다', async () => {
    asRoles(['SYS_ADMIN'])
    const urls: string[] = []
    server.use(http.post('/api/v1/admin/ehr-sync', ({ request }) => {
      urls.push(request.url)
      return HttpResponse.json({ runId: 3, status: 'SUCCESS', dryRun: true })
    }))
    const user = userEvent.setup()
    renderPage('/admin?tab=ehr')
    expect(await screen.findByText('미매칭 1명')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '미리 보기' }))
    await user.click(screen.getByRole('button', { name: '실행' }))
    await screen.findByText('미매칭 1명')
    expect(urls[0]).toContain('dryRun=true')
  })

  it('관리 역할이 없으면 안내만', async () => {
    asRoles([])
    renderPage()
    expect(await screen.findByText('관리자 권한(PMO·시스템 관리자)이 없습니다.')).toBeInTheDocument()
  })
})
