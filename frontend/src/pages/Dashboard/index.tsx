import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { WeeklyReportModal } from '@/features/weekly/WeeklyReportModal'
import { useListProjects } from '@/api/generated/project'
import { ProjectCard } from './ProjectCard'
import { NewProjectModal } from './NewProjectModal'

export function Dashboard() {
  // 보관(종료) 사업은 기본으로 숨긴다. "보관 포함"은 URL에 둔다 (slice-admin.md A-2)
  const [params, setParams] = useSearchParams()
  const includeArchived = params.get('archived') === '1'
  const { data: projects, isLoading, isError } = useListProjects(includeArchived ? { includeArchived: true } : undefined)
  const toggleArchived = () => setParams((prev) => {
    const next = new URLSearchParams(prev)
    if (includeArchived) next.delete('archived')
    else next.set('archived', '1')
    return next
  }, { replace: true })
  const [modalOpen, setModalOpen] = useState(false)
  const [reportOpen, setReportOpen] = useState(false)

  return (
    <div className="flex flex-col flex-1">
      {/* 헤더 */}
      <header className="bg-white border-b border-slate-200 px-8 py-5">
        <div className="flex items-center justify-between">
          <div>
            <h1 className="text-lg font-semibold text-slate-900">포트폴리오 대시보드</h1>
            <p className="text-sm text-slate-500 mt-0.5">전체 사업 현황을 한눈에 확인합니다</p>
          </div>
          <div className="flex items-center gap-4">
            {!isLoading && !isError && projects && (
              <div className="flex items-center gap-4 text-sm text-slate-500">
                <span>전체 <strong className="text-slate-800">{projects.length}</strong>건</span>
                <span>
                  주의/위험{' '}
                  <strong className="text-orange-600">
                    {projects.filter((p) => p.statusSignal?.status !== 'NORMAL').length}
                  </strong>
                  건
                </span>
                {(() => {
                  const due = projects.filter((p) => p.nextObligation && (p.nextObligation.dDay ?? 0) >= -14).length
                  return due > 0 ? (
                    <span>
                      의무 기한 14일 이내·초과 <strong className="text-red-600">{due}</strong>건
                    </span>
                  ) : null
                })()}
              </div>
            )}
            <label className="flex items-center gap-1.5 text-sm text-slate-600">
              <input type="checkbox" checked={includeArchived} onChange={toggleArchived} />
              보관 포함
            </label>
            <button
              type="button"
              onClick={() => setReportOpen(true)}
              className="rounded-md border border-slate-300 px-3.5 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50"
            >
              주간 보고서
            </button>
            <button
              onClick={() => setModalOpen(true)}
              className="flex items-center gap-1.5 rounded-md bg-blue-600 px-3.5 py-2 text-sm font-medium text-white hover:bg-blue-700"
            >
              <svg width="14" height="14" viewBox="0 0 14 14" fill="none" aria-hidden="true">
                <path d="M7 1v12M1 7h12" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
              </svg>
              새 프로젝트 등록
            </button>
          </div>
        </div>
      </header>

      {modalOpen && <NewProjectModal onClose={() => setModalOpen(false)} />}
      {reportOpen && <WeeklyReportModal onClose={() => setReportOpen(false)} />}

      {/* 본문 */}
      <main className="flex-1 p-8">
        {isLoading && (
          <div className="grid gap-5 sm:grid-cols-2 xl:grid-cols-3">
            {[1, 2, 3].map((i) => (
              <div key={i} className="h-52 animate-pulse rounded-xl bg-slate-200" />
            ))}
          </div>
        )}

        {isError && (
          <div className="rounded-xl border border-red-200 bg-red-50 p-5 text-sm text-red-700">
            사업 목록을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.
          </div>
        )}

        {!isLoading && !isError && (!projects || projects.length === 0) && (
          <div className="flex flex-col items-center justify-center py-24 text-slate-400">
            <svg width="48" height="48" fill="none" viewBox="0 0 24 24" stroke="currentColor" strokeWidth={1}>
              <path strokeLinecap="round" strokeLinejoin="round" d="M20 13V6a2 2 0 00-2-2H6a2 2 0 00-2 2v7m16 0v5a2 2 0 01-2 2H6a2 2 0 01-2-2v-5m16 0h-2.586a1 1 0 00-.707.293l-2.414 2.414a1 1 0 01-.707.293h-3.172a1 1 0 01-.707-.293l-2.414-2.414A1 1 0 006.586 13H4" />
            </svg>
            <p className="mt-3 font-medium">등록된 사업이 없습니다</p>
          </div>
        )}

        {!isLoading && !isError && projects && projects.length > 0 && (
          <div className="grid gap-5 sm:grid-cols-2 xl:grid-cols-3">
            {projects.map((project) => (
              <ProjectCard key={project.projectId} project={project} />
            ))}
          </div>
        )}
      </main>
    </div>
  )
}
