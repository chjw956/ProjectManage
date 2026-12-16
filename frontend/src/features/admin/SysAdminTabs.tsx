import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useListIntegrationClients } from '@/api/generated/admin/admin'
import { DocIndexSection } from './DocIndexSection'
import {
  getListNotificationChannelsQueryKey,
  useListNotificationChannels,
  useRetryFailedNotifications,
  useSendTestMail,
} from '@/api/generated/notification/notification'
import { useAuditLogs } from '@/api/generated/admin-console/admin-console'
import { getRunsQueryKey, useRun, useRuns } from '@/api/generated/admin-e-hr/admin-e-hr'
import { getSearchAdminUsersQueryKey, useSearchAdminUsers, useSetUserRoles } from '@/api/generated/admin-users/admin-users'
import { useMe } from '@/api/generated/me/me'
import type { AdminUserResponse } from '@/api/generated/model'
import { EmptyState } from '@/components/EmptyState'
import {
  FormError, Modal, ServerError, inputClass, primaryButtonClass, secondaryButtonClass,
} from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { affiliationText } from '../../lib/affiliation'

const ROLE_OPTIONS = [
  { value: 'PMO', label: 'PMO (사업 총괄 관리자)' },
  { value: 'SYS_ADMIN', label: '시스템 관리자' },
  { value: 'FINANCE', label: '재무' },
] as const
const ROLE_SHORT: Record<string, string> = { PMO: 'PMO', SYS_ADMIN: '시스템 관리자', FINANCE: '재무' }
const EMPLOYMENT_LABEL: Record<string, string> = { ACTIVE: '재직', LEAVE: '휴직', RETIRED: '퇴사' }
const RUN_STATUS: Record<string, string> = {
  SUCCESS: 'bg-emerald-50 text-emerald-700', FAILED: 'bg-red-50 text-red-700',
  ABORTED: 'bg-orange-50 text-orange-700', RUNNING: 'bg-blue-50 text-blue-700',
}
const RUN_LABEL: Record<string, string> = { SUCCESS: '성공', FAILED: '실패', ABORTED: '중단', RUNNING: '실행 중' }
const AUDIT_ACTION_LABEL: Record<string, string> = {
  READ: '조회', WRITE: '수정', MANAGE: '관리', DOWNLOAD: '다운로드',
  ACCESS_REQUESTED: '열람 요청', ACCESS_APPROVED: '열람 승인', ACCESS_REJECTED: '열람 거절', ACCESS_REVOKED: '열람 회수', ACCESS_EXPIRED: '열람 만료', NOTIFY_RETRY: '알림 다시 보내기',
  ROLE_CHANGED: '역할 변경', EXPORT: '내보내기', EVIDENCE_TYPE_CHANGED: '증빙 유형 변경',
  SECURITY_CHANGED: '보안등급 변경', AUDIT_VIEWED: '감사 로그 조회', TEMPLATE_CHANGED: '템플릿 변경',
  DENIED: '권한 거부', EHR_SYNC_RUN: 'e-HR 수동 실행',
}
const dateTime = (s?: string) => (s ? s.replace('T', ' ').slice(0, 16) : '-')
const isoDay = (d: Date) => d.toLocaleDateString('sv-SE')

// ---------------------------------------------------------------------------
// 사용자·역할 (SYS_ADMIN)
// ---------------------------------------------------------------------------

