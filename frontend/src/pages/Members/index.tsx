import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useParams } from 'react-router-dom'
import {
  getListAccessGrantsQueryKey,
  useDecideAccess,
  useListAccessGrants,
  useRevokeAccess,
} from '@/api/generated/access-grant/access-grant'
import { useMe } from '@/api/generated/me/me'
import {
  getListMembersQueryKey,
  useAddMember,
  useListMembers,
  useSearchUsers,
  useUpdateMember,
} from '@/api/generated/member/member'
import type { AccessGrantResponse, MemberResponse } from '@/api/generated/model'
import { EmptyState } from '@/components/EmptyState'
import {
  FormError, Modal, ServerError, inputClass, primaryButtonClass, secondaryButtonClass,
} from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { formatDate } from '@/lib/date'
import { affiliationLines, affiliationText } from '../../lib/affiliation'

const ROLES = [
  { value: 'PM', label: 'PM' },
  { value: 'MEMBER', label: '참여자' },
  { value: 'APPROVER', label: '승인권자' },
  { value: 'EXTERNAL', label: '외부' },
] as const
const roleLabel = (r?: string) => ROLES.find((x) => x.value === r)?.label ?? r ?? ''
const today = () => new Date().toLocaleDateString('sv-SE') // yyyy-MM-dd (로컬 날짜)

// ---------------------------------------------------------------------------
// 참여자 추가
// ---------------------------------------------------------------------------

function AddMemberModal({ projectId, onClose }: { projectId: number; onClose: () => void }) {
  const queryClient = useQueryClient()
  const [q, setQ] = useState('')
  const [userId, setUserId] = useState<number | null>(null)
  const [role, setRole] = useState<string>('MEMBER')
  const [joinedAt, setJoinedAt] = useState(today())
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)

  const query = q.trim()
  const { data: found, isFetching } = useSearchUsers({ q: query }, { query: { enabled: query.length >= 1 } })
  const add = useAddMember({
    mutation: {
      onSuccess: async () => {
        await queryClient.invalidateQueries({ queryKey: getListMembersQueryKey(projectId) })
        onClose()
      },
    },
  })

  const submit = () => {
    setTouched(true)
    if (userId == null) return
    add.mutate({ projectId, data: { userId, role, joinedAt, reason: reason.trim() || undefined } })
  }

  return (
    <Modal
      title="참여자 추가"
      onClose={onClose}
      footer={
        <>
          <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
          <button type="button" onClick={submit} disabled={add.isPending} className={primaryButtonClass}>
            {add.isPending ? '추가 중…' : '추가'}
          </button>
        </>
      }
    >
      <div className="space-y-4 px-6 py-5">
        <div>
          <label htmlFor="member-search" className="block text-sm font-medium text-gray-700">
            사용자 검색 <span className="text-red-500">*</span>
          </label>
          <input
            id="member-search"
            type="search"
            value={q}
            onChange={(e) => { setQ(e.target.value); setUserId(null) }}
            placeholder="이름·계정·부서"
            className={inputClass}
          />
          {query.length >= 1 && (
            <ul role="listbox" aria-label="검색 결과" className="mt-2 max-h-48 overflow-y-auto rounded-md border border-slate-200">
              {isFetching && <li className="px-3 py-2 text-xs text-slate-400">검색 중…</li>}
              {!isFetching && (found ?? []).length === 0 && (
                <li className="px-3 py-2 text-xs text-slate-400">재직 중인 사용자가 없습니다.</li>
              )}
              {(found ?? []).map((u) => (
                <li key={u.userId}>
                  <button
                    type="button"
                    role="option"
                    aria-selected={userId === u.userId}
                    onClick={() => setUserId(u.userId ?? null)}
                    className={`flex w-full items-center justify-between px-3 py-2 text-left text-sm hover:bg-slate-50 ${
                      userId === u.userId ? 'bg-blue-50 font-medium text-blue-700' : ''
                    }`}
                  >
                    <span>{u.displayName} <span className="text-xs text-slate-400">({u.username})</span></span>
                    <span className="text-xs text-slate-500">{(u.affiliations ?? []).length > 1 ? affiliationText(u.affiliations) : [u.deptName, u.rankName].filter(Boolean).join(' · ')}</span>
                  </button>
                </li>
              ))}
            </ul>
          )}
          <FormError message={touched && userId == null ? '추가할 사용자를 고르세요' : null} />
        </div>

        <div className="grid grid-cols-2 gap-3">
          <div>
            <label htmlFor="member-role" className="block text-sm font-medium text-gray-700">역할</label>
            <select id="member-role" value={role} onChange={(e) => setRole(e.target.value)} className={inputClass}>
              {ROLES.map((r) => <option key={r.value} value={r.value}>{r.label}</option>)}
            </select>
          </div>
          <div>
            <label htmlFor="member-joined" className="block text-sm font-medium text-gray-700">투입일</label>
            <input id="member-joined" type="date" value={joinedAt} onChange={(e) => setJoinedAt(e.target.value)} className={inputClass} />
          </div>
        </div>

        <div>
          <label htmlFor="member-reason" className="block text-sm font-medium text-gray-700">사유 (선택)</label>
          <input id="member-reason" type="text" value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
        </div>
      </div>
      <ServerError message={add.error ? toErrorMessage(add.error) : null} />
    </Modal>
  )
}

