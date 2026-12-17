import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { renderProjectPage } from '@/test/renderPage'
import { waDraftFixture, waStatusPm } from '@/test/handlers/waHandlers'
import { BudgetPage } from '@/pages/Budget'

const GW = 'https://gw.example.internal/fake/budget-draft'
const renderCardTab = () => renderProjectPage('/projects/:projectId/budget', <BudgetPage />, '/projects/1/budget?tab=card')

const sendInfo = (url: string | null) => ({
  draft: { ...waDraftFixture, status: 'PENDING', sentVia: undefined },
  html: '<p>가상 본문</p>', empNo: 'FAKE-0001', originId: '2897', url,
})

/** 미리보기·예약 핸들러. 보낸 값을 기록한다 */
function draftHandlers(log: { create?: unknown; sent?: unknown }, url: string | null) {
  return [
    http.get('/api/v1/projects/1/wa/status', () => HttpResponse.json({ ...waStatusPm, draftUrl: url })),
    http.post('/api/v1/projects/1/wa/drafts/preview', () => HttpResponse.json({
      html: '<p>가상 본문</p>', previewHash: 'a'.repeat(64), txnCount: 1, warnings: ['협약 과제번호가 비어 있습니다.'],
    })),
    http.post('/api/v1/projects/1/wa/drafts', async ({ request }) => {
      log.create = await request.json()
      return HttpResponse.json(sendInfo(url), { status: 201 })
    }),
    http.post('/api/v1/projects/1/wa/drafts/5/sent', async ({ request }) => {
      log.sent = await request.json()
      return HttpResponse.json({ ...waDraftFixture })
    }),
  ]
}

