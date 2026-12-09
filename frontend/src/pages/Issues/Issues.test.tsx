import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/test/setup'
import { location, renderProjectPage } from '@/test/renderPage'
import { IssuesPage } from './index'

const renderIssues = (q = '') => renderProjectPage('/projects/:projectId/issues', <IssuesPage />, `/projects/1/issues${q}`)

function capture(method: 'post' | 'put' | 'patch', path: string) {
  const calls: Record<string, unknown>[] = []
  server.use(http[method](path, async ({ request }) => {
    calls.push(await request.json() as Record<string, unknown>)
    return HttpResponse.json({ issueId: 99 }, { status: method === 'post' ? 201 : 200 })
  }))
  return calls
}

describe('IssuesPage', () => {
  it('해결 전 이슈 표: 등급·상태·기한 초과, 필터는 URL', async () => {
    const user = userEvent.setup()
    renderIssues()
    const row = (await screen.findByRole('button', { name: '가상 보안 요건 추가 대응' })).closest('tr')!
    expect(within(row).getByText('상')).toBeInTheDocument()
    expect(within(row).getByText('(기한 초과)')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '해결됨' }))
    expect(await screen.findByRole('button', { name: '가상 서버 사양 부족' })).toBeInTheDocument()
    expect(location.search).toContain('status=closed')
  })

  it('등록: 이슈명 없으면 막고, 담당자는 사용자 ID로 보낸다', async () => {
    const calls = capture('post', '/api/v1/projects/1/issues')
    const user = userEvent.setup()
    renderIssues()
    await user.click(await screen.findByRole('button', { name: '+ 이슈 등록' }))
    const dialog = screen.getByRole('dialog', { name: '이슈 등록' })
    await user.click(within(dialog).getByRole('button', { name: '등록' }))
    expect(within(dialog).getByText('이슈명을 입력하세요')).toBeInTheDocument()

    await user.type(within(dialog).getByLabelText(/이슈명/), '가상 장비 반입 지연')
    await user.selectOptions(within(dialog).getByLabelText('등급'), 'HIGH')
    await user.selectOptions(within(dialog).getByLabelText('담당자'), '3')
    await user.click(within(dialog).getByRole('button', { name: '등록' }))
    await vi.waitFor(() => expect(calls).toHaveLength(1))
    expect(calls[0]).toEqual({ title: '가상 장비 반입 지연', grade: 'HIGH', assigneeUserId: 3 })
  })

  it('해결은 해결 내용이 있어야 보낸다', async () => {
    const calls = capture('patch', '/api/v1/projects/1/issues/1/status')
    const user = userEvent.setup()
    renderIssues('?issue=1')
    const dialog = await screen.findByRole('dialog', { name: '가상 보안 요건 추가 대응' })
    await user.click(await within(dialog).findByRole('button', { name: '해결' }))
    await user.click(within(dialog).getByRole('button', { name: '해결로 저장' }))
    expect(within(dialog).getByText('해결 내용을 입력하세요')).toBeInTheDocument()
    expect(calls).toHaveLength(0)

    await user.type(within(dialog).getByLabelText(/해결 내용/), '가상 방침 반영 완료')
    await user.click(within(dialog).getByRole('button', { name: '해결로 저장' }))
    await vi.waitFor(() => expect(calls).toEqual([{ status: 'CLOSED', resolution: '가상 방침 반영 완료' }]))
  })

  it('해결된 이슈는 해결 내용을 보여 주고, 다시 열 때 사유를 받는다', async () => {
    const calls = capture('patch', '/api/v1/projects/1/issues/3/status')
    const user = userEvent.setup()
    renderIssues('?status=closed&issue=3')
    const dialog = await screen.findByRole('dialog', { name: '가상 서버 사양 부족' })
    expect(await within(dialog).findByText('가상 메모리 증설 완료')).toBeInTheDocument()
    await user.click(within(dialog).getByRole('button', { name: '다시 열기' }))
    await user.type(within(dialog).getByLabelText(/다시 여는 사유/), '재발')
    await user.click(within(dialog).getAllByRole('button', { name: '다시 열기' }).at(-1)!)
    await vi.waitFor(() => expect(calls).toEqual([{ status: 'IN_PROGRESS', reason: '재발' }]))
  })

  it('수정: 기존 담당자를 바꾸면 사유 칸이 생기고 필수', async () => {
    const calls = capture('put', '/api/v1/projects/1/issues/3')
    const user = userEvent.setup()
    renderIssues('?status=closed&issue=3')
    const detail = await screen.findByRole('dialog', { name: '가상 서버 사양 부족' })
    await user.click(await within(detail).findByRole('button', { name: '수정' }))
    const form = screen.getByRole('dialog', { name: '이슈 수정' })
    await user.selectOptions(within(form).getByLabelText('담당자'), '1')
    await user.click(within(form).getByRole('button', { name: '저장' }))
    expect(within(form).getByText('담당 변경 사유를 입력하세요')).toBeInTheDocument()
    await user.type(within(form).getByLabelText(/담당 변경 사유/), '업무 재분배')
    await user.click(within(form).getByRole('button', { name: '저장' }))
    await vi.waitFor(() => expect(calls).toHaveLength(1))
    expect(calls[0]).toMatchObject({ assigneeUserId: 1, reason: '업무 재분배' })
  })

  it('쓰기 권한이 없으면 등록 버튼이 없다', async () => {
    server.use(http.get('/api/v1/me', () => HttpResponse.json({ userId: 99, username: 'head', roles: [] })))
    renderIssues()
    expect(await screen.findByRole('button', { name: '가상 보안 요건 추가 대응' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ 이슈 등록' })).not.toBeInTheDocument()
  })
})