// ---------------------------------------------------------------------------
// 역할 변경·이탈
// ---------------------------------------------------------------------------

function ChangeMemberModal({ projectId, member, onClose }: {
  projectId: number; member: MemberResponse; onClose: () => void
}) {
  const queryClient = useQueryClient()
  const [role, setRole] = useState(member.role ?? 'MEMBER')
  const [leftAt, setLeftAt] = useState(member.leftAt ?? '')
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const update = useUpdateMember({
    mutation: {
      onSuccess: async () => {
        await queryClient.invalidateQueries({ queryKey: getListMembersQueryKey(projectId) })
        onClose()
      },
    },
  })
  const changed = role !== member.role || leftAt !== (member.leftAt ?? '')

  const submit = () => {
    setTouched(true)
    if (!changed || !reason.trim()) return
    update.mutate({
      projectId,
      memberId: member.memberId!,
      data: {
        ...(role !== member.role ? { role } : {}),
        ...(leftAt !== (member.leftAt ?? '') && leftAt ? { leftAt } : {}),
        reason: reason.trim(),
      },
    })
  }

  return (
    <Modal
      title="참여 정보 변경"
      subtitle={`${member.displayName} · ${roleLabel(member.role)}`}
      onClose={onClose}
      footer={
        <>
          <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
          <button type="button" onClick={submit} disabled={update.isPending} className={primaryButtonClass}>
            {update.isPending ? '저장 중…' : '저장'}
          </button>
        </>
      }
    >
      <div className="space-y-4 px-6 py-5">
        <div className="grid grid-cols-2 gap-3">
          <div>
            <label htmlFor="change-role" className="block text-sm font-medium text-gray-700">역할</label>
            <select id="change-role" value={role} onChange={(e) => setRole(e.target.value)} className={inputClass}>
              {ROLES.map((r) => <option key={r.value} value={r.value}>{r.label}</option>)}
            </select>
          </div>
          <div>
            <label htmlFor="change-left" className="block text-sm font-medium text-gray-700">이탈일</label>
            <input id="change-left" type="date" value={leftAt} min={member.joinedAt} onChange={(e) => setLeftAt(e.target.value)} className={inputClass} />
          </div>
        </div>
        <p className="text-xs text-slate-400">이탈일을 오늘로 두면 오늘부터 권한이 없어집니다. 참여 기록은 지워지지 않습니다.</p>
        <div>
          <label htmlFor="change-reason" className="block text-sm font-medium text-gray-700">
            변경 사유 <span className="text-red-500">*</span>
          </label>
          <textarea id="change-reason" rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
          <FormError message={touched && !changed ? '바꾼 내용이 없습니다' : touched && !reason.trim() ? '변경 사유를 입력하세요' : null} />
        </div>
      </div>
      <ServerError message={update.error ? toErrorMessage(update.error) : null} />
    </Modal>
  )
}