describe('법인카드 증적 기안 (WA-c1, 결정 C-26~C-30)', () => {
  it('결재완료·입력이 끝난 거래만 고를 수 있고, 미리보기 → 기안 → 브라우저가 그룹웨어로 보낸 뒤 API로 기록한다', async () => {
    const log: { create?: unknown; sent?: unknown; gw?: unknown } = {}
    server.use(...draftHandlers(log, GW), http.post(GW, async ({ request }) => {
      log.gw = await request.json()
      return HttpResponse.json({ success: true })
    }))
    const user = userEvent.setup()
    renderCardTab()
    const blocked = await screen.findByRole('checkbox', { name: '가상 연구소모품몰 기안 선택' })
    expect(blocked).toBeDisabled()
    expect(blocked).toHaveAttribute('title', '이 사업에 연결된 거래만 기안할 수 있습니다.')
    expect(screen.getByRole('button', { name: '증적 기안' })).toBeDisabled()
    await user.click(screen.getByRole('checkbox', { name: '가상 부품상 기안 선택' }))
    await user.click(screen.getByRole('button', { name: '증적 기안 (1건)' }))

    const dialog = await screen.findByRole('dialog')
    expect(await within(dialog).findByText('협약 과제번호가 비어 있습니다.')).toBeInTheDocument()
    expect(within(dialog).getByTitle('기안 본문 미리보기')).toHaveAttribute('sandbox', '')
    await user.click(within(dialog).getByRole('button', { name: '기안하기' }))
    expect(await within(dialog).findByText(/그룹웨어에 기안을 올렸습니다/)).toBeInTheDocument()
    expect(log.create).toEqual({ txnIds: [6], previewHash: 'a'.repeat(64) })
    expect(log.gw).toEqual({ empNo: 'FAKE-0001', originId: 2897, html: '<p>가상 본문</p>' })
    expect(log.sent).toEqual({ via: 'API' })
  })

  it('그룹웨어 호출이 실패하면 HTML 복사·직접 기안(문서 번호)으로 넘어간다', async () => {
    const log: { create?: unknown; sent?: unknown } = {}
    server.use(...draftHandlers(log, GW), http.post(GW, () => HttpResponse.error()))
    const user = userEvent.setup()
    renderCardTab()
    await user.click(await screen.findByRole('checkbox', { name: '가상 부품상 기안 선택' }))
    await user.click(screen.getByRole('button', { name: '증적 기안 (1건)' }))
    const dialog = await screen.findByRole('dialog')
    await within(dialog).findByText('협약 과제번호가 비어 있습니다.')
    await user.click(within(dialog).getByRole('button', { name: '기안하기' }))
    expect(await within(dialog).findByText(/그룹웨어가 실행 중인지/)).toBeInTheDocument()
    expect(log.sent).toBeUndefined()
    expect(within(dialog).getByRole('button', { name: '본문 HTML 복사' })).toBeInTheDocument()
    await user.type(within(dialog).getByLabelText(/기안 문서 번호/), 'FAKE-GW-1')
    await user.click(within(dialog).getByRole('button', { name: '직접 기안했음' }))
    await vi.waitFor(() => expect(log.sent).toEqual({ via: 'MANUAL', docNo: 'FAKE-GW-1' }))
  })

  it('기안 주소가 없으면 바로 직접 기안 안내, 취소는 사유 필수', async () => {
    const log: { create?: unknown; sent?: unknown } = {}
    let cancelBody: unknown
    server.use(...draftHandlers(log, null), http.post('/api/v1/projects/1/wa/drafts/5/cancel', async ({ request }) => {
      cancelBody = await request.json()
      return HttpResponse.json({ ...waDraftFixture, status: 'CANCELED', canAct: false })
    }))
    const user = userEvent.setup()
    renderCardTab()
    await user.click(await screen.findByRole('checkbox', { name: '가상 부품상 기안 선택' }))
    await user.click(screen.getByRole('button', { name: '증적 기안 (1건)' }))
    const dialog = await screen.findByRole('dialog')
    await within(dialog).findByText('협약 과제번호가 비어 있습니다.')
    await user.click(within(dialog).getByRole('button', { name: '기안하기' }))
    expect(await within(dialog).findByText(/본문을 복사해 그룹웨어에서 직접 기안한 뒤/)).toBeInTheDocument()
    expect(within(dialog).queryByRole('button', { name: '그룹웨어로 다시 보내기' })).not.toBeInTheDocument()
    await user.click(within(dialog).getByRole('button', { name: '안 올라감 (취소)' }))
    await user.click(within(dialog).getByRole('button', { name: '기안 취소' }))
    expect(within(dialog).getByText('사유를 입력하세요')).toBeInTheDocument()
    await user.type(within(dialog).getByLabelText(/취소 사유/), '가상 미반영')
    await user.click(within(dialog).getByRole('button', { name: '기안 취소' }))
    await vi.waitFor(() => expect(cancelBody).toEqual({ reason: '가상 미반영' }))
  })

  it('기안 목록: 올라간 기안은 결재완료·반려(사유 필수)·문서 번호를 표시한다', async () => {
    let decision: unknown
    server.use(
      http.get('/api/v1/projects/1/wa/status', () => HttpResponse.json(waStatusPm)),
      http.get('/api/v1/projects/1/wa/drafts', () => HttpResponse.json([waDraftFixture])),
      http.post('/api/v1/projects/1/wa/drafts/5/decision', async ({ request }) => {
        decision = await request.json()
        return HttpResponse.json({ ...waDraftFixture, status: 'REJECTED', canAct: false })
      }),
    )
    const user = userEvent.setup()
    renderCardTab()
    expect(await screen.findByText('증적 기안됨')).toBeInTheDocument()
    expect(screen.getByText(/2026\.12\.10 가상 부품상/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '문서 번호' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '반려' }))
    const dialog = await screen.findByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: '반려' }))
    expect(within(dialog).getByText('사유를 입력하세요')).toBeInTheDocument()
    expect(decision).toBeUndefined()
    await user.type(within(dialog).getByLabelText(/반려 사유/), '가상 증빙 보완')
    await user.click(within(dialog).getByRole('button', { name: '반려' }))
    await vi.waitFor(() => expect(decision).toEqual({ decision: 'REJECTED', reason: '가상 증빙 보완' }))
  })
})