function RolesModal({ user, onClose }: { user: AdminUserResponse; onClose: () => void }) {
  const queryClient = useQueryClient()
  const { data: me } = useMe()
  const [roles, setRoles] = useState<string[]>(user.roles ?? [])
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const save = useSetUserRoles({
    mutation: {
      onSuccess: async () => {
        await queryClient.invalidateQueries({ queryKey: [getSearchAdminUsersQueryKey()[0]] })
        onClose()
      },
    },
  })
  const self = me?.userId === user.userId
  const toggle = (r: string) => setRoles((prev) => (prev.includes(r) ? prev.filter((x) => x !== r) : [...prev, r]))
  const submit = () => {
    setTouched(true)
    if (!reason.trim()) return
    save.mutate({ userId: user.userId!, data: { roles, reason: reason.trim() } })
  }
  return (
    <Modal title="역할 변경" subtitle={`${user.displayName} (${user.username})`} onClose={onClose}
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" onClick={submit} disabled={save.isPending} className={primaryButtonClass}>저장</button>
      </>}>
      <div className="space-y-3 px-6 py-4 text-sm">
        {ROLE_OPTIONS.map((o) => {
          const locked = self && o.value === 'SYS_ADMIN' && roles.includes('SYS_ADMIN')
          return (
            <label key={o.value} className="flex items-center gap-2">
              <input type="checkbox" checked={roles.includes(o.value)} disabled={locked} onChange={() => toggle(o.value)} />
              {o.label}{locked && <span className="text-xs text-slate-500">(본인의 시스템 관리자는 해제할 수 없습니다)</span>}
            </label>
          )
        })}
        <label className="block text-xs text-slate-600">사유 (필수, 감사 로그에 남습니다)
          <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={2} className={inputClass} />
        </label>
        <FormError message={touched && !reason.trim() ? '사유를 입력하세요.' : null} />
        <ServerError message={save.error ? toErrorMessage(save.error) : null} />
      </div>
    </Modal>
  )
}

