import { useEffect, useRef, useState } from 'react'
import { isAxiosError } from 'axios'
import { fetchOnlyOfficeConfig } from './api'
import { getDocsApi, loadDocsApi, type DocEditorInstance } from './docsApi'
import type { NasFileInfo } from './types'

interface FileViewerProps {
  file: NasFileInfo
  /** 처음 열 때의 모드. 기본은 읽기, 새로 만든 파일은 편집으로 연다 */
  initialMode?: 'view' | 'edit'
  onClose: () => void
}

/** 파일 확장자가 PDF인지 여부 */
function isPdf(ext: string) {
  return ext.toLowerCase() === 'pdf'
}

/** OnlyOffice로 열 수 있는 확장자인지 여부 */
function isEditorSupported(ext: string) {
  const supported = ['xlsx', 'xls', 'docx', 'doc', 'pptx', 'ppt', 'odt', 'ods', 'odp', 'rtf', 'txt', 'csv', 'hwp', 'hwpx']
  return supported.includes(ext.toLowerCase())
}

/** 파일의 NAS 경로 + 복사 버튼 (원본 위치를 바로 찾을 수 있게) */
function LocalPath({ path }: { path: string }) {
  const [copied, setCopied] = useState(false)
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(path)
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    } catch {
      setCopied(false)
    }
  }
  return (
    <div className="flex items-center gap-1.5 min-w-0 text-xs text-slate-500">
      <span className="shrink-0">경로</span>
      <code data-testid="file-path" className="truncate font-mono text-slate-700 bg-white border border-slate-200 rounded px-1.5 py-0.5" title={path}>
        {path}
      </code>
      <button
        type="button"
        onClick={copy}
        className="shrink-0 rounded px-1.5 py-0.5 border border-slate-200 bg-white hover:bg-slate-100 text-slate-600"
      >
        {copied ? '복사됨' : '경로 복사'}
      </button>
    </div>
  )
}

