import { useState } from 'react'
import { useFiles } from '@/api/generated/doc-qa/doc-qa'
import { EmptyState } from '@/components/EmptyState'
import { Modal } from '@/components/Modal'

const SKIP_REASON: Record<string, string> = {
  UNSUPPORTED: '지원하지 않는 형식',
  TOO_LARGE: '크기 상한 초과',
  NO_TEXT: '본문 없음 (스캔 PDF·빈 문서)',
  FILE_LIMIT: '사업당 파일 수 상한 초과',
}

/** 색인되지 않은 파일과 이유 (활성 PM, docs/api.md "증적 챗봇") */
export function ProblemFilesModal({ projectId, onClose }: { projectId: number; onClose: () => void }) {
  const [status, setStatus] = useState<'FAILED' | 'SKIPPED'>('FAILED')
  const { data, isLoading, isError } = useFiles(projectId, { status }, { query: { retry: false } })
  const tab = (on: boolean) => `rounded-md px-3 py-1 text-xs ${on ? 'bg-white font-semibold text-blue-700 shadow-sm' : 'text-slate-600'}`
  return (
    <Modal title="색인되지 않은 파일" onClose={onClose} widthClass="max-w-2xl">
      <div className="mb-3 inline-flex rounded-lg bg-slate-100 p-1" role="tablist">
        <button type="button" role="tab" aria-selected={status === 'FAILED'} onClick={() => setStatus('FAILED')} className={tab(status === 'FAILED')}>실패</button>
        <button type="button" role="tab" aria-selected={status === 'SKIPPED'} onClick={() => setStatus('SKIPPED')} className={tab(status === 'SKIPPED')}>건너뜀</button>
      </div>
      {isLoading && <div className="h-16 animate-pulse rounded bg-slate-100" />}
      {isError && <p className="text-sm text-red-600">목록을 불러오지 못했습니다.</p>}
      {data && data.length === 0 && <EmptyState message={status === 'FAILED' ? '실패한 파일이 없습니다.' : '건너뛴 파일이 없습니다.'} />}
      {data && data.length > 0 && (
        <ul className="max-h-96 divide-y divide-slate-100 overflow-y-auto text-sm">
          {data.map((f) => (
            <li key={f.fileId} className="py-2">
              <p className="font-medium text-slate-800">{f.fileName}</p>
              <p className="break-all text-xs text-slate-400">{f.path}</p>
              <p className="text-xs text-slate-600">
                {f.skipReason ? SKIP_REASON[f.skipReason] ?? f.skipReason : null}
                {f.error && <span className="ml-1 text-red-600">{f.error}</span>}
              </p>
            </li>
          ))}
        </ul>
      )}
    </Modal>
  )
}
