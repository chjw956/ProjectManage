import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { location, renderProjectPage } from '@/test/renderPage'
import { waStatusPm, waTxnsFixture } from '@/test/handlers/waHandlers'
import { BudgetPage } from '@/pages/Budget'

const renderBudget = (q = '') =>
  renderProjectPage('/projects/:projectId/budget', <BudgetPage />, `/projects/1/budget${q}`)

describe('예산 화면 법인카드 탭 (WA-a·WA-b)', () => {
  it('WA 연동이 꺼져 있으면 탭이 없다', async () => {
    renderBudget('?tab=card')
    expect(await screen.findByText('계획 총액')).toBeInTheDocument()
    expect(screen.queryByRole('tab', { name: '법인카드' })).not.toBeInTheDocument()
  })

  it('켜져 있으면 탭으로 카드·사용 내역을 보고, 탭은 URL에 남는다', async () => {
    server.use(http.get('/api/v1/projects/1/wa/status', () => HttpResponse.json(waStatusPm)))
    const user = userEvent.setup()
    renderBudget()
    await user.click(await screen.findByRole('tab', { name: '법인카드' }))
    expect(location.search).toContain('tab=card')
    expect((await screen.findAllByText('0001 · 이서연 · 가상 장비용')).length).toBe(3) // 카드 목록 1 + 거래 2
    expect(screen.getByText('해제됨')).toBeInTheDocument()
    const row = screen.getByText('가상 부품상').closest('tr')!
    expect(within(row).getByText('1,250,000원')).toBeInTheDocument()
    expect(within(row).getByText('결재완료')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ 새 집행 항목' })).not.toBeInTheDocument()
  })

  it('지금 가져오기 결과를 보여 준다', async () => {
    server.use(
      http.get('/api/v1/projects/1/wa/status', () => HttpResponse.json(waStatusPm)),
      http.post('/api/v1/projects/1/wa/sync', () => HttpResponse.json({ cards: 1, fetched: 4, created: 2, updated: 1, skippedHolder: 1, unknownStatus: 0 })),
    )
    const user = userEvent.setup()
    renderBudget('?tab=card')
    await user.click(await screen.findByRole('button', { name: '지금 가져오기' }))
    expect(await screen.findByText(/새로 2건, 바뀐 1건/)).toHaveTextContent('등록한 소지자의 거래가 아닌 1건은 건너뛰었습니다')
  })

  it('해제는 사유가 필수다', async () => {
    let body: Record<string, unknown> | undefined
    server.use(
      http.get('/api/v1/projects/1/wa/status', () => HttpResponse.json(waStatusPm)),
      http.patch('/api/v1/projects/1/wa/cards/3', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({ cardId: 3, active: false, label: '0001 · 이서연 · 가상 장비용' })
      }),
    )
    const user = userEvent.setup()
    renderBudget('?tab=card')
    await user.click(await screen.findByRole('button', { name: '해제' }))
    const dialog = await screen.findByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: '해제' }))
    expect(within(dialog).getByText('사유를 입력하세요')).toBeInTheDocument()
    expect(body).toBeUndefined()
    await user.type(within(dialog).getByLabelText(/해제 사유/), '가상 카드 분실')
    await user.click(within(dialog).getByRole('button', { name: '해제' }))
    await vi.waitFor(() => expect(body).toEqual({ active: false, reason: '가상 카드 분실' }))
  })

  it('카드 등록: 뒤 4자리·소지자를 검사하고 공용 카드는 이름으로 보낸다', async () => {
    let body: Record<string, unknown> | undefined
    server.use(
      http.get('/api/v1/projects/1/wa/status', () => HttpResponse.json(waStatusPm)),
      http.post('/api/v1/projects/1/wa/cards', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({ cardId: 9, last4: '4321', holderName: '가상 공용', active: true, label: '4321 · 가상 공용' }, { status: 201 })
      }),
    )
    const user = userEvent.setup()
    renderBudget('?tab=card')
    await user.click(await screen.findByRole('button', { name: '+ 카드 등록' }))
    const dialog = await screen.findByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: '등록' }))
    expect(within(dialog).getByText('카드번호 뒤 4자리(숫자)를 입력하세요')).toBeInTheDocument()
    await user.type(within(dialog).getByLabelText(/뒤 4자리/), '43a21')
    await user.selectOptions(within(dialog).getByLabelText(/소지자/), 'SHARED')
    await user.type(within(dialog).getByLabelText(/공용 카드 이름/), '가상 공용')
    await user.click(within(dialog).getByRole('button', { name: '등록' }))
    await vi.waitFor(() => expect(body).toEqual({ last4: '4321', holderName: '가상 공용' }))
  })

  it('소지자·참여자 시점: 제한 안내와 금액 비공개', async () => {
    server.use(
      http.get('/api/v1/projects/1/wa/status', () => HttpResponse.json({ ...waStatusPm, canManageCards: false, canSync: false })),
      http.get('/api/v1/projects/1/wa/transactions', () => HttpResponse.json({
        limitedView: true, items: [{ ...waTxnsFixture.items![0], amount: null, amountMasked: true }],
      })),
    )
    renderBudget('?tab=card')
    expect(await screen.findByText(/소지자는 자기 카드 내역만/)).toBeInTheDocument()
    expect(screen.getByText('비공개')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '지금 가져오기' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ 카드 등록' })).not.toBeInTheDocument()
  })

  it('미연결 거래를 비목·적요·세목과 함께 이 사업에 연결한다 (정부사업은 비목 필수)', async () => {
    let body: Record<string, unknown> | undefined
    server.use(
      http.get('/api/v1/projects/1/wa/status', () => HttpResponse.json(waStatusPm)),
      http.put('/api/v1/projects/1/wa/transactions/7', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({ ...waTxnsFixture.items![0], matched: true, stage: 'PLANNED' })
      }),
    )
    const user = userEvent.setup()
    renderBudget('?tab=card')
    const row = (await screen.findByText('가상 연구소모품몰')).closest('tr')!
    expect(within(row).getByText('미연결')).toBeInTheDocument()
    await user.click(within(row).getByRole('button', { name: '연결' }))
    const dialog = await screen.findByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: '저장' }))
    expect(within(dialog).getByText('비목을 고르세요')).toBeInTheDocument()
    expect(body).toBeUndefined()
    await user.selectOptions(within(dialog).getByLabelText(/비목/), '41')
    await user.type(within(dialog).getByLabelText('적요'), '가상 시약 구매')
    await user.type(within(dialog).getByLabelText('세목'), '가상 시약')
    await user.click(within(dialog).getByRole('button', { name: '저장' }))
    await vi.waitFor(() => expect(body).toEqual({ budgetLineId: 41, summary: '가상 시약 구매', subItem: '가상 시약' }))
  })

  it('연결된 거래는 단계·비목·적요를 보이고, 집행 항목이 있으면 연결 해제 사유가 필수다', async () => {
    let body: Record<string, unknown> | undefined
    server.use(
      http.get('/api/v1/projects/1/wa/status', () => HttpResponse.json(waStatusPm)),
      http.delete('/api/v1/projects/1/wa/transactions/6/match', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return new HttpResponse(null, { status: 204 })
      }),
    )
    const user = userEvent.setup()
    renderBudget('?tab=card')
    const row = (await screen.findByText('가상 부품상')).closest('tr')!
    expect(within(row).getByText('집행 확정')).toBeInTheDocument()
    expect(within(row).getByText('가상 재료비 · 가상 시약 · 가상 부품 구매')).toBeInTheDocument()
    await user.click(within(row).getByRole('button', { name: '수정' }))
    const dialog = await screen.findByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: '연결 해제' }))
    expect(within(dialog).getByText(/집행 항목이 지워지고/)).toBeInTheDocument()
    await user.click(within(dialog).getByRole('button', { name: '연결 해제' }))
    expect(within(dialog).getByText('사유를 입력하세요')).toBeInTheDocument()
    expect(body).toBeUndefined()
    await user.type(within(dialog).getByLabelText(/해제 사유/), '가상 오입력')
    await user.click(within(dialog).getByRole('button', { name: '연결 해제' }))
    await vi.waitFor(() => expect(body).toEqual({ reason: '가상 오입력' }))
  })
})
