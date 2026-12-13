import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { location, renderProjectPage } from '@/test/renderPage'
import { grantFixture } from '@/test/handlers/budgetHandlers'
import { obligationListFixture } from '@/test/handlers/obligationHandlers'
import { evidenceOverviewFixture } from '@/test/handlers/evidenceHandlers'
import { GovPage } from './index'

const renderGov = (q = '') => renderProjectPage('/projects/:projectId/gov', <GovPage />, `/projects/1/gov${q}`)

describe('GovPage', () => {
  describe('의무 일정 탭', () => {
    it('목록은 서버 상태·D-day를 그대로 보여 주고, 기한 초과 건수를 센다', async () => {
      renderGov()
      const row = (await screen.findByRole('button', { name: '가상 중간 정산' })).closest('tr')!
      expect(within(row).getByText('기한 초과')).toBeInTheDocument()
      expect(within(row).getByText('D+8')).toBeInTheDocument()
      expect(within(screen.getByRole('button', { name: '가상 착수 보고' }).closest('tr')!).getByText('완료')).toBeInTheDocument()
      expect(screen.getByText(/기한 초과/, { selector: 'span.text-sm' })).toHaveTextContent('3건 · 기한 초과 1건')
    })

    it('캘린더 보기·달은 URL에 남고, 기한 날짜 칸에 일정이 보인다', async () => {
      const user = userEvent.setup()
      renderGov('?month=2026-12')
      await user.click(await screen.findByRole('button', { name: '캘린더' }))
      expect(location.search).toContain('view=calendar')
      expect(screen.getByRole('heading', { name: '2026년 12월' })).toBeInTheDocument()
      expect(within(screen.getByTestId('day-2026-12-23')).getByRole('button', { name: '가상 중간보고' })).toBeInTheDocument()
      await user.click(screen.getByRole('button', { name: '다음 달' }))
      expect(location.search).toContain('month=2027-01')
    })

    it('기한을 바꾸면 사유가 필수다', async () => {
      let body: Record<string, unknown> | undefined
      server.use(http.put('/api/v1/projects/1/obligations/3', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({})
      }))
      const user = userEvent.setup()
      renderGov('?obligation=3')
      const detail = await screen.findByRole('dialog', { name: '가상 중간보고' })
      await user.click(within(detail).getByRole('button', { name: '수정' }))
      const dialog = screen.getByRole('dialog', { name: '의무 일정 수정' })
      expect(within(dialog).queryByLabelText(/기한 변경 사유/)).not.toBeInTheDocument()
      const deadline = within(dialog).getByLabelText(/^기한/)
      await user.clear(deadline)
      await user.type(deadline, '2027-01-15')
      await user.click(within(dialog).getByRole('button', { name: '저장' }))
      expect(within(dialog).getByText('기한 변경 사유를 입력하세요')).toBeInTheDocument()
      await user.type(within(dialog).getByLabelText(/기한 변경 사유/), '가상 기한 연장 공문')
      await user.click(within(dialog).getByRole('button', { name: '저장' }))
      await vi.waitFor(() => expect(body).toMatchObject({ deadline: '2027-01-15', reason: '가상 기한 연장 공문' }))
    })

    it('완료 처리는 완료일·제출본 링크를 보낸다', async () => {
      let body: Record<string, unknown> | undefined
      server.use(http.post('/api/v1/projects/1/obligations/2/complete', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({})
      }))
      const user = userEvent.setup()
      renderGov('?obligation=2')
      const detail = await screen.findByRole('dialog', { name: '가상 중간 정산' })
      await user.click(within(detail).getByRole('button', { name: '완료 처리' }))
      const done = within(detail).getByLabelText('완료일')
      await user.clear(done)
      await user.type(done, '2026-12-10')
      await user.type(within(detail).getByLabelText('제출본 링크'), 'https://gw.example.internal/fake/2')
      await user.click(within(detail).getByRole('button', { name: '완료 처리' }))
      await vi.waitFor(() => expect(body).toEqual({ doneDate: '2026-12-10', submissionUrl: 'https://gw.example.internal/fake/2' }))
    })

    it('완료 취소는 사유가 필수다', async () => {
      let body: Record<string, unknown> | undefined
      server.use(http.post('/api/v1/projects/1/obligations/1/reopen', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({})
      }))
      const user = userEvent.setup()
      renderGov('?obligation=1')
      const detail = await screen.findByRole('dialog', { name: '가상 착수 보고' })
      await user.click(within(detail).getByRole('button', { name: '완료 취소' }))
      await user.click(within(detail).getByRole('button', { name: '완료 취소' }))
      expect(within(detail).getByText('완료 취소 사유를 입력하세요')).toBeInTheDocument()
      await user.type(within(detail).getByLabelText(/완료 취소 사유/), '가상 반려')
      await user.click(within(detail).getByRole('button', { name: '완료 취소' }))
      await vi.waitFor(() => expect(body).toEqual({ reason: '가상 반려' }))
    })

    it('PM이 아니면 등록·수정 버튼이 없고, 협약이 없으면 안내한다', async () => {
      server.use(http.get('/api/v1/projects/1/obligations', () => HttpResponse.json({ ...obligationListFixture, canEdit: false })))
      renderGov('?obligation=3')
      const detail = await screen.findByRole('dialog', { name: '가상 중간보고' })
      expect(within(detail).queryByRole('button', { name: '수정' })).not.toBeInTheDocument()
      expect(screen.queryByRole('button', { name: '+ 의무 일정' })).not.toBeInTheDocument()
    })

    it('협약이 없으면 협약 등록을 안내한다', async () => {
      server.use(http.get('/api/v1/projects/1/obligations', () => HttpResponse.json({ items: [], canEdit: true, hasGrant: false })))
      renderGov()
      expect(await screen.findByText(/협약을 먼저 등록하세요/)).toBeInTheDocument()
    })
  })

  describe('협약·비목 탭', () => {
    it('협약 카드·비목 표(초과 집행 음수 잔액)·합계 불일치 경고·미연결 건수', async () => {
      renderGov('?tab=grant')
      const section = (await screen.findByRole('heading', { name: '협약·비목' })).closest('section')!
      expect(within(section).getByText('FAKE-2026-R&D-00001')).toBeInTheDocument()
      expect(within(section).getByText('400백만원')).toBeInTheDocument()
      expect(within(section).getByRole('alert')).toHaveTextContent('비목 예산 합계(170백만원)가 총사업비(400백만원)와 다릅니다')
      expect(within(section).getByText(/비목에 연결되지 않은 집행 1건/)).toBeInTheDocument()
      const row = within(section).getByText('연구장비비').closest('tr')!
      expect(within(row).getByText('-50백만원')).toBeInTheDocument()
      expect(within(row).getByText('200%')).toBeInTheDocument()
    })

    it('비목 예산을 바꾸면 사유가 필수다', async () => {
      let body: Record<string, unknown> | undefined
      server.use(http.put('/api/v1/projects/1/grant/lines/3', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({ lineId: 3 })
      }))
      const user = userEvent.setup()
      renderGov('?tab=grant')
      const row = (await screen.findByText('외주용역비')).closest('tr')!
      await user.click(within(row).getByRole('button', { name: '수정' }))
      const dialog = screen.getByRole('dialog', { name: '비목 수정' })
      expect(within(dialog).queryByLabelText(/변경 사유/)).not.toBeInTheDocument()
      const budget = within(dialog).getByLabelText(/예산/)
      await user.clear(budget)
      await user.type(budget, '150000000')
      await user.click(within(dialog).getByRole('button', { name: '저장' }))
      expect(within(dialog).getByText('변경 사유를 입력하세요')).toBeInTheDocument()

      await user.type(within(dialog).getByLabelText(/변경 사유/), '가상 비목 간 전용')
      await user.click(within(dialog).getByRole('button', { name: '저장' }))
      await vi.waitFor(() => expect(body).toEqual({ name: '외주용역비', budget: 150000000, reason: '가상 비목 간 전용' }))
    })

    it('금액 권한이 없으면 금액은 "—", 집행률만. 수정 버튼 없음', async () => {
      server.use(http.get('/api/v1/projects/1/grant', () => HttpResponse.json({
        ...grantFixture, canEditGrant: false, canEditLines: false, amountVisible: false, mismatch: null,
        grant: { ...grantFixture.grant, govMillion: null, companyMillion: null, totalMillion: null },
      })))
      renderGov('?tab=grant')
      const section = (await screen.findByRole('heading', { name: '협약·비목' })).closest('section')!
      expect(within(section).queryByText('400백만원')).not.toBeInTheDocument()
      expect(within(section).getByText('200%')).toBeInTheDocument()
      expect(within(section).queryByRole('alert')).not.toBeInTheDocument()
      expect(within(section).queryByRole('button', { name: '협약 수정' })).not.toBeInTheDocument()
      expect(within(section).queryByRole('button', { name: '수정' })).not.toBeInTheDocument()
    })
  })


  describe('증빙 탭', () => {
    it('요약·비목별 누락은 서버 값, 누락 카드를 누르면 URL 필터로 누락만', async () => {
      const user = userEvent.setup()
      renderGov('?tab=evidence')
      expect(await screen.findByRole('region', { name: '비목별 누락' })).toHaveTextContent('가상 장비비 1')
      expect(screen.getByText('3 / 3건')).toBeInTheDocument()
      await user.click(screen.getByRole('button', { name: /누락/, pressed: false }))
      expect(location.search).toContain('ev=missing')
      expect(screen.getByText('1 / 3건')).toBeInTheDocument()
      expect(screen.getByRole('button', { name: '검수조서' })).toBeInTheDocument()
      expect(screen.getByRole('link', { name: '정산용 CSV 내려받기' })).toHaveAttribute('href', '/api/v1/projects/1/evidence/export')
    })

    it('금액 권한이 없으면 CSV 링크가 없다', async () => {
      server.use(http.get('/api/v1/projects/1/evidence', () => HttpResponse.json({ ...evidenceOverviewFixture, canExport: false })))
      renderGov('?tab=evidence')
      await screen.findByRole('region', { name: '비목별 누락' })
      expect(screen.queryByRole('link', { name: '정산용 CSV 내려받기' })).not.toBeInTheDocument()
    })

    it('확인완료 증빙의 확인 취소는 사유가 필수다', async () => {
      let body: Record<string, unknown> | undefined
      server.use(http.patch('/api/v1/projects/1/evidence/1/status', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({})
      }))
      const user = userEvent.setup()
      renderGov('?tab=evidence&evidence=1')
      const dialog = await screen.findByRole('dialog', { name: '세금계산서' })
      await user.click(within(dialog).getByRole('button', { name: '확인 취소' }))
      await user.click(within(dialog).getByRole('button', { name: '확인 취소' }))
      expect(within(dialog).getByText('확인 취소 사유를 입력하세요')).toBeInTheDocument()
      await user.type(within(dialog).getByLabelText(/확인 취소 사유/), '가상 금액 불일치')
      await user.click(within(dialog).getByRole('button', { name: '확인 취소' }))
      await vi.waitFor(() => expect(body).toEqual({ status: 'SUBMITTED', reason: '가상 금액 불일치' }))
    })

    it('제출된 증빙은 확인완료를 사유 없이 보낸다', async () => {
      let body: Record<string, unknown> | undefined
      server.use(http.patch('/api/v1/projects/1/evidence/3/status', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({})
      }))
      const user = userEvent.setup()
      renderGov('?tab=evidence&evidence=3')
      const dialog = await screen.findByRole('dialog', { name: '결과보고서' })
      await user.click(within(dialog).getByRole('button', { name: '확인완료' }))
      await vi.waitFor(() => expect(body).toEqual({ status: 'CONFIRMED' }))
    })

    it('의무 일정 상세에 그 일정의 증빙 체크리스트가 보이고, PM은 유형을 추가한다', async () => {
      let body: Record<string, unknown> | undefined
      server.use(http.post('/api/v1/projects/1/evidence', async ({ request }) => {
        body = await request.json() as Record<string, unknown>
        return HttpResponse.json({}, { status: 201 })
      }))
      const user = userEvent.setup()
      renderGov('?obligation=2')
      const list = await screen.findByRole('region', { name: '증빙 체크리스트' })
      expect(await within(list).findByRole('button', { name: '결과보고서' })).toBeInTheDocument()
      await user.selectOptions(await within(list).findByLabelText('추가할 증빙 유형'), '계약서')
      await user.click(within(list).getByRole('button', { name: '+ 추가' }))
      await vi.waitFor(() => expect(body).toEqual({ targetType: 'OBLIGATION', targetId: 2, evidenceTypeId: 7 }))
    })
  })
})
