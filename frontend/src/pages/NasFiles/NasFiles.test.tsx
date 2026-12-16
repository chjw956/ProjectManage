import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, fireEvent } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { HttpResponse, http } from 'msw'
import { server } from '@/test/setup'
import { docqaStatusOn } from '@/test/handlers/docqaHandlers'
import { NasFilesPage } from './index'

function renderNasFiles(projectId = '1') {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  })
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[`/projects/${projectId}/files`]}>
        <Routes>
          <Route path="/projects/:projectId/files" element={<NasFilesPage />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('NasFiles', () => {
  it('폴더 목록이 표시된다', async () => {
    renderNasFiles()
    await waitFor(() => {
      expect(screen.getByText('계약 증적')).toBeInTheDocument()
      expect(screen.getByText('중간보고 자료')).toBeInTheDocument()
    })
  })

  it('폴더 클릭 시 해당 폴더의 파일 목록이 표시된다', async () => {
    renderNasFiles()
    await waitFor(() => {
      expect(screen.getByText('계약 증적')).toBeInTheDocument()
    })

    fireEvent.click(screen.getByText('계약 증적'))

    await waitFor(() => {
      expect(screen.getByText('계약서_v3.xlsx')).toBeInTheDocument()
      expect(screen.getByText('계약_최종.pdf')).toBeInTheDocument()
      expect(screen.getByText('검토의견서.hwp')).toBeInTheDocument()
    })
  })

  it('파일 목록에 보기·편집 버튼 대신 파일 이름 버튼만 있다', async () => {
    renderNasFiles()
    await waitFor(() => expect(screen.getByText('계약 증적')).toBeInTheDocument())
    fireEvent.click(screen.getByText('계약 증적'))
    await waitFor(() => expect(screen.getByText('계약서_v3.xlsx')).toBeInTheDocument())

    const xlsxRow = screen.getByText('계약서_v3.xlsx').closest('tr')!
    const labels = Array.from(xlsxRow.querySelectorAll('button')).map((b) => b.textContent?.trim())
    expect(labels).toEqual(['계약서_v3.xlsx'])
  })

  it('PDF 파일 이름 클릭 시 iframe이 렌더링된다', async () => {
    renderNasFiles()
    await waitFor(() => expect(screen.getByText('계약 증적')).toBeInTheDocument())

    fireEvent.click(screen.getByText('계약 증적'))
    await waitFor(() => expect(screen.getByText('계약_최종.pdf')).toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: '계약_최종.pdf' }))

    await waitFor(() => {
      const iframe = document.querySelector('iframe')
      expect(iframe).toBeInTheDocument()
      expect(iframe?.src).toContain('uuid-pdf-002')
    })
  })

  it('Excel 파일 이름 클릭 시 읽기(view) 설정을 요청하고, "편집하기"를 누르면 edit을 요청한다', async () => {
    const modes: string[] = []
    server.use(
      http.get('/api/v1/onlyoffice/config', ({ request }) => {
        const mode = new URL(request.url).searchParams.get('mode') ?? ''
        modes.push(mode)
        return HttpResponse.json({
          documentType: 'cell',
          document: {
            fileType: 'xlsx',
            key: 'sess-xlsx',
            url: 'http://localhost:8080/api/files/stream?key=uuid-excel-001',
            title: '계약서_v3.xlsx',
          },
          editorConfig: {
            mode,
            callbackUrl: 'http://localhost:8080/api/v1/onlyoffice/callback?key=uuid-excel-001',
          },
        })
      }),
    )

    renderNasFiles()
    await waitFor(() => expect(screen.getByText('계약 증적')).toBeInTheDocument())
    fireEvent.click(screen.getByText('계약 증적'))
    await waitFor(() => expect(screen.getByText('계약서_v3.xlsx')).toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: '계약서_v3.xlsx' }))
    await waitFor(() => expect(modes).toContain('view'))

    fireEvent.click(await screen.findByRole('button', { name: '편집하기' }))
    await waitFor(() => expect(modes).toContain('edit'))
  })

  it('"새 파일 만들기" 클릭 시 모달이 열린다', async () => {
    renderNasFiles()
    await waitFor(() => expect(screen.getByText('계약 증적')).toBeInTheDocument())
    fireEvent.click(screen.getByText('계약 증적'))
    await waitFor(() => expect(screen.getByText('계약서_v3.xlsx')).toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: /새 파일 만들기/ }))

    await waitFor(() => {
      expect(screen.getByRole('dialog', { name: '새 파일 만들기' })).toBeInTheDocument()
    })
  })

  it('파일이 없는 폴더는 EmptyState를 표시한다', async () => {
    renderNasFiles()
    await waitFor(() => expect(screen.getByText('중간보고 자료')).toBeInTheDocument())

    // folderId=2는 빈 폴더 (nasHandlers 참조)
    fireEvent.click(screen.getByText('중간보고 자료'))

    await waitFor(() => {
      expect(screen.getByText('파일이 없습니다')).toBeInTheDocument()
    })
  })

  it('파일 목록 API 에러 시 에러 메시지를 표시한다', async () => {
    server.use(
      http.get('/api/v1/projects/:projectId/folders/:folderId/files', () =>
        HttpResponse.json({}, { status: 500 }),
      ),
    )

    renderNasFiles()
    await waitFor(() => expect(screen.getByText('계약 증적')).toBeInTheDocument())
    fireEvent.click(screen.getByText('계약 증적'))

    await waitFor(() => {
      expect(screen.getByText('파일 목록을 불러오지 못했습니다')).toBeInTheDocument()
    })
  })

  it('예산 자료 폴더: 배지는 모두에게, 표시 토글은 PM(canReindex)에게만. 사유와 함께 보낸다', async () => {
    const sent: unknown[] = []
    server.use(
      http.get('/api/v1/projects/:projectId/folders', () => HttpResponse.json([
        { folderId: 1, projectId: 1, label: '계약 증적', nasPath: '/mnt/nas/가상/계약', description: null, sortOrder: 1, amountSensitive: false },
        { folderId: 2, projectId: 1, label: '가상 정산 자료', nasPath: '/mnt/nas/가상/정산', description: null, sortOrder: 2, amountSensitive: true },
      ])),
      http.get('/api/v1/projects/:projectId/docqa/status', () => HttpResponse.json({ ...docqaStatusOn, canReindex: true })),
      http.patch('/api/v1/projects/1/folders/1/amount-sensitive', async ({ request }) => {
        sent.push(await request.json())
        return HttpResponse.json({ folderId: 1, projectId: 1, label: '계약 증적', nasPath: '/mnt/nas/가상/계약', amountSensitive: true })
      }),
    )
    const prompt = vi.spyOn(window, 'prompt').mockReturnValue('가상 정산 근거')
    renderNasFiles()
    const badge = await screen.findByText('예산 자료')
    expect(badge.closest('button')).toHaveTextContent('가상 정산 자료')
    expect(screen.getByRole('link', { name: '챗봇에 묻기' })).toHaveAttribute('href', '/projects/1/docqa')

    fireEvent.click(screen.getByText('계약 증적'))
    fireEvent.click(await screen.findByRole('button', { name: '예산 자료로 표시' }))
    await waitFor(() => expect(sent).toEqual([{ amountSensitive: true, reason: '가상 정산 근거' }]))
    expect(await screen.findByRole('button', { name: '예산 자료 표시 끄기' })).toBeInTheDocument()
    prompt.mockRestore()
  })

  it('PM이 아니거나 챗봇이 꺼져 있으면 토글·바로가기가 없다', async () => {
    renderNasFiles()
    fireEvent.click(await screen.findByText('계약 증적'))
    await screen.findByRole('button', { name: /새 파일 만들기/ })
    expect(screen.queryByRole('button', { name: '예산 자료로 표시' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: '챗봇에 묻기' })).not.toBeInTheDocument()
  })
})