// ---------------------------------------------------------------------------
// 기밀 열람 요청 (사업 PM)
// ---------------------------------------------------------------------------

function AccessGrantPanel({ projectId }: { projectId: number }) {
  const queryClient = useQueryClient()
  const { data: grants } = useListAccessGrants(projectId)
  const [comment, setComment] = useState<Record<number, string>>({})
  const invalidate = () => queryClient.invalidateQueries({ queryKey: getListAccessGrantsQueryKey(projectId) })
  const decide = useDecideAccess({ mutation: { onSuccess: invalidate } })
  const revoke = useRevokeAccess({ mutation: { onSuccess: invalidate } })

  const visible = (grants ?? []).filter((g) => g.status === 'REQUESTED' || g.active)
  if (visible.length === 0) return null

  const label = (g: AccessGrantResponse) =>
    g.status === 'REQUESTED' ? '승인 대기' : `유효 · ${formatDate(g.expiresAt?.slice(0, 10))}까지`

  return (
    <section className="mt-6 rounded-xl border border-amber-200 bg-amber-50/40" aria-label="기밀 열람 요청">
      <h2 className="border-b border-amber-200 px-4 py-3 text-sm font-semibold text-amber-900">기밀 열람 요청</h2>
      <ul className="divide-y divide-amber-100">
        {visible.map((g) => (
          <li key={g.grantId} className="px-4 py-3 text-sm">
            <div className="flex items-center gap-2">
              <span className="font-medium text-slate-800">{g.granteeName}</span>
              <span className="text-xs text-slate-500">{g.requestedDays}일 요청 · {label(g)}</span>
            </div>
            <p className="mt-1 text-xs text-slate-600">사유: {g.requestedReason}</p>
            <div className="mt-2 flex items-center gap-2">
              <input
                aria-label={`${g.granteeName} 처리 의견`}
                value={comment[g.grantId!] ?? ''}
                onChange={(e) => setComment({ ...comment, [g.grantId!]: e.target.value })}
                placeholder={g.status === 'REQUESTED' ? '의견 (선택)' : '회수 사유 (필수)'}
                className="flex-1 rounded-md border border-slate-300 px-2 py-1 text-xs"
              />
              {g.status === 'REQUESTED' ? (
                <>
                  <button type="button" className="rounded-md bg-blue-600 px-2.5 py-1 text-xs text-white hover:bg-blue-700"
                    onClick={() => decide.mutate({ projectId, grantId: g.grantId!, data: { decision: 'APPROVE', comment: comment[g.grantId!] } })}>
                    승인
                  </button>
                  <button type="button" className="rounded-md border border-slate-300 px-2.5 py-1 text-xs text-slate-700 hover:bg-slate-50"
                    onClick={() => decide.mutate({ projectId, grantId: g.grantId!, data: { decision: 'REJECT', comment: comment[g.grantId!] } })}>
                    거절
                  </button>
                </>
              ) : (
                <button type="button" disabled={!(comment[g.grantId!] ?? '').trim()}
                  className="rounded-md border border-red-300 px-2.5 py-1 text-xs text-red-700 hover:bg-red-50 disabled:opacity-40"
                  onClick={() => revoke.mutate({ projectId, grantId: g.grantId!, data: { reason: comment[g.grantId!] ?? '' } })}>
                  회수
                </button>
              )}
            </div>
          </li>
        ))}
      </ul>
      <ServerError message={decide.error ? toErrorMessage(decide.error) : revoke.error ? toErrorMessage(revoke.error) : null} />
    </section>
  )
}

// ---------------------------------------------------------------------------

