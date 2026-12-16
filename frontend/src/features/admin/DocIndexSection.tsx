import { useMutation } from '@tanstack/react-query'
import { estimate, useAdminStatus } from '@/api/generated/doc-qa/doc-qa'
import type { Estimate } from '@/api/generated/model'
import { EmptyState } from '@/components/EmptyState'
import { secondaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'

const INTENT_LABEL: Record<string, string> = {
  EVIDENCE_MISSING: '증빙 누락', EVIDENCE_UNCONFIRMED: '확인 대기', EVIDENCE_FIND: '증빙 파일 위치',
  OBLIGATION_NEXT: '다음 기한', BUDGET_LINE_STATUS: '비목 집행', PAYMENT_STATUS: '집행 항목', HELP: '도움말', FILE_SEARCH: '본문 검색',
}

function mb(bytes: number | undefined): string {
  return `${((bytes ?? 0) / (1024 * 1024)).toFixed(1)}MB`
}

/**
 * 증적 챗봇 문서 색인 현황 (SYS_ADMIN, slice-evidence-qa.md §G·§H, 결정 W-3).
 * 사업 ID와 건수만 보인다(사업 내용·파일명·질문 없음). 질문 통계는 서버 메모리라 재시작하면 0부터 (U-3).
 */
export function DocIndexSection() {
  const { data, isLoading, isError } = useAdminStatus({ query: { retry: false } })
  const est = useMutation({ mutationFn: () => estimate() })
  const q = data?.questions
  const byIntent = Object.entries(q?.byIntent ?? {}).sort((a, b) => b[1] - a[1])

  return (
    <section className="space-y-3 rounded-lg border border-slate-200 bg-white p-4" aria-label="문서 색인">
      <div className="flex items-center gap-2">
        <h2 className="text-sm font-semibold text-slate-900">문서 색인 (증적 챗봇)</h2>
        {data && (
          <span className={`rounded px-1.5 py-0.5 text-xs ${data.enabled ? 'bg-emerald-50 text-emerald-700' : 'bg-slate-100 text-slate-600'}`}>
            {data.enabled ? '켜짐' : '꺼짐'}
          </span>
        )}
      </div>
      {isLoading && <div className="h-16 animate-pulse rounded bg-slate-100" />}
      {isError && <p className="text-sm text-red-700">문서 색인 현황을 불러오지 못했습니다.</p>}
      {data && (
        <>
          <p className="text-sm text-slate-700">대기 {data.queueLength ?? 0}건 · 실패 {data.failedTotal ?? 0}건</p>
          {(data.projects ?? []).length === 0 ? (
            <EmptyState message="색인된 사업이 없습니다." />
          ) : (
            <table className="w-full text-sm">
              <thead className="text-left text-xs text-slate-500">
                <tr><th className="py-1">사업 ID</th><th>색인</th><th>대기</th><th>실패</th><th>건너뜀</th><th>문단</th></tr>
              </thead>
              <tbody>
                {data.projects!.map((p) => (
                  <tr key={p.projectId} className="border-t border-slate-100">
                    <td className="py-1">#{p.projectId}</td><td>{p.indexed}</td><td>{p.pending}</td>
                    <td className={p.failed ? 'text-red-700' : ''}>{p.failed}</td><td>{p.skipped}</td><td>{p.chunks}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
          <div className="text-sm text-slate-700" aria-label="질문 통계">
            <p>
              질문 {q?.total ?? 0}건 (규칙으로 해석 못 해 본문 검색 {q?.unrecognized ?? 0}건)
              {q?.since && <span className="ml-1 text-xs text-slate-400">{q.since.replace('T', ' ').slice(0, 16)}부터, 서버를 다시 켜면 0부터</span>}
            </p>
            {byIntent.length > 0 && (
              <p className="mt-1 text-xs text-slate-500">{byIntent.map(([k, v]) => `${INTENT_LABEL[k] ?? k} ${v}`).join(' · ')}</p>
            )}
          </div>
        </>
      )}
      <div className="space-y-2 border-t border-slate-100 pt-3">
        <div className="flex items-center gap-2">
          <button type="button" disabled={est.isPending} onClick={() => est.mutate()} className={secondaryButtonClass}>
            {est.isPending ? '세는 중…' : '첫 색인 미리보기'}
          </button>
          <span className="text-xs text-slate-500">폴더의 파일 수·형식·크기만 셉니다. 본문을 읽지 않고 파일명도 보이지 않습니다.</span>
        </div>
        {est.isError && <p className="text-sm text-red-700">{toErrorMessage(est.error, '미리보기를 하지 못했습니다.')}</p>}
        {est.data && <EstimateView e={est.data} />}
      </div>
    </section>
  )
}

function EstimateView({ e }: { e: Estimate }) {
  const ext = Object.entries(e.byExtension ?? {}).sort((a, b) => b[1] - a[1])
  return (
    <div className="rounded-md bg-slate-50 p-3 text-sm" aria-label="미리보기 결과">
      <p>사업 {(e.projects ?? []).length}개 · 전체 {mb(e.totalBytes)} · 색인 대상 {mb(e.supportedBytes)}</p>
      {ext.length > 0 && <p className="mt-1 text-xs text-slate-500">{ext.map(([k, v]) => `${k} ${v}`).join(' · ')}</p>}
      <ul className="mt-2 space-y-0.5 text-xs text-slate-600">
        {(e.projects ?? []).map((p) => (
          <li key={p.projectId}>
            #{p.projectId}: 파일 {p.files} (지원 {p.supported}, 미지원 {p.unsupported}, 큰 파일 {p.tooLarge}, 상한 초과 {p.overLimit})
          </li>
        ))}
      </ul>
    </div>
  )
}
