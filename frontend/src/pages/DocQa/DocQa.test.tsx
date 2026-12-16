import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import type { AskRequest, AskResponse, StatusResponse } from '@/api/generated/model'
import { projectHomeFixture } from '@/test/fixtures/projectHome'
import { docqaStatusOn } from '@/test/handlers/docqaHandlers'
import { server } from '@/test/setup'
import { renderProjectPage } from '@/test/renderPage'
import { DocQaPage } from './index'

const ruleAnswer: AskResponse = {
  intent: 'EVIDENCE_FIND',
  message: '가상 서버 도입 선금의 세금계산서는 제출되어 확인을 기다리고 있습니다. 연결된 파일 1개를 아래에 붙였습니다.',
  items: [
    { kind: 'EVIDENCE', refId: 31, label: '가상 서버 도입 선금 · 세금계산서', sub: '집행 항목 · 2026-11-26', status: 'SUBMITTED' },
    { kind: 'FILE', refId: 9, label: '가상 세금계산서', sub: 'https://gw.example.internal/fake/tax', url: 'https://gw.example.internal/fake/tax' },
  ],
  passages: [], choices: [],
  followUps: [{ label: '본문에서도 찾기', action: { intent: 'FILE_SEARCH', q: '선금 세금계산서 어디 있어?' } }],
  excludedSensitive: 0,
}

const searchAnswer: AskResponse = {
  intent: 'FILE_SEARCH',
  message: '파일 본문에서 관련 문단 1개를 찾았습니다. 판단은 원본을 확인하세요.',
  items: [],
  passages: [{ fileName: '가상 검수조서.pdf', path: '/mnt/nas/가상/가상 검수조서.pdf', fileKey: 'k1', locator: 'p.2',
    text: '가상 장비 검수조서. 납품일은 2026-05-10', matches: [{ start: 6, length: 4 }, { start: 12, length: 3 }] }],
  choices: [], followUps: [], excludedSensitive: 2,
}

const bodies: AskRequest[] = []
function serve(opts: { status?: StatusResponse; answers?: (AskResponse | number)[]; secret?: boolean } = {}) {
  bodies.length = 0
  const answers = [...(opts.answers ?? [ruleAnswer])]
  let statusCalls = 0
  server.use(
    http.get('/api/v1/projects/:projectId', () => HttpResponse.json({
      ...projectHomeFixture, type: 'GOV', name: '가상 챗봇 과제', securityLevel: opts.secret ? 'SECRET' : 'NORMAL' })),
    http.get('/api/v1/projects/1/docqa/status', () => { statusCalls++; return HttpResponse.json(opts.status ?? docqaStatusOn) }),
    http.post('/api/v1/projects/1/docqa/ask', async ({ request }) => {
      bodies.push(await request.json() as AskRequest)
      const next = answers.length > 1 ? answers.shift()! : answers[0]
      return typeof next === 'number'
        ? HttpResponse.json({ reason: 'RATE_LIMIT' }, { status: next })
        : HttpResponse.json(next)
    }),
  )
  return { statusCalls: () => statusCalls }
}

const render = (q = '') => renderProjectPage('/projects/:projectId/docqa', <DocQaPage />, `/projects/1/docqa${q}`)