export function FileViewer({ file, initialMode = 'view', onClose }: FileViewerProps) {
  const containerRef = useRef<HTMLDivElement>(null)
  const [mode, setMode] = useState<'view' | 'edit'>(initialMode)
  const [editDenied, setEditDenied] = useState(false)
  const [editorError, setEditorError] = useState<string | null>(null)
  // PDF와 미지원 파일은 초기부터 로딩 상태 없음
  const [loading, setLoading] = useState(
    () => !isPdf(file.extension) && isEditorSupported(file.extension),
  )

  // 미지원 확장자는 렌더 시점에 계산 (effect 외부)
  const unsupportedExt = !isPdf(file.extension) && !isEditorSupported(file.extension)
  const error = unsupportedExt ? `지원하지 않는 파일 형식입니다: .${file.extension}` : editorError
  // OnlyOffice로 여는 파일만 편집할 수 있다 (PDF는 읽기 전용)
  const canEdit = isEditorSupported(file.extension)

  useEffect(() => {
    if (isPdf(file.extension) || unsupportedExt) return

    let destroyed = false
    let editor: DocEditorInstance | null = null
    const container = containerRef.current

    const initEditor = async () => {
      try {
        const [config] = await Promise.all([fetchOnlyOfficeConfig(file.fileKey, mode), loadDocsApi()])
        if (destroyed) return

        const DocsAPI = getDocsApi()
        if (!DocsAPI) throw new Error('OnlyOffice API를 불러오지 못했습니다')
        if (!container) throw new Error('에디터 영역을 찾을 수 없습니다')

        // OnlyOffice가 placeholder를 iframe으로 바꾸므로, React가 관리하지 않는 자식 요소를 따로 만든다
        const placeholder = document.createElement('div')
        placeholder.id = `oo-editor-${file.fileKey}`
        container.replaceChildren(placeholder)

        editor = new DocsAPI.DocEditor(placeholder.id, {
          documentType: config.documentType,
          document: config.document,
          editorConfig: config.editorConfig,
          ...(config.token ? { token: config.token } : {}),
          width: '100%',
          height: '100%',
          events: {
            onError: (e: { data?: { errorCode?: number; errorDescription?: string } }) => {
              const d = e?.data
              setEditorError(`OnlyOffice 오류${d?.errorCode != null ? ` (${d.errorCode})` : ''}: ${d?.errorDescription ?? '문서를 열 수 없습니다'}`)
            },
          },
        })
        setLoading(false)
      } catch (e) {
        if (destroyed) return
        // 편집 권한이 없으면(403) 읽기 모드로 되돌리고 안내만 한다
        if (mode === 'edit' && isAxiosError(e) && e.response?.status === 403) {
          setEditDenied(true)
          setMode('view')
          return
        }
        setEditorError(e instanceof Error ? e.message : 'OnlyOffice 로드 중 오류가 발생했습니다')
        setLoading(false)
      }
    }

    initEditor()

    return () => {
      destroyed = true
      editor?.destroyEditor?.()
      container?.replaceChildren()
    }
  }, [file.fileKey, file.extension, mode, unsupportedExt])

  return (
    <div className="fixed inset-0 z-50 flex flex-col bg-white">
      {/* 헤더 */}
      <div className="flex items-center justify-between px-4 py-3 border-b border-slate-200 bg-slate-50">
        <div className="flex items-center gap-3 min-w-0">
          <span className="text-sm font-medium text-slate-800 shrink-0">{file.name}</span>
          <span
            data-testid="viewer-mode"
            className={`text-xs px-2 py-0.5 rounded shrink-0 ${
              mode === 'edit' ? 'bg-blue-100 text-blue-700' : 'bg-slate-200 text-slate-600'
            }`}
          >
            {mode === 'edit' ? '편집 중' : '읽기 전용'}
          </span>
          {file.path && <LocalPath path={file.path} />}
          {mode === 'view' && canEdit && !editDenied && (
            <button
              type="button"
              onClick={() => {
                setLoading(true)
                setEditorError(null)
                setMode('edit')
              }}
              className="shrink-0 text-xs font-medium px-3 py-1 rounded bg-blue-600 text-white hover:bg-blue-700 transition-colors"
            >
              편집하기
            </button>
          )}
          {editDenied && (
            <span role="status" className="shrink-0 text-xs text-orange-600">
              이 사업의 편집 권한이 없어 읽기 전용으로 열었습니다.
            </span>
          )}
        </div>
        <button
          onClick={onClose}
          className="text-slate-500 hover:text-slate-700 p-1 rounded hover:bg-slate-200 transition-colors"
          aria-label="닫기"
        >
          <svg width="20" height="20" viewBox="0 0 20 20" fill="currentColor">
            <path d="M6 6l8 8M14 6l-8 8" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" fill="none" />
          </svg>
        </button>
      </div>

      {/* 뷰어 본문 */}
      <div className="flex-1 overflow-hidden">
        {loading && (
          <div className="flex items-center justify-center h-full text-slate-400">
            <div className="text-center">
              <div className="w-8 h-8 border-2 border-blue-500 border-t-transparent rounded-full animate-spin mx-auto mb-3" />
              <p className="text-sm">파일을 불러오는 중...</p>
            </div>
          </div>
        )}

        {error && (
          <div className="flex items-center justify-center h-full">
            <div className="text-center text-red-600">
              <p className="text-sm font-medium">파일을 열 수 없습니다</p>
              <p className="text-xs mt-1 text-red-400">{error}</p>
            </div>
          </div>
        )}

        {!error && isPdf(file.extension) && (
          <iframe
            src={`/api/files/stream?key=${file.fileKey}`}
            title={file.name}
            className="w-full h-full border-none"
          />
        )}

        {!error && isEditorSupported(file.extension) && (
          <div
            data-testid="oo-editor"
            ref={containerRef}
            className="w-full h-full"
            style={{ visibility: loading ? 'hidden' : 'visible' }}
          />
        )}
      </div>
    </div>
  )
}
