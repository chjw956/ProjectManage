import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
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

  it('사업 템플릿: 목록(사용 안 함 포함), 항목 편집 후 저장하면 항목 전체를 보낸다, 미리 보기', async () => {
    asRoles(['PMO'])
    const bodies: unknown[] = []
    server.use(http.put('/api/v1/project-templates/:id', async ({ request }) => {
      bodies.push(await request.json())
      const { templateDetailFixture } = await import('@/test/handlers/adminHandlers')
      return HttpResponse.json(templateDetailFixture)
    }))
    const user = userEvent.setup()
    renderPage('/admin?tab=templates&template=1')
    expect(await screen.findByText('가상 꺼진 템플릿')).toBeInTheDocument()
    expect(await screen.findByDisplayValue('가상 요구 분석')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '가상 인건비 삭제' }))
    await user.click(screen.getByRole('button', { name: '+ 비목' }))
    const names = screen.getAllByRole('textbox', { name: '비목 이름' })
    await user.type(names[names.length - 1], '가상 재료비')
    await user.click(screen.getByRole('button', { name: '저장' }))
    await waitFor(() => expect(bodies).toHaveLength(1))
    const body = bodies[0] as { items: { kind: string; name: string; parentKey?: string }[] }
    expect(body.items.filter((i) => i.kind === 'BUDGET_LINE').map((i) => i.name)).toEqual(['가상 재료비'])
    expect(body.items.find((i) => i.kind === 'TASK')?.parentKey).toBe('10')

    fireEvent.change(screen.getByLabelText('협약 시작일로 미리 보기'), { target: { value: '2027-03-01' } })
    expect(await screen.findByText('2027.08.28')).toBeInTheDocument()
  })

  it('전체 사업 표의 "템플릿으로"는 사업에서 초안을 만들고 템플릿 탭으로 간다', async () => {
    asRoles(['PMO'])
    const calls: string[] = []
    server.use(http.post('/api/v1/projects/:id/template', ({ params }) => {
      calls.push(String(params.id))
      return HttpResponse.json({ templateId: 1, name: '초안', projectType: 'GOV', defaultMonths: 12, active: false, items: [] }, { status: 201 })
    }))
    const user = userEvent.setup()
    renderPage()
    const row = (await screen.findByText('가상 사내 사업')).closest('tr')!
    await user.click(within(row).getByRole('button', { name: '템플릿으로' }))
    expect(await screen.findByRole('tab', { name: '사업 템플릿' })).toHaveAttribute('aria-selected', 'true')
    expect(calls).toEqual(['1'])
  })

  it('연동 탭(SYS_ADMIN): 클라이언트와 허용 범위만 보이고 토큰은 없다', async () => {
    asRoles(['SYS_ADMIN'])
    renderPage('/admin?tab=integration')
    expect(await screen.findByText('llm-hub')).toBeInTheDocument()
    expect(screen.getByText('조회')).toBeInTheDocument()
    expect(screen.getByText('설정됨')).toBeInTheDocument()
  })

  it('연동 탭: 알림 채널 상태와 실패 다시 보내기', async () => {
    asRoles(['SYS_ADMIN'])
    const user = userEvent.setup()
    renderPage('/admin?tab=integration')
    expect(await screen.findByText('가짜 발송(로그)')).toBeInTheDocument()
    expect(screen.getByText('사용 안 함')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '실패 다시 보내기' }))
    expect(await screen.findByText('메일 실패 2건을 다시 보냈습니다.')).toBeInTheDocument()
  })

  it('연동 탭: 테스트 메일 보내기', async () => {
    asRoles(['SYS_ADMIN'])
    const user = userEvent.setup()
    renderPage('/admin?tab=integration')
    await user.type(await screen.findByLabelText('테스트 메일'), 'me@example.internal')
    await user.click(screen.getByRole('button', { name: '보내기' }))
    expect(await screen.findByText('보냈습니다. 받은편지함을 확인하세요.')).toBeInTheDocument()
  })

  it('증빙 유형(PMO): 챗봇 별칭을 보여 주고, 수정하면 쉼표 문자열로 보낸다', async () => {
    asRoles(['PMO'])
    const sent: unknown[] = []
    server.use(
      http.get('/api/v1/evidence-types', () => HttpResponse.json([
        { evidenceTypeId: 1, code: 'TAX_INVOICE', name: '세금계산서', defaultTarget: 'PAYMENT', sortOrder: 10, active: true, aliases: ['세계', '계산서'] },
      ])),
      http.put('/api/v1/evidence-types/1', async ({ request }) => {
        sent.push(await request.json())
        return HttpResponse.json({ evidenceTypeId: 1, code: 'TAX_INVOICE', name: '세금계산서', active: true, aliases: ['세계'] })
      }),
    )
    const user = userEvent.setup()
    renderPage('/admin?tab=evidence-types')
    const row = (await screen.findByText('세금계산서')).closest('tr')!
    expect(within(row).getByText('세계, 계산서')).toBeInTheDocument()
    await user.click(within(row).getByRole('button', { name: '수정' }))
    const input = screen.getByLabelText(/챗봇 별칭/)
    expect(input).toHaveValue('세계, 계산서')
    await user.clear(input)
    await user.type(input, '세계')
    await user.click(screen.getByRole('button', { name: '저장' }))
    await waitFor(() => expect(sent).toHaveLength(1))
    expect(sent[0]).toMatchObject({ code: 'TAX_INVOICE', name: '세금계산서', aliases: '세계' })
  })

  it('연동 탭: 문서 색인 현황(사업 ID·건수·질문 통계)과 첫 색인 미리보기', async () => {
    asRoles(['SYS_ADMIN'])
    const user = userEvent.setup()
    renderPage('/admin?tab=integration')
    const section = await screen.findByRole('region', { name: '문서 색인' })
    expect(await within(section).findByText('켜짐')).toBeInTheDocument()
    expect(within(section).getByText('대기 1건 · 실패 2건')).toBeInTheDocument()
    expect(within(section).getByText('#2')).toBeInTheDocument()
    expect(within(section).getByLabelText('질문 통계')).toHaveTextContent('질문 7건 (규칙으로 해석 못 해 본문 검색 2건)')
    expect(within(section).getByText('증빙 누락 4 · 본문 검색 3')).toBeInTheDocument()
    await user.click(within(section).getByRole('button', { name: '첫 색인 미리보기' }))
    const result = await within(section).findByLabelText('미리보기 결과')
    expect(result).toHaveTextContent('사업 1개 · 전체 10.0MB · 색인 대상 5.0MB')
    expect(result).toHaveTextContent('pdf 10 · hwp 5 · zip 3')
  })
})
