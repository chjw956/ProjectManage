import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { location, renderProjectPage } from '@/test/renderPage'
import { DecisionsPage } from './index'

const renderDecisions = (q = '') =>
  renderProjectPage('/projects/:projectId/decisions', <DecisionsPage />, `/projects/1/decisions${q}`)

describe('DecisionsPage', () => {
  it('최신순 목록, 상태·이유·이전 결정, "유효만"은 URL', async () => {
    const user = userEvent.setup()
    renderDecisions()
    const items = await screen.findAllByRole('listitem')
    expect(within(items[0]).getByText('가상 솔루션 B로 변경')).toBeInTheDocument()
    expect(within(items[0]).getByText('유효')).toBeInTheDocument()
    expect(within(items[1]).getByText('변경됨')).toBeInTheDocument()

    await user.click(screen.getByLabelText('유효한 결정만'))
    expect(location.search).toContain('valid=1')
    await vi.waitFor(() => expect(screen.getAllByRole('listitem')).toHaveLength(1))
  })

  it('등록: 결정 내용·선택 이유 필수, 결정자 기본값은 나', async () => {
    let body: Record<string, unknown> | undefined
    server.use(http.post('/api/v1/projects/1/decisions', async ({ request }) => {
      body = await request.json() as Record<string, unknown>
      return HttpResponse.json({ decisionId: 9 }, { status: 201 })
    }))
    const user = userEvent.setup()
    renderDecisions()
    await user.click(await screen.findByRole('button', { name: '+ 결정 등록' }))
    const dialog = screen.getByRole('dialog', { name: '결정 등록' })
    await user.click(within(dialog).getByRole('button', { name: '등록' }))
    expect(within(dialog).getByText('선택 이유을(를) 입력하세요')).toBeInTheDocument()
    expect(body).toBeUndefined()

    await user.type(within(dialog).getByLabelText(/결정 내용/), '가상 2차 범위 한정')
    await user.type(within(dialog).getByLabelText(/선택 이유/), '일정 내 완료 가능')
    await user.click(within(dialog).getByRole('button', { name: '등록' }))
    await vi.waitFor(() => expect(body).toMatchObject({ content: '가상 2차 범위 한정', reason: '일정 내 완료 가능', deciderUserId: 1 }))
    await vi.waitFor(() => expect(location.search).toContain('decision=9'))
  })

  it('상세: 이전 결정 링크, 변경은 replacesDecisionId로 새 결정, 폐기는 사유 필수', async () => {
    const posts: Record<string, unknown>[] = []
    server.use(http.post('/api/v1/projects/1/decisions/2/discard', async ({ request }) => {
      posts.push(await request.json() as Record<string, unknown>)
      return HttpResponse.json({})
    }))
    const user = userEvent.setup()
    renderDecisions('?decision=2')
    const dialog = await screen.findByRole('dialog', { name: '가상 솔루션 B로 변경' })
    expect(within(dialog).getByText('응답 속도 기준 충족')).toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: /가상 솔루션 A 채택/ })).toBeInTheDocument()

    await user.click(within(dialog).getByRole('button', { name: '변경' }))
    expect(screen.getByRole('dialog', { name: '결정 변경' })).toBeInTheDocument()
    await user.click(within(screen.getByRole('dialog', { name: '결정 변경' })).getByRole('button', { name: '취소' }))

    await user.click(within(dialog).getByRole('button', { name: '폐기' }))
    await user.click(within(dialog).getAllByRole('button', { name: '폐기' }).at(-1)!)
    expect(within(dialog).getByText('사유를 입력하세요')).toBeInTheDocument()
    await user.type(within(dialog).getByLabelText(/폐기 사유/), '가상 정책 철회')
    await user.click(within(dialog).getAllByRole('button', { name: '폐기' }).at(-1)!)
    await vi.waitFor(() => expect(posts).toEqual([{ reason: '가상 정책 철회' }]))
  })

  it('PM이 아니면 등록·변경·폐기 버튼이 없다', async () => {
    server.use(http.get('/api/v1/me', () => HttpResponse.json({ userId: 3, username: 'parkth', roles: [] })))
    renderDecisions('?decision=2')
    const dialog = await screen.findByRole('dialog', { name: '가상 솔루션 B로 변경' })
    expect(within(dialog).queryByRole('button', { name: '변경' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ 결정 등록' })).not.toBeInTheDocument()
  })
})