export function UsersTab() {
  const [params, setParams] = useSearchParams()
  const q = params.get('q') ?? ''
  const [editing, setEditing] = useState<AdminUserResponse | null>(null)
  const { data, isLoading, isError } = useSearchAdminUsers(q ? { q } : undefined)
  return (
    <section className="space-y-3">
      <input aria-label="사용자 검색" placeholder="이름·계정·부서 검색" value={q}
        onChange={(e) => setParams((prev) => {
          const next = new URLSearchParams(prev)
          if (e.target.value) next.set('q', e.target.value)
          else next.delete('q')
          return next
        }, { replace: true })}
        className={`${inputClass} !mt-0 max-w-xs`} />
      {isLoading && <div className="h-32 animate-pulse rounded-lg bg-slate-100" />}
      {isError && <p className="text-sm text-red-700">사용자를 불러오지 못했습니다.</p>}
      {data && data.length === 0 && <EmptyState message="검색 결과가 없습니다." />}
      {data && data.length > 0 && (
        <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs text-slate-500">
              <tr><th className="px-3 py-2 text-left">이름</th><th className="text-left">계정</th><th className="text-left">부서</th>
                <th className="text-left">재직</th><th className="text-left">전역 역할</th><th /></tr>
            </thead>
            <tbody>
              {data.map((u) => (
                <tr key={u.userId} className="border-t border-slate-100">
                  <td className="px-3 py-2">{u.displayName}</td>
                  <td><code className="text-xs">{u.username}</code></td>
                  <td>{affiliationText(u.affiliations, u.deptName)}</td>
                  <td>{EMPLOYMENT_LABEL[u.employmentStatus ?? ''] ?? u.employmentStatus}</td>
                  <td className="space-x-1">
                    {(u.roles ?? []).map((r) => (
                      <span key={r} className="rounded-full bg-slate-100 px-2 py-0.5 text-xs">{ROLE_SHORT[r] ?? r}</span>
                    ))}
                  </td>
                  <td className="px-3 text-right">
                    <button type="button" onClick={() => setEditing(u)} className="text-xs text-blue-600 hover:underline">역할 변경</button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {editing && <RolesModal user={editing} onClose={() => setEditing(null)} />}
    </section>
  )
}

// ---------------------------------------------------------------------------
// e-HR 동기화 (SYS_ADMIN)
// ---------------------------------------------------------------------------

export function EhrSyncTab() {
  const queryClient = useQueryClient()
  const { data, isLoading, isError } = useRuns()
  const [confirm, setConfirm] = useState<'dry' | 'real' | null>(null)
  const run = useRun({
    mutation: {
      onSuccess: async () => {
        await queryClient.invalidateQueries({ queryKey: getRunsQueryKey() })
        setConfirm(null)
      },
    },
  })
  return (
    <section className="space-y-3">
      <div className="flex items-center gap-2">
        <p className="mr-auto text-xs text-slate-500">매일 02:00 자동 실행. 설정을 바꾼 뒤에는 미리 보기(반영 없음)로 먼저 확인합니다.</p>
        <button type="button" onClick={() => setConfirm('dry')} className={secondaryButtonClass}>미리 보기</button>
        <button type="button" onClick={() => setConfirm('real')} className={primaryButtonClass}>지금 실행</button>
      </div>
      {isLoading && <div className="h-32 animate-pulse rounded-lg bg-slate-100" />}
      {isError && <p className="text-sm text-red-700">실행 이력을 불러오지 못했습니다.</p>}
      {data && data.length === 0 && <EmptyState message="실행 이력이 없습니다." />}
      {data && data.length > 0 && (
        <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs text-slate-500">
              <tr><th className="px-3 py-2 text-left">시작</th><th className="text-left">상태</th><th className="text-right">조회</th>
                <th className="text-right">생성</th><th className="text-right">갱신</th><th className="text-right">회수</th>
                <th className="text-right">부서 이동</th><th className="text-right">실패</th><th className="px-3 text-left">메시지</th></tr>
            </thead>
            <tbody>
              {data.map((r) => (
                <tr key={r.runId} className="border-t border-slate-100">
                  <td className="px-3 py-2 whitespace-nowrap">{dateTime(r.startedAt)}</td>
                  <td>
                    <span className={`rounded-full px-2 py-0.5 text-xs ${RUN_STATUS[r.status ?? ''] ?? ''}`}>{RUN_LABEL[r.status ?? ''] ?? r.status}</span>
                    {r.dryRun && <span className="ml-1 text-xs text-slate-500">미리 보기</span>}
                  </td>
                  <td className="text-right">{r.fetchedCount}</td><td className="text-right">{r.createdCount}</td>
                  <td className="text-right">{r.updatedCount}</td><td className="text-right">{r.revokedCount}</td>
                  <td className="text-right">{r.deptChangedCount}</td><td className="text-right">{r.failedCount}</td>
                  <td className="px-3 text-xs text-slate-600">{r.message}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {confirm && (
        <Modal title={confirm === 'dry' ? 'e-HR 동기화 미리 보기' : 'e-HR 동기화 실행'} onClose={() => setConfirm(null)}
          footer={<>
            <button type="button" onClick={() => setConfirm(null)} className={secondaryButtonClass}>취소</button>
            <button type="button" disabled={run.isPending} onClick={() => run.mutate({ params: { dryRun: confirm === 'dry' } })}
              className={primaryButtonClass}>실행</button>
          </>}>
          <div className="space-y-2 px-6 py-4 text-sm text-slate-600">
            <p>{confirm === 'dry'
              ? '검증·안전장치까지만 하고 반영하지 않습니다. 건수는 예정 건수입니다.'
              : '사용자·참여 권한에 바로 반영합니다. 퇴사·휴직자는 모든 사업 권한이 회수됩니다.'}</p>
            <ServerError message={run.error ? toErrorMessage(run.error) : null} />
          </div>
        </Modal>
      )}
    </section>
  )
}

// ---------------------------------------------------------------------------
// 감사 로그 (SYS_ADMIN, 결정 A-4)
// ---------------------------------------------------------------------------

export function AuditLogTab() {
  const [params, setParams] = useSearchParams()
  const [defaults] = useState(() => {
    const now = new Date()
    const from = new Date(now)
    from.setDate(from.getDate() - 30)
    return { from: isoDay(from), to: isoDay(now) }
  })
  const from = params.get('from') ?? defaults.from
  const to = params.get('to') ?? defaults.to
  const actor = params.get('actor') ?? ''
  const action = params.get('action') ?? ''
  const projectId = params.get('projectId') ?? ''
  const page = Number(params.get('page') ?? '0')
  const set = (key: string, value: string) => setParams((prev) => {
    const next = new URLSearchParams(prev)
    if (value) next.set(key, value)
    else next.delete(key)
    if (key !== 'page') next.delete('page')
    return next
  }, { replace: true })
  const { data, isLoading, isError, error } = useAuditLogs({
    from, to, ...(actor ? { actor } : {}), ...(action ? { action } : {}),
    ...(projectId ? { projectId: Number(projectId) } : {}), page, size: 50,
  })
  const [open, setOpen] = useState<number | null>(null)
  const total = data?.total ?? 0
  const pages = Math.max(1, Math.ceil(total / 50))

  return (
    <section className="space-y-3">
      <div className="flex flex-wrap items-end gap-2 text-xs text-slate-600">
        <label>시작<input type="date" value={from} onChange={(e) => set('from', e.target.value)} className={inputClass} /></label>
        <label>종료<input type="date" value={to} onChange={(e) => set('to', e.target.value)} className={inputClass} /></label>
        <label>행위자<input value={actor} placeholder="이름·계정" onChange={(e) => set('actor', e.target.value)} className={inputClass} /></label>
        <label>행위
          <select value={action} onChange={(e) => set('action', e.target.value)} className={inputClass}>
            <option value="">전체</option>
            {Object.entries(AUDIT_ACTION_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </select>
        </label>
        <label>사업 ID<input inputMode="numeric" value={projectId} onChange={(e) => set('projectId', e.target.value.replace(/\D/g, ''))}
          className={`${inputClass} w-24`} /></label>
        <span className="ml-auto text-sm text-slate-500">{total}건</span>
      </div>
      <p className="text-xs text-slate-500">사업은 ID·이름만 보입니다. 이 화면을 본 기록도 감사 로그에 남습니다. 기간은 1년 이내.</p>
      {isLoading && <div className="h-32 animate-pulse rounded-lg bg-slate-100" />}
      {isError && <p className="text-sm text-red-700">{toErrorMessage(error)}</p>}
      {data && (data.items ?? []).length === 0 && <EmptyState message="조건에 맞는 기록이 없습니다." />}
      {data && (data.items ?? []).length > 0 && (
        <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs text-slate-500">
              <tr><th className="px-3 py-2 text-left">일시</th><th className="text-left">행위자</th><th className="text-left">행위</th>
                <th className="text-left">사업</th><th className="text-left">근거</th><th className="text-left">대상</th><th /></tr>
            </thead>
            <tbody>
              {(data.items ?? []).map((r) => (
                <tr key={r.auditId} className="border-t border-slate-100 align-top">
                  <td className="px-3 py-2 whitespace-nowrap">{dateTime(r.occurredAt)}</td>
                  <td>{r.actorName ?? '-'} <code className="text-xs text-slate-500">{r.actorUsername}</code></td>
                  <td>{AUDIT_ACTION_LABEL[r.action ?? ''] ?? r.action}</td>
                  <td>{r.projectId != null ? `#${r.projectId} ${r.projectName ?? ''}` : '-'}</td>
                  <td>{r.basis ?? '-'}</td>
                  <td className="text-xs text-slate-500">{r.target ?? '-'}</td>
                  <td className="px-3 text-right">
                    {r.detail && (
                      <button type="button" onClick={() => setOpen(open === r.auditId ? null : r.auditId!)}
                        className="text-xs text-blue-600 hover:underline">상세</button>
                    )}
                    {open === r.auditId && <pre className="mt-1 max-w-md whitespace-pre-wrap text-left text-xs text-slate-600">{r.detail}</pre>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {pages > 1 && (
        <div className="flex items-center justify-end gap-2 text-sm">
          <button type="button" disabled={page <= 0} onClick={() => set('page', String(page - 1))} className={secondaryButtonClass}>이전</button>
          <span>{page + 1} / {pages}</span>
          <button type="button" disabled={page + 1 >= pages} onClick={() => set('page', String(page + 1))} className={secondaryButtonClass}>다음</button>
        </div>
      )}
    </section>
  )
}

/** 연동 클라이언트 (slice-integration.md §F). 토큰은 설정 파일에만 있고 화면에는 나오지 않는다 */
export function IntegrationTab() {
  const { data, isLoading, isError } = useListIntegrationClients()
  return (
    <div className="space-y-3">
      <p className="text-sm text-slate-600">
        사내 LLM 허브·회의록·그룹웨어가 <code className="rounded bg-slate-100 px-1">/api/integration/v1</code>을 부를 때 쓰는 클라이언트입니다.
        요청마다 요청 사용자를 함께 보내고, 응답은 그 사람이 볼 수 있는 사업만 담습니다. 기밀 사업과 예산 금액은 연동으로 나가지 않습니다.
      </p>
      {isLoading && <div className="h-20 animate-pulse rounded-lg bg-slate-100" />}
      {isError && <p className="text-sm text-red-700">연동 설정을 불러오지 못했습니다.</p>}
      {data && data.length === 0 && <EmptyState message="등록된 연동 클라이언트가 없습니다. 서버 설정(integration.clients)에 추가합니다." />}
      {data && data.length > 0 && (
        <table className="w-full rounded-lg border border-slate-200 bg-white text-sm">
          <thead className="bg-slate-50 text-left text-xs text-slate-500">
            <tr><th className="px-3 py-2">클라이언트</th><th className="px-3 py-2">허용 범위</th><th className="px-3 py-2">토큰</th></tr>
          </thead>
          <tbody>
            {data.map((c) => (
              <tr key={c.id} className="border-t border-slate-100">
                <td className="px-3 py-2 font-medium">{c.id}</td>
                <td className="px-3 py-2">{(c.scopes ?? []).map((s) => SCOPE_LABEL[s] ?? s).join(', ') || '-'}</td>
                <td className="px-3 py-2">{c.tokenConfigured ? '설정됨' : <span className="text-red-700">해시 형식 오류</span>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      <NotificationChannelsSection />
      <DocIndexSection />
    </div>
  )
}

const CHANNEL_NAME: Record<string, string> = { MAIL: '메일', MESSENGER: '메신저' }
const MODE_LABEL: Record<string, string> = { off: '사용 안 함', log: '가짜 발송(로그)', smtp: '사내 SMTP' }

/** 알림 채널 상태 (slice-notify.md §F). 받는 사람·본문은 보이지 않는다 */
function NotificationChannelsSection() {
  const queryClient = useQueryClient()
  const { data, isLoading, isError } = useListNotificationChannels()
  const [done, setDone] = useState<string | null>(null)
  const retry = useRetryFailedNotifications({
    mutation: {
      onSuccess: async (r, v) => {
        setDone(`${CHANNEL_NAME[v.channel] ?? v.channel} 실패 ${r.requeued ?? 0}건을 다시 보냈습니다.`)
        await queryClient.invalidateQueries({ queryKey: getListNotificationChannelsQueryKey() })
      },
    },
  })
  return (
    <section className="space-y-2 pt-4">
      <h3 className="text-sm font-semibold text-slate-800">알림 채널</h3>
      <p className="text-xs text-slate-500">메일·메신저 발송 상태입니다. 실패는 5·30·120분 뒤 자동으로 다시 보내고, 그래도 안 되면 실패로 남습니다.</p>
      {isLoading && <div className="h-16 animate-pulse rounded-lg bg-slate-100" />}
      {isError && <p className="text-sm text-red-700">알림 채널 상태를 불러오지 못했습니다.</p>}
      {retry.isError && <p role="alert" className="text-sm text-red-700">{toErrorMessage(retry.error)}</p>}
      {done && <p className="text-sm text-green-700">{done}</p>}
      {data && data.length === 0 && <EmptyState message="알림 채널이 없습니다." />}
      {data && data.length > 0 && (
        <table className="w-full rounded-lg border border-slate-200 bg-white text-sm">
          <thead className="bg-slate-50 text-left text-xs text-slate-500">
            <tr>
              <th className="px-3 py-2">채널</th><th className="px-3 py-2">모드</th><th className="px-3 py-2">대기</th>
              <th className="px-3 py-2">24시간 발송·실패</th><th className="px-3 py-2">실패(누적)</th><th className="px-3 py-2">마지막 오류</th><th />
            </tr>
          </thead>
          <tbody>
            {data.map((c) => (
              <tr key={c.channel} className="border-t border-slate-100">
                <td className="px-3 py-2 font-medium">{CHANNEL_NAME[c.channel ?? ''] ?? c.channel}</td>
                <td className="px-3 py-2">{MODE_LABEL[c.mode ?? ''] ?? c.mode}</td>
                <td className="px-3 py-2">{c.pending ?? 0}</td>
                <td className="px-3 py-2">{c.sent24h ?? 0} · {c.failed24h ?? 0}</td>
                <td className={`px-3 py-2 ${(c.failed ?? 0) > 0 ? 'font-semibold text-red-700' : ''}`}>{c.failed ?? 0}</td>
                <td className="max-w-xs truncate px-3 py-2 text-xs text-slate-600" title={c.lastError ?? ''}>
                  {c.lastError ? `${dateTime(c.lastErrorAt)} ${c.lastError}` : '-'}
                </td>
                <td className="px-3 py-2 text-right">
                  {(c.failed ?? 0) > 0 && c.mode !== 'off' && (
                    <button
                      type="button"
                      disabled={retry.isPending}
                      onClick={() => { setDone(null); retry.mutate({ channel: c.channel ?? '' }) }}
                      className="rounded border border-slate-300 px-2 py-1 text-xs hover:bg-slate-50 disabled:opacity-50"
                    >
                      실패 다시 보내기
                    </button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {data?.some((c) => c.channel === 'MAIL' && c.mode !== 'off') && <TestMailForm />}
    </section>
  )
}

/** 메일 설정 확인용 테스트 메일 (slice-notify.md §K). 비우면 내 메일로 보낸다 */
function TestMailForm() {
  const [to, setTo] = useState('')
  const test = useSendTestMail()
  const result = test.data
  return (
    <form
      className="flex flex-wrap items-center gap-2 pt-1"
      onSubmit={(e) => { e.preventDefault(); test.mutate({ data: { to: to.trim() || undefined } }) }}
    >
      <label htmlFor="test-mail-to" className="text-xs text-slate-600">테스트 메일</label>
      <input
        id="test-mail-to"
        type="email"
        value={to}
        onChange={(e) => setTo(e.target.value)}
        placeholder="비우면 내 메일로"
        className="w-64 rounded border border-slate-300 px-2 py-1 text-sm"
      />
      <button
        type="submit"
        disabled={test.isPending}
        className="rounded border border-slate-300 px-2 py-1 text-xs hover:bg-slate-50 disabled:opacity-50"
      >
        {test.isPending ? '보내는 중…' : '보내기'}
      </button>
      {test.isError && <span role="alert" className="text-sm text-red-700">{toErrorMessage(test.error)}</span>}
      {result?.sent && (
        <span className="text-sm text-green-700">
          {result.mode === 'log' ? '가짜 발송(로그)으로 처리했습니다. 실제 메일은 smtp 모드에서 나갑니다.' : '보냈습니다. 받은편지함을 확인하세요.'}
        </span>
      )}
      {result && !result.sent && <span role="alert" className="text-sm text-red-700">보내지 못했습니다: {result.error}</span>}
    </form>
  )
}

const SCOPE_LABEL: Record<string, string> = { read: '조회', 'write-events': '회의록·결재 등록', 'write-weekly': '주간 업데이트 등록' }
