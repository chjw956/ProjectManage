import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { ReactQueryDevtools } from '@tanstack/react-query-devtools'
import { BrowserRouter, Link, Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { Dashboard } from '@/pages/Dashboard'
import { WbsPage } from '@/pages/Wbs'
import { ProjectHome } from '@/pages/ProjectHome'
import { NasFilesPage } from '@/pages/NasFiles'
import { MyWorkPage } from '@/pages/MyWork'
import { NotificationSettingsPage } from '@/pages/NotificationSettings'
import { MembersPage } from '@/pages/Members'
import { BoardPage } from '@/pages/Board'
import { IssuesPage } from '@/pages/Issues'
import { BudgetPage } from '@/pages/Budget'
import { DecisionsPage } from '@/pages/Decisions'
import { TimelinePage } from '@/pages/Timeline'
import { WeeklyPage } from '@/pages/Weekly'
import { GovPage } from '@/pages/Gov'
import { ObligationsPage } from '@/pages/Obligations'
import { AdminPage } from '@/pages/Admin'
import { BriefingPage } from '@/pages/Briefing'
import { DocQaPage } from '@/pages/DocQa'
import { useDocQaStatus } from '@/features/docqa/docqa'
import { LoginPage } from '@/pages/Login'
import { LogoutButton } from '@/features/auth/LogoutButton'
import { useGetHome } from '@/api/generated/project/project'
import { NotificationBell } from '@/features/notifications/NotificationBell'
import { useMe } from '@/api/generated/me/me'
import { affiliationText } from './lib/affiliation'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      staleTime: 30_000,
    },
  },
})

const ROLE_LABEL: Record<string, string> = { PMO: 'PMO', SYS_ADMIN: '시스템 관리자', FINANCE: '재무' }

function navClass(active: boolean) {
  return `flex items-center gap-3 px-3 py-2 rounded-lg text-sm transition-colors ${
    active ? 'bg-blue-600 text-white font-medium' : 'text-slate-300 hover:bg-slate-800 hover:text-white'
  }`
}

function MyWorkLink({ active }: { active: boolean }) {
  return (
    <Link to="/my" className={navClass(active)}>
      <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.4">
        <rect x="2.5" y="2.5" width="11" height="11" rx="2" />
        <path d="M5 8l2 2 4-4" strokeLinecap="round" strokeLinejoin="round" />
      </svg>
      내 업무
    </Link>
  )
}

function ObligationsLink({ active }: { active: boolean }) {
  return (
    <Link to="/obligations" className={navClass(active)}>
      <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
        <rect x="2" y="3" width="12" height="11" rx="1" /><path d="M2 6.5h12M5 1.5v3M11 1.5v3" strokeLinecap="round" />
        <circle cx="10.5" cy="10.5" r="1.3" fill="currentColor" stroke="none" />
      </svg>
      의무 일정
    </Link>
  )
}

function AdminLink({ active }: { active: boolean }) {
  const { data: me } = useMe()
  const roles = me?.roles ?? []
  if (!roles.includes('PMO') && !roles.includes('SYS_ADMIN')) return null
  return (
    <Link to="/admin" className={navClass(active)}>
      <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
        <circle cx="8" cy="8" r="2.2" />
        <path d="M8 1.5v2M8 12.5v2M1.5 8h2M12.5 8h2M3.4 3.4l1.4 1.4M11.2 11.2l1.4 1.4M3.4 12.6l1.4-1.4M11.2 4.8l1.4-1.4" strokeLinecap="round" />
      </svg>
      관리
    </Link>
  )
}

