import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { membersFixture } from '@/test/handlers/memberHandlers'
import { commentsFixture } from '@/test/handlers/collabHandlers'
import { CommentThread } from './CommentThread'

function renderThread(meUserId = 1) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <CommentThread projectId={1} targetType="TASK" targetId={8} members={membersFixture.filter((m) => m.active)} meUserId={meUserId} />
    </QueryClientProvider>,
  )
}

describe('CommentThread', () => {
  it('@ 입력 시 참여자 자동 완성, 고르면 본문에 계정이 들어가고 등록된다', async () => {
    let body: unknown
    server.use(http.post('/api/v1/projects/1/comments', async ({ request }) => {
      body = await request.json()
      return HttpResponse.json({ comment: commentsFixture[0], unreachableMentions: [] }, { status: 201 })
    }))
    const user = userEvent.setup()
    renderThread()
    const box = screen.getByLabelText('댓글 쓰기')
    await user.type(box, '확인 부탁 @par')
    await user.click(within(screen.getByRole('listbox', { name: '멘션 후보' })).getByRole('option', { name: /박태현/ }))
    expect(box).toHaveValue('확인 부탁 @parkth ')
    await user.click(screen.getByRole('button', { name: '댓글 달기' }))
    await vi.waitFor(() => expect(body).toEqual({ targetType: 'TASK', targetId: 8, body: '확인 부탁 @parkth' }))
  })

  it('볼 수 없는 사람을 멘션하면 알림을 보내지 않았다고 안내', async () => {
    server.use(http.post('/api/v1/projects/1/comments', () =>
      HttpResponse.json({ comment: commentsFixture[0], unreachableMentions: ['jungha'] }, { status: 201 })))
    const user = userEvent.setup()
    renderThread()
    await user.type(screen.getByLabelText('댓글 쓰기'), '@jungha 확인')
    await user.click(screen.getByRole('button', { name: '댓글 달기' }))
    expect(await screen.findByRole('status')).toHaveTextContent('@jungha님은 이 사업을 볼 수 없거나')
  })

  it('본인 댓글에만 수정·삭제가 보인다', async () => {
    renderThread(3)
    expect(await screen.findByText('@parkth')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '댓글 수정' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '답글 달기' })).toBeInTheDocument()
  })

  it('본인 댓글이면 수정·삭제가 보이고, 삭제하면 DELETE를 보낸다', async () => {
    const deleted: string[] = []
    server.use(http.delete('/api/v1/projects/1/comments/:id', ({ params }) => {
      deleted.push(String(params.id))
      return new HttpResponse(null, { status: 204 })
    }))
    const user = userEvent.setup()
    renderThread(1)
    await user.click(await screen.findByRole('button', { name: '댓글 삭제' }))
    await vi.waitFor(() => expect(deleted).toEqual(['1']))
  })
})