/** 사업 참여자 관리 (design 4.12). 관리: 활성 PM 또는 PMO */
export function MembersPage() {
  const { projectId: pid } = useParams<{ projectId: string }>()
  const projectId = Number(pid)
  const { data: me } = useMe()
  const { data: members, isLoading, isError, error } = useListMembers(projectId)
  const [adding, setAdding] = useState(false)
  const [editing, setEditing] = useState<MemberResponse | null>(null)
  const [showEnded, setShowEnded] = useState(false)

  const list = members ?? []
  const active = list.filter((m) => m.active)
  const ended = list.filter((m) => !m.active)
  const isActivePm = active.some((m) => m.userId === me?.userId && m.role === 'PM')
  const isPmo = (me?.roles ?? []).includes('PMO')
  const canManage = isActivePm || isPmo

  const row = (m: MemberResponse) => (
    <tr key={m.memberId} className="border-b border-slate-50">
      <td className="px-6 py-3">
        <p className="font-medium text-slate-800">{m.displayName}</p>
        <p className="text-xs text-slate-400">{m.username}{m.employmentStatus !== 'ACTIVE' && ` · ${m.employmentStatus === 'RETIRED' ? '퇴사' : '휴직'}`}</p>
      </td>
      <td className="px-4 py-3 text-xs text-slate-600">
        {affiliationLines(m.affiliations, m.deptName).map((line) => <p key={line}>{line}</p>)}
        {affiliationLines(m.affiliations, m.deptName).length === 0 && '—'}
      </td>
      <td className="px-4 py-3">
        <span className="rounded bg-slate-100 px-2 py-0.5 text-xs font-medium text-slate-700">{roleLabel(m.role)}</span>
      </td>
      <td className="px-4 py-3 text-xs text-slate-500">{formatDate(m.joinedAt)} ~ {m.leftAt ? formatDate(m.leftAt) : ''}</td>
      <td className="px-4 py-3 text-right">
        {canManage && m.active && (
          <button type="button" onClick={() => setEditing(m)} className="text-xs text-blue-600 hover:underline"
            aria-label={`${m.displayName} 참여 정보 변경`}>
            변경
          </button>
        )}
      </td>
    </tr>
  )

  return (
    <div className="p-8">
      <div className="mb-6 flex items-end justify-between">
        <div>
          <h1 className="text-xl font-bold text-slate-900">참여자</h1>
          <p className="mt-1 text-sm text-slate-500">참여 기록은 지우지 않고 이탈일로 관리합니다. 모든 변경은 타임라인에 남습니다.</p>
        </div>
        {canManage && (
          <button type="button" onClick={() => setAdding(true)} className={primaryButtonClass}>+ 참여자 추가</button>
        )}
      </div>

      {isLoading && <div className="h-40 animate-pulse rounded-xl bg-slate-100" />}
      {isError && <p className="text-sm text-red-600">{toErrorMessage(error, '참여자 목록을 불러오지 못했습니다.')}</p>}

      {!isLoading && !isError && (
        <div className="rounded-xl border border-slate-200 bg-white shadow-sm">
          {active.length === 0 ? (
            <EmptyState message="활성 참여자가 없습니다." />
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-slate-100 bg-slate-50 text-left text-xs text-slate-500">
                  <th className="px-6 py-2 font-medium">이름</th>
                  <th className="px-4 py-2 font-medium">부서</th>
                  <th className="px-4 py-2 font-medium">역할</th>
                  <th className="px-4 py-2 font-medium">참여 기간</th>
                  <th className="px-4 py-2" />
                </tr>
              </thead>
              <tbody>{active.map(row)}</tbody>
            </table>
          )}
          {ended.length > 0 && (
            <div className="border-t border-slate-100">
              <button type="button" onClick={() => setShowEnded((v) => !v)} className="px-6 py-2 text-xs text-slate-500 hover:text-slate-800">
                {showEnded ? '▾' : '▸'} 종료된 참여 {ended.length}건
              </button>
              {showEnded && (
                <table className="w-full text-sm text-slate-500">
                  <tbody>{ended.map(row)}</tbody>
                </table>
              )}
            </div>
          )}
        </div>
      )}

      {isActivePm && <AccessGrantPanel projectId={projectId} />}

      {adding && <AddMemberModal projectId={projectId} onClose={() => setAdding(false)} />}
      {editing && <ChangeMemberModal projectId={projectId} member={editing} onClose={() => setEditing(null)} />}
    </div>
  )
}
