import { useSearchParams } from 'react-router-dom'
import { useMe } from '@/api/generated/me/me'
import { EvidenceTypesPanel } from '@/features/admin/EvidenceTypesPanel'
import { AccessRequestsTab, AdminProjectsTab } from '@/features/admin/PmoTabs'
import { AuditLogTab, EhrSyncTab, IntegrationTab, UsersTab } from '@/features/admin/SysAdminTabs'
import { TemplatesTab } from '@/features/admin/TemplatesTab'

const TABS = [
  { key: 'projects', label: '사업', role: 'PMO' },
  { key: 'templates', label: '사업 템플릿', role: 'PMO' },
  { key: 'evidence-types', label: '증빙 유형', role: 'PMO' },
  { key: 'access', label: '기밀 열람 요청', role: 'PMO' },
  { key: 'users', label: '사용자·역할', role: 'SYS_ADMIN' },
  { key: 'ehr', label: 'e-HR 동기화', role: 'SYS_ADMIN' },
  { key: 'audit', label: '감사 로그', role: 'SYS_ADMIN' },
  { key: 'integration', label: '연동', role: 'SYS_ADMIN' },
] as const

/**
 * 관리자 콘솔 (slice-admin.md §A). 전역 역할별로 탭이 다르다: PMO는 사업 관리, SYS_ADMIN은 시스템(사업 내용 없음).
 * 탭은 URL(?tab=)에 둔다. 권한은 서버가 다시 검사한다.
 */
export function AdminPage() {
  const { data: me, isLoading } = useMe()
  const [params, setParams] = useSearchParams()
  const roles = me?.roles ?? []
  const tabs = TABS.filter((t) => roles.includes(t.role))
  const current = tabs.find((t) => t.key === params.get('tab')) ?? tabs[0]

  return (
    <div className="flex flex-1 flex-col">
      <header className="border-b border-slate-200 bg-white px-8 py-5">
        <h1 className="text-lg font-semibold text-slate-900">관리자 콘솔</h1>
        <p className="mt-0.5 text-sm text-slate-500">
          {roles.includes('PMO') && roles.includes('SYS_ADMIN') ? 'PMO · 시스템 관리자'
            : roles.includes('PMO') ? '사업 총괄 관리(PMO)' : roles.includes('SYS_ADMIN') ? '시스템 관리 — 사업 내용은 보이지 않습니다' : ''}
        </p>
        {tabs.length > 0 && (
          <nav className="mt-4 flex gap-1" role="tablist">
            {tabs.map((t) => (
              <button key={t.key} type="button" role="tab" aria-selected={current?.key === t.key}
                onClick={() => setParams({ tab: t.key }, { replace: true })}
                className={`rounded-md px-3 py-1.5 text-sm ${current?.key === t.key ? 'bg-slate-900 text-white' : 'text-slate-600 hover:bg-slate-100'}`}>
                {t.label}
              </button>
            ))}
          </nav>
        )}
      </header>
      <main className="flex-1 p-8">
        {isLoading && <div className="h-32 animate-pulse rounded-lg bg-slate-100" />}
        {!isLoading && tabs.length === 0 && (
          <p className="rounded-lg border border-slate-200 bg-white p-6 text-sm text-slate-600">관리자 권한(PMO·시스템 관리자)이 없습니다.</p>
        )}
        {current?.key === 'projects' && <AdminProjectsTab />}
        {current?.key === 'templates' && <TemplatesTab />}
        {current?.key === 'evidence-types' && <EvidenceTypesPanel />}
        {current?.key === 'access' && <AccessRequestsTab />}
        {current?.key === 'users' && <UsersTab />}
        {current?.key === 'ehr' && <EhrSyncTab />}
        {current?.key === 'audit' && <AuditLogTab />}
        {current?.key === 'integration' && <IntegrationTab />}
      </main>
    </div>
  )
}
