import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { location, renderProjectPage } from '@/test/renderPage'
import { govProjectHomeFixture } from '@/test/fixtures/projectHome'
import { budgetFixture, maskedBudgetFixture } from '@/test/handlers/budgetHandlers'
import { BudgetPage } from './index'

const renderBudget = (q = '') =>
  renderProjectPage('/projects/:projectId/budget', <BudgetPage />, `/projects/1/budget${q}`)

describe('BudgetPage', () => {
  it('요약 카드·입력 점검 배너·월별 표는 서버 값을 그대로 보여 준다', async () => {
    renderBudget()
    const planned = (await screen.findByText('계획 총액')).parentElement!
    expect(within(planned).getByText('160백만원')).toBeInTheDocument()
    expect(screen.getAllByText('62.5%').length).toBeGreaterThan(0)
    expect(screen.getByRole('status')).toHaveTextContent('계획금액 미정 1건')
    expect(screen.getByRole('status')).toHaveTextContent('1건은 합계에서 제외')
    expect(screen.getByText('3 / 3건')).toBeInTheDocument()
    expect(screen.getAllByText('JV 설립 예정').length).toBe(2)
    expect(screen.getByRole('heading', { name: '월별 누계' })).toBeInTheDocument()
  })

  it('필터·보기 모드는 URL에 남고, 필터 값이 API 요청에 들어간다', async () => {
    const urls: string[] = []
    server.use(http.get('/api/v1/projects/1/budget', ({ request }) => {
      urls.push(request.url)
      return HttpResponse.json(budgetFixture)
    }))
    const user = userEvent.setup()
    renderBudget()
    await user.selectOptions(await screen.findByLabelText('전체 주체'), 'NONE')
    expect(location.search).toContain('executor=NONE')
    await vi.waitFor(() => expect(urls.some((u) => u.includes('executor=NONE'))).toBe(true))

    await user.click(screen.getByRole('button', { name: '목록' }))
    expect(location.search).toContain('view=list')
    expect(screen.getByRole('columnheader', { name: '실집행일' })).toBeInTheDocument()
    expect(screen.getAllByText('지연').length).toBeGreaterThan(0)
  })

  it('금액 권한이 없으면 금액은 비공개, 집행률만 보이고 등록 버튼·기준일 입력이 없다', async () => {
    server.use(http.get('/api/v1/projects/1/budget', () => HttpResponse.json(maskedBudgetFixture)))
    renderBudget('?view=list')
    expect((await screen.findAllByText('비공개')).length).toBe(2)
    expect(screen.getAllByText('62.5%').length).toBeGreaterThan(0)
    expect(screen.queryByText('160백만원')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ 새 집행 항목' })).not.toBeInTheDocument()
    expect(screen.queryByLabelText('예정일')).not.toBeInTheDocument()
  })

  it('기준일을 바꾸면 사유가 필수다', async () => {
    let body: Record<string, unknown> | undefined
    server.use(http.put('/api/v1/projects/1/budget/base-event', async ({ request }) => {
      body = await request.json() as Record<string, unknown>
      return HttpResponse.json({ baseEventId: 1, name: 'JV 설립' })
    }))
    const user = userEvent.setup()
    renderBudget()
    await user.click(await screen.findByRole('button', { name: '미정으로 되돌리기' }))
    await user.click(screen.getByRole('button', { name: '저장' }))
    expect(screen.getByText('기준일을 바꾸려면 사유를 입력하세요')).toBeInTheDocument()
    expect(body).toBeUndefined()

    await user.type(screen.getByLabelText(/변경 사유/), '가상 협의 원점')
    await user.click(screen.getByRole('button', { name: '저장' }))
    await vi.waitFor(() => expect(body).toEqual({ name: 'JV 설립', memo: '가상 법인 설립 가정', reason: '가상 협의 원점' }))
  })

  it('등록: 금액은 원 단위로 보내고, 실집행일·집행금액은 함께 입력해야 한다', async () => {
    let body: Record<string, unknown> | undefined
    server.use(http.post('/api/v1/projects/1/payments', async ({ request }) => {
      body = await request.json() as Record<string, unknown>
      return HttpResponse.json({ paymentId: 1 }, { status: 201 })
    }))
    const user = userEvent.setup()
    renderBudget()
    await user.click(await screen.findByRole('button', { name: '+ 새 집행 항목' }))
    const dialog = screen.getByRole('dialog', { name: '새 집행 항목' })
    await user.type(within(dialog).getByLabelText(/항목명/), '가상 장비 구매')
    await user.type(within(dialog).getByLabelText(/계획일/), '2027-03-02')
    await user.type(within(dialog).getByLabelText(/계획금액/), '416000000')
    expect(within(dialog).getByText('≈ 416백만원')).toBeInTheDocument()
    await user.type(within(dialog).getByLabelText(/실집행일/), '2027-03-03')
    await user.click(within(dialog).getByRole('button', { name: '저장' }))
    expect(within(dialog).getByText('실집행일과 집행금액은 함께 입력하세요')).toBeInTheDocument()
    expect(body).toBeUndefined()

    await user.clear(within(dialog).getByLabelText(/실집행일/))
    await user.click(within(dialog).getByRole('button', { name: '저장' }))
    await vi.waitFor(() => expect(body).toMatchObject({
      name: '가상 장비 구매', payType: 'ADVANCE', plannedDate: '2027-03-02', plannedAmount: 416000000, checkFlag: false,
    }))
    expect(body).not.toHaveProperty('executorType')
    await vi.waitFor(() => expect(location.search).toContain('payment=1'))
  })

  it('수정: 계획일을 바꾸면 사유 칸이 생기고 필수다', async () => {
    let body: Record<string, unknown> | undefined
    server.use(http.put('/api/v1/projects/1/payments/4', async ({ request }) => {
      body = await request.json() as Record<string, unknown>
      return HttpResponse.json({ paymentId: 4 })
    }))
    const user = userEvent.setup()
    renderBudget('?payment=4')
    const detail = await screen.findByRole('dialog', { name: '가상 데이터 라벨링 용역' })
    expect(within(detail).getByText('증빙 문서')).toBeInTheDocument()
    await user.click(within(detail).getByRole('button', { name: '수정' }))

    const form = screen.getByRole('dialog', { name: '집행 항목 수정' })
    expect(within(form).queryByLabelText(/변경 사유/)).not.toBeInTheDocument()
    const date = within(form).getByLabelText(/계획일/)
    await user.clear(date)
    await user.type(date, '2026-12-31')
    await user.click(within(form).getByRole('button', { name: '저장' }))
    expect(within(form).getByText('변경 사유를 입력하세요')).toBeInTheDocument()

    await user.type(within(form).getByLabelText(/변경 사유/), '가상 협력사 일정 지연')
    await user.click(within(form).getByRole('button', { name: '저장' }))
    await vi.waitFor(() => expect(body).toMatchObject({ plannedDate: '2026-12-31', reason: '가상 협력사 일정 지연' }))
  })

  it('일정 보기: 구분별 그룹과 건수, 기준 이벤트 라벨', async () => {
    renderBudget()
    expect(await screen.findByRole('button', { name: /선금\s*1/ })).toBeInTheDocument()
    expect(screen.getByLabelText('계획일 2026.10.31')).toBeInTheDocument()
    expect(screen.getByLabelText('실집행일 2026.04.28')).toBeInTheDocument()
    expect(screen.getByText('JV 설립', { selector: 'span' })).toBeInTheDocument()

    const user = userEvent.setup()
    await user.click(screen.getByRole('button', { name: '전체 접기' }))
    expect(screen.queryByLabelText('계획일 2026.10.31')).not.toBeInTheDocument()
  })

  describe('정부사업', () => {
    const asGov = () => server.use(http.get('/api/v1/projects/1', () => HttpResponse.json(govProjectHomeFixture)))

    it('사내 사업이면 정부사업 화면 안내가 없다', async () => {
      renderBudget()
      await screen.findByText('계획 총액')
      expect(screen.queryByRole('link', { name: '정부사업 화면' })).not.toBeInTheDocument()
    })

    it('정부사업이면 협약·비목은 정부사업 화면 링크로 안내한다', async () => {
      asGov()
      renderBudget()
      expect(await screen.findByRole('link', { name: '정부사업 화면' })).toHaveAttribute('href', '/projects/1/gov?tab=grant')
    })

    it('집행 항목 등록에 비목을 고를 수 있다', async () => {
      let body: Record<string, unknown> | undefined
      server.use(http.post('/api/v1/projects/1/payments', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({ paymentId: 1 }, { status: 201 })
      }))
      asGov()
      const user = userEvent.setup()
      renderBudget()
      await screen.findByRole('link', { name: '정부사업 화면' })
      await user.click(screen.getByRole('button', { name: '+ 새 집행 항목' }))
      const dialog = screen.getByRole('dialog', { name: '새 집행 항목' })
      await user.type(within(dialog).getByLabelText(/항목명/), '가상 시험 장비')
      await user.type(within(dialog).getByLabelText(/계획일/), '2027-01-05')
      await vi.waitFor(() => expect(within(dialog).getByRole('option', { name: '연구장비비' })).toBeInTheDocument())
      await user.selectOptions(within(dialog).getByLabelText('비목'), '연구장비비')
      await user.click(within(dialog).getByRole('button', { name: '저장' }))
      await vi.waitFor(() => expect(body).toMatchObject({ name: '가상 시험 장비', budgetLineId: 4 }))
    })
  })
})