describe('DocQaPage', () => {
  it('추천 질문을 누르면 묻고, 규칙 응답 문장·목록 카드(화면 링크·파일 링크)·이어 묻기 버튼을 보여 준다', async () => {
    serve({ answers: [ruleAnswer, searchAnswer] })
    render()
    expect(await screen.findByRole('note')).toHaveTextContent('판단은 원본을 확인하세요')
    await userEvent.click(screen.getByRole('button', { name: '증빙 누락 보여줘' }))

    expect(await screen.findByText(ruleAnswer.message!)).toBeInTheDocument()
    expect(bodies[0]).toEqual({ question: '증빙 누락 보여줘' })
    expect(screen.getByRole('link', { name: '가상 서버 도입 선금 · 세금계산서' })).toHaveAttribute('href', '/projects/1/gov?tab=evidence')
    expect(screen.getByText('제출')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /가상 세금계산서/ })).toHaveAttribute('href', 'https://gw.example.internal/fake/tax')
    // 추천 질문은 첫 화면에만
    expect(screen.queryByRole('region', { name: '추천 질문' })).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: '본문에서도 찾기' }))
    await screen.findByText(searchAnswer.message!)
    expect(bodies[1]).toEqual({ question: '본문에서도 찾기', action: { intent: 'FILE_SEARCH', q: '선금 세금계산서 어디 있어?' } })
  })

  it('본문 검색: 일치 단어를 강조하고 원본 보기·위치·금액 제외 수를 보여 준다', async () => {
    serve({ answers: [searchAnswer] })
    render()
    await userEvent.type(await screen.findByRole('textbox', { name: '질문' }), '검수조서 납품일')
    await userEvent.click(screen.getByRole('button', { name: '묻기' }))
    const card = (await screen.findByText('가상 검수조서.pdf')).closest('article')!
    expect(within(card).getByText('p.2')).toBeInTheDocument()
    expect([...card.querySelectorAll('mark')].map((m) => m.textContent)).toEqual(['검수조서', '납품일'])
    expect(within(card).getByRole('button', { name: '원본 보기' })).toBeInTheDocument()
    expect(screen.getByText('금액 권한이 필요한 자료 2건은 제외했습니다.')).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: '질문' })).toHaveValue('')
  })

  it('되묻기 후보 버튼은 대상을 담은 행동을 그대로 보낸다', async () => {
    serve({ answers: [
      { intent: 'EVIDENCE_FIND', message: '어느 항목인가요?', items: [], passages: [], followUps: [], excludedSensitive: 0,
        choices: [{ label: '가상 클라우드 구축 선금', action: { intent: 'EVIDENCE_FIND', q: '선금 증빙', targetType: 'PAYMENT', targetId: 12 } }] },
      ruleAnswer,
    ] })
    render()
    await userEvent.type(await screen.findByRole('textbox', { name: '질문' }), '선금 증빙')
    await userEvent.click(screen.getByRole('button', { name: '묻기' }))
    await userEvent.click(await screen.findByRole('button', { name: '가상 클라우드 구축 선금' }))
    await waitFor(() => expect(bodies).toHaveLength(2))
    expect(bodies[1].action).toEqual({ intent: 'EVIDENCE_FIND', q: '선금 증빙', targetType: 'PAYMENT', targetId: 12 })
  })

  it('?q=는 입력 칸에 채우기만 하고 바로 보내지 않는다 (W-1)', async () => {
    serve()
    render('?q=%EC%A6%9D%EB%B9%99%20%EB%88%84%EB%9D%BD')
    expect(await screen.findByRole('textbox', { name: '질문' })).toHaveValue('증빙 누락')
    expect(bodies).toHaveLength(0)
  })

  it('분당 제한(429)은 대화 안에 안내한다', async () => {
    serve({ answers: [429] })
    render()
    await userEvent.type(await screen.findByRole('textbox', { name: '질문' }), '아무 질문')
    await userEvent.click(screen.getByRole('button', { name: '묻기' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('1분쯤 뒤에')
  })

  it('PM에게만 실패 목록·다시 색인. 색인 현황 한 줄', async () => {
    serve()
    render()
    const line = await screen.findByLabelText('색인 현황')
    expect(line).toHaveTextContent('색인 12 · 대기 1 · 실패 2 · 건너뜀 3')
    expect(within(line).getByRole('button', { name: '다시 색인' })).toBeInTheDocument()
    expect(within(line).getByRole('button', { name: '실패·건너뜀 목록' })).toBeInTheDocument()
  })

  it('PM이 아니면 버튼이 없고, 폴더가 없으면 증적 파일로 안내한다', async () => {
    serve({ status: { ...docqaStatusOn, canReindex: false, reasonDisabled: 'NO_FOLDER' } })
    render()
    const line = await screen.findByLabelText('색인 현황')
    expect(within(line).queryByRole('button', { name: '다시 색인' })).not.toBeInTheDocument()
    expect(within(line).getByRole('link', { name: '증적 파일' })).toHaveAttribute('href', '/projects/1/files')
  })

  it('꺼져 있으면 안내만, 기밀 사업은 현황 API도 부르지 않는다', async () => {
    serve({ status: { ...docqaStatusOn, enabled: false, reasonDisabled: 'OFF' } })
    const { unmount } = render()
    expect(await screen.findByText(/증적 챗봇이 꺼져 있습니다/)).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: '질문' })).not.toBeInTheDocument()
    unmount()

    const s = serve({ secret: true })
    render()
    expect(await screen.findByText(/기밀 사업은 증적 챗봇을 쓸 수 없습니다/)).toBeInTheDocument()
    expect(s.statusCalls()).toBe(0)
  })
})