function Sidebar() {
  const { pathname } = useLocation()
  const isDashboard = pathname === '/dashboard' || pathname === '/'
  const isMyWork = pathname === '/my'
  const { data: me } = useMe()

  const projectMatch = pathname.match(/\/projects\/(\d+)\//)
  const projectId = projectMatch ? projectMatch[1] : null
  const isProjectContext = projectId !== null

  const isHome  = isProjectContext && pathname.includes('/home')
  const isWbs   = isProjectContext && pathname.includes('/wbs')
  const isFiles = isProjectContext && pathname.includes('/files')
  const isMembers = isProjectContext && pathname.includes('/members')
  const isBoard = isProjectContext && pathname.includes('/board')
  const isIssues = isProjectContext && pathname.includes('/issues')
  const isDecisions = isProjectContext && pathname.includes('/decisions')
  const isTimeline = isProjectContext && pathname.includes('/timeline')
  const isWeekly = isProjectContext && pathname.includes('/weekly')
  const isBudget = isProjectContext && pathname.includes('/budget')
  const isGov = isProjectContext && pathname.includes('/gov')
  const isObligations = pathname === '/obligations'
  const isAdmin = pathname === '/admin'
  const { data: home } = useGetHome(Number(projectId), { query: { enabled: isProjectContext, retry: false } })
  const isDocQa = isProjectContext && pathname.includes('/docqa')
  // 증적 챗봇 메뉴: 기밀 사업이거나 꺼져 있으면 숨긴다 (결정 U-6)
  const { data: docqa } = useDocQaStatus(Number(projectId), {
    secret: home?.securityLevel === 'SECRET', enabled: isProjectContext && !!home })

  return (
    <aside className="fixed inset-y-0 left-0 w-56 bg-slate-900 text-slate-100 flex flex-col z-40">
      {/* 로고 */}
      <div className="flex items-center gap-2 px-5 py-5 border-b border-slate-700">
        <div className="w-7 h-7 rounded-md bg-blue-500 flex items-center justify-center">
          <svg width="16" height="16" viewBox="0 0 16 16" fill="none">
            <rect x="1" y="1" width="6" height="6" rx="1" fill="white" />
            <rect x="9" y="1" width="6" height="6" rx="1" fill="white" fillOpacity="0.6" />
            <rect x="1" y="9" width="6" height="6" rx="1" fill="white" fillOpacity="0.6" />
            <rect x="9" y="9" width="6" height="6" rx="1" fill="white" />
          </svg>
        </div>
        <span className="font-semibold text-sm tracking-wide">ProjTrack</span>
        <div className="ml-auto">
          <NotificationBell />
        </div>
      </div>

      {/* 네비게이션 */}
      <nav className="flex-1 px-3 py-4 space-y-1">
        {isProjectContext ? (
          <>
            <Link
              to="/dashboard"
              className="flex items-center gap-2 px-3 py-2 rounded-lg text-xs text-slate-400 hover:text-slate-200 hover:bg-slate-800 transition-colors mb-2"
            >
              <svg width="12" height="12" viewBox="0 0 12 12" fill="none">
                <path d="M8 10L4 6L8 2" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
              </svg>
              포트폴리오
            </Link>
            <div className="mb-3">
              <MyWorkLink active={isMyWork} />
              <ObligationsLink active={isObligations} />
            </div>

            <p className="text-xs text-slate-500 font-medium px-2 mb-1 uppercase tracking-wider">
              프로젝트 #{projectId}
            </p>

            <Link
              to={`/projects/${projectId}/home`}
              className={`flex items-center gap-3 px-3 py-2 rounded-lg text-sm transition-colors ${
                isHome
                  ? 'bg-blue-600 text-white font-medium'
                  : 'text-slate-300 hover:bg-slate-800 hover:text-white'
              }`}
            >
              <svg width="16" height="16" viewBox="0 0 16 16" fill="currentColor">
                <path d="M8 1L2 6v8h4v-5h4v5h4V6L8 1z" />
              </svg>
              사업 홈
            </Link>

            <Link
              to={`/projects/${projectId}/wbs`}
              className={`flex items-center gap-3 px-3 py-2 rounded-lg text-sm transition-colors ${
                isWbs
                  ? 'bg-blue-600 text-white font-medium'
                  : 'text-slate-300 hover:bg-slate-800 hover:text-white'
              }`}
            >
              <svg width="16" height="16" viewBox="0 0 16 16" fill="currentColor">
                <path d="M2 3h12v2H2V3zm0 4h8v2H2V7zm0 4h10v2H2v-2z" />
              </svg>
              WBS/간트
            </Link>

            <Link
              to={`/projects/${projectId}/files`}
              className={`flex items-center gap-3 px-3 py-2 rounded-lg text-sm transition-colors ${
                isFiles
                  ? 'bg-blue-600 text-white font-medium'
                  : 'text-slate-300 hover:bg-slate-800 hover:text-white'
              }`}
            >
              <svg width="16" height="16" viewBox="0 0 16 16" fill="currentColor">
                <path d="M2 2h7l3 3v9H2V2z m7 0v3h3" fill="none" stroke="currentColor" strokeWidth="1.2" />
                <path d="M5 8h6M5 10h4" stroke="currentColor" strokeWidth="1" strokeLinecap="round" />
              </svg>
              증적 파일
            </Link>

            {docqa?.enabled && (
              <Link to={`/projects/${projectId}/docqa`} className={navClass(isDocQa)}>
                <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
                  <path d="M2.5 3.5h11v7h-6l-3 2.5v-2.5h-2z" strokeLinejoin="round" /><path d="M5.5 7h.1M8 7h.1M10.5 7h.1" strokeLinecap="round" strokeWidth="1.8" />
                </svg>
                증적 챗봇
              </Link>
            )}

            <Link to={`/projects/${projectId}/board`} className={navClass(isBoard)}>
              <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
                <rect x="1.5" y="2.5" width="3.5" height="11" rx="1" /><rect x="6.25" y="2.5" width="3.5" height="7" rx="1" /><rect x="11" y="2.5" width="3.5" height="9" rx="1" />
              </svg>
              칸반
            </Link>

            <Link to={`/projects/${projectId}/issues`} className={navClass(isIssues)}>
              <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
                <path d="M8 1.5L14.5 13.5H1.5L8 1.5z" strokeLinejoin="round" /><path d="M8 6v3.5M8 11.3v.2" strokeLinecap="round" />
              </svg>
              이슈
            </Link>

            <Link to={`/projects/${projectId}/decisions`} className={navClass(isDecisions)}>
              <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
                <path d="M3 2.5h10v11H3z" /><path d="M5.5 6l1.5 1.5L10.5 4M5.5 10.5h5" strokeLinecap="round" strokeLinejoin="round" />
              </svg>
              결정 로그
            </Link>

            <Link to={`/projects/${projectId}/timeline`} className={navClass(isTimeline)}>
              <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
                <path d="M4 1.5v13" strokeLinecap="round" /><circle cx="4" cy="4" r="1.5" /><circle cx="4" cy="11" r="1.5" />
                <path d="M7.5 4h6M7.5 11h4" strokeLinecap="round" />
              </svg>
              타임라인
            </Link>

            <Link to={`/projects/${projectId}/weekly`} className={navClass(isWeekly)}>
              <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
                <rect x="2" y="3" width="12" height="11" rx="1" /><path d="M2 6.5h12M5 1.5v3M11 1.5v3M5 9.5h4" strokeLinecap="round" />
              </svg>
              주간 업데이트
            </Link>

            <Link to={`/projects/${projectId}/budget`} className={navClass(isBudget)}>
              <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
                <rect x="1.5" y="3.5" width="13" height="9" rx="1" /><circle cx="8" cy="8" r="2" /><path d="M4 6v4M12 6v4" strokeLinecap="round" />
              </svg>
              예산
            </Link>

            {home?.type === 'GOV' && (
              <Link to={`/projects/${projectId}/gov`} className={navClass(isGov)}>
                <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
                  <path d="M2 6.5L8 2.5l6 4M3 6.5v6M6.3 6.5v6M9.7 6.5v6M13 6.5v6M1.5 13.5h13" strokeLinecap="round" strokeLinejoin="round" />
                </svg>
                정부사업
              </Link>
            )}

            <Link to={`/projects/${projectId}/members`} className={navClass(isMembers)}>
              <svg width="16" height="16" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.3">
                <circle cx="6" cy="5.5" r="2.5" />
                <path d="M1.5 13.5c.6-2.3 2.3-3.5 4.5-3.5s3.9 1.2 4.5 3.5" strokeLinecap="round" />
                <path d="M11 3.5a2.2 2.2 0 0 1 0 4.2M12.5 10c1 .5 1.7 1.6 2 3.5" strokeLinecap="round" />
              </svg>
              참여자
            </Link>
          </>
        ) : (
          <>
            <p className="text-xs text-slate-500 font-medium px-2 mb-2 uppercase tracking-wider">메뉴</p>

            <Link
              to="/dashboard"
              className={`flex items-center gap-3 px-3 py-2 rounded-lg text-sm transition-colors ${
                isDashboard
                  ? 'bg-blue-600 text-white font-medium'
                  : 'text-slate-300 hover:bg-slate-800 hover:text-white'
              }`}
            >
              <svg width="16" height="16" viewBox="0 0 16 16" fill="currentColor">
                <path d="M2 2h5v5H2V2zm0 7h5v5H2V9zm7-7h5v5H9V2zm0 7h5v5H9V9z" />
              </svg>
              포트폴리오
            </Link>
            <MyWorkLink active={isMyWork} />
            <ObligationsLink active={isObligations} />
            <AdminLink active={isAdmin} />
          </>
        )}
      </nav>

      {/* 하단 사용자 */}
      <div className="px-4 py-4 border-t border-slate-700">
        <div className="flex items-center gap-2">
          <div className="w-7 h-7 rounded-full bg-blue-500 flex items-center justify-center text-xs font-bold text-white">
            {me?.displayName?.slice(0, 1) ?? '?'}
          </div>
          <div className="text-xs min-w-0">
            <p className="text-slate-200 font-medium truncate">{me?.displayName ?? '사용자'}</p>
            <p className="text-slate-500 truncate">
              {[affiliationText(me?.affiliations, me?.deptName), ...(me?.roles ?? []).map((r) => ROLE_LABEL[r] ?? r)].filter(Boolean).join(' · ')}
            </p>
          </div>
        </div>
        <LogoutButton />
      </div>
    </aside>
  )
}

function Layout({ children }: { children: React.ReactNode }) {
  return (
    <div className="flex min-h-screen bg-slate-50">
      <Sidebar />
      {/* min-w-0: 넓은 콘텐츠(간트 등)가 본문 폭을 늘려 페이지 전체가 가로 스크롤되지 않도록, 스크롤은 각 화면 안에서 처리 */}
      <div className="flex-1 min-w-0 ml-56 flex flex-col min-h-screen">
        {children}
      </div>
    </div>
  )
}

export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <BrowserRouter>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route
            path="/dashboard"
            element={
              <Layout>
                <Dashboard />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/home"
            element={
              <Layout>
                <ProjectHome />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/wbs"
            element={
              <Layout>
                <WbsPage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/files"
            element={
              <Layout>
                <NasFilesPage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/members"
            element={
              <Layout>
                <MembersPage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/board"
            element={
              <Layout>
                <BoardPage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/issues"
            element={
              <Layout>
                <IssuesPage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/budget"
            element={
              <Layout>
                <BudgetPage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/gov"
            element={
              <Layout>
                <GovPage />
              </Layout>
            }
          />
          <Route
            path="/obligations"
            element={
              <Layout>
                <ObligationsPage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/decisions"
            element={
              <Layout>
                <DecisionsPage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/docqa"
            element={
              <Layout>
                <DocQaPage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/timeline"
            element={
              <Layout>
                <TimelinePage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/briefing"
            element={
              <Layout>
                <BriefingPage />
              </Layout>
            }
          />
          <Route
            path="/projects/:projectId/weekly"
            element={
              <Layout>
                <WeeklyPage />
              </Layout>
            }
          />
          <Route
            path="/my"
            element={
              <Layout>
                <MyWorkPage />
              </Layout>
            }
          />
          <Route
            path="/my/notifications"
            element={
              <Layout>
                <NotificationSettingsPage />
              </Layout>
            }
          />
          <Route
            path="/admin"
            element={
              <Layout>
                <AdminPage />
              </Layout>
            }
          />
          <Route path="/" element={<Navigate to="/dashboard" replace />} />
        </Routes>
      </BrowserRouter>
      <ReactQueryDevtools initialIsOpen={false} />
    </QueryClientProvider>
  )
}
