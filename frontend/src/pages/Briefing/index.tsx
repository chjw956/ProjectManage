import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { getGetBriefingQueryKey, useGetBriefing, usePinBriefing } from '@/api/generated/briefing/briefing'
import type { Briefing } from '@/api/generated/model'
import { Modal, ServerError, inputClass, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { StatusLight } from '@/components/StatusLight'
import { toErrorMessage } from '@/lib/api-error'
import { EVENT_TYPE_LABEL, ISSUE_GRADE_COLOR, ISSUE_GRADE_LABEL } from '@/lib/constants'
import { displayDDay, formatDate } from '@/lib/date'

const ROLE_LABEL: Record<string, string> = { PM: 'PM', MEMBER: '참여', APPROVER: '승인권자', EXTERNAL: '외부' }
const SECURITY_LABEL: Record<string, string> = { NORMAL: '일반', CONFIDENTIAL: '대외비', SECRET: '기밀' }

function Card({ no, title, children, action }: { no: number; title: string; children: React.ReactNode; action?: React.ReactNode }) {
  return (
    <section className="break-inside-avoid rounded-xl border border-slate-200 bg-white p-4" aria-labelledby={`b-${no}`}>
      <div className="mb-3 flex items-center gap-2">
        <span className="flex h-5 w-5 items-center justify-center rounded-full bg-slate-800 text-[11px] font-bold text-white">{no}</span>
        <h2 id={`b-${no}`} className="text-sm font-semibold text-slate-900">{title}</h2>
        <div className="ml-auto text-xs print:hidden">{action}</div>
      </div>
      {children}
    </section>
  )
}

const muted = 'text-sm text-slate-400'

function BriefingBody({ b, projectId }: { b: Briefing; projectId: number }) {
  const o = b.overview!
  const s = b.status!
  const open = b.open!
  const base = `/projects/${projectId}`
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <Card no={1} title="이 사업은 무엇인가">
        <dl className="grid grid-cols-[88px_1fr] gap-y-1.5 text-sm">
          <dt className="text-slate-500">유형·단계</dt><dd>{o.type === 'GOV' ? '정부' : '사내'}{o.phase && ` · ${o.phase}`} · 보안등급 {SECURITY_LABEL[o.securityLevel ?? ''] ?? o.securityLevel}</dd>
          <dt className="text-slate-500">기간</dt><dd>{o.startDate ? formatDate(o.startDate) : '미정'} ~ {o.endDate ? formatDate(o.endDate) : '미정'}</dd>
          <dt className="text-slate-500">주관 부서</dt><dd>{o.ownerDeptName ?? '-'}</dd>
          {o.grant && (
            <>
              <dt className="text-slate-500">협약</dt>
              <dd>{o.grant.taskNo ?? '과제번호 미정'} · {o.grant.agency ?? '전담기관 미정'}
                {o.grant.agreementStart && ` · ${formatDate(o.grant.agreementStart)} ~ ${formatDate(o.grant.agreementEnd)}`}</dd>
            </>
          )}
        </dl>
        <p className="mt-3 text-sm text-slate-700">{o.summary || <span className={muted}>한 줄 요약이 없습니다.</span>}</p>
      </Card>

      <Card no={3} title="현재 상태">
        <div className="flex items-center gap-3">
          <StatusLight status={s.status ?? 'NORMAL'} />
          <span className="text-sm text-slate-600">진척률 {s.progress}%</span>
        </div>
        {(s.reasons ?? []).length > 0 && (
          <ul className="mt-2 list-disc pl-5 text-sm text-slate-700">{s.reasons!.map((r) => <li key={r}>{r}</li>)}</ul>
        )}
        <dl className="mt-3 grid grid-cols-[88px_1fr] gap-y-1.5 text-sm">
          <dt className="text-slate-500">다음 마일스톤</dt>
          <dd>{s.nextMilestone ? `${s.nextMilestone.name} · ${formatDate(s.nextMilestone.plannedDate)} (${displayDDay(s.nextMilestone.dDay ?? 0)})` : '없음'}</dd>
          {o.type === 'GOV' && (
            <>
              <dt className="text-slate-500">다음 의무 일정</dt>
              <dd>{s.nextObligation ? `${s.nextObligation.title} · ${formatDate(s.nextObligation.deadline)} (${displayDDay(s.nextObligation.dDay ?? 0)})` : '없음'}</dd>
            </>
          )}
        </dl>
      </Card>

      <Card no={2} title="지금까지의 흐름" action={<Link to={`${base}/timeline?major=1`} className="text-blue-600 hover:underline">타임라인 주요 사건 {b.majorEventTotal}건</Link>}>
        <h3 className="mb-1 text-xs font-semibold text-slate-500">주요 결정 (유효 {b.validDecisionTotal}건 중 최근)</h3>
        {(b.decisions ?? []).length === 0 ? <p className={muted}>기록된 결정이 없습니다.</p> : (
          <ol className="space-y-2">
            {b.decisions!.map((d) => (
              <li key={d.decisionId} className="text-sm">
                <span className="mr-2 text-xs text-slate-500">{formatDate(d.date)}</span>
                <Link to={`${base}/decisions?decision=${d.decisionId}`} className="font-medium text-slate-900 hover:text-blue-600 hover:underline">{d.content}</Link>
                {d.reason && <p className="mt-0.5 text-xs text-slate-600">이유: {d.reason}</p>}
                {d.background && <p className="text-xs text-slate-500">배경: {d.background}</p>}
              </li>
            ))}
          </ol>
        )}
        <h3 className="mb-1 mt-4 text-xs font-semibold text-slate-500">주요 사건</h3>
        {(b.events ?? []).length === 0 ? <p className={muted}>주요 사건이 없습니다.</p> : (
          <ol className="space-y-1">
            {b.events!.map((e) => (
              <li key={e.eventId} className="flex gap-2 text-sm">
                <span className="w-20 shrink-0 text-xs text-slate-500">{formatDate(e.date)}</span>
                <span className="shrink-0 rounded bg-slate-100 px-1.5 text-xs text-slate-600">{EVENT_TYPE_LABEL[e.type ?? ''] ?? e.type}</span>
                <span className="text-slate-800">{e.summary}</span>
              </li>
            ))}
          </ol>
        )}
      </Card>

      <Card no={4} title="알아야 할 미결 사항" action={<Link to={`${base}/issues`} className="text-blue-600 hover:underline">열린 이슈 {open.openIssueTotal}건</Link>}>
        <ul className="mb-3 flex flex-wrap gap-2 text-xs">
          <li className={`rounded-full px-2 py-0.5 ${open.delayedTasks ? 'bg-red-50 text-red-700' : 'bg-slate-100 text-slate-600'}`}>
            <Link to={`${base}/board`}>지연 업무 {open.delayedTasks}건</Link></li>
          {o.type === 'GOV' && (
            <>
              <li className={`rounded-full px-2 py-0.5 ${open.overdueObligations ? 'bg-red-50 text-red-700' : 'bg-slate-100 text-slate-600'}`}>의무 일정 기한 초과 {open.overdueObligations}건</li>
              <li className={`rounded-full px-2 py-0.5 ${open.evidenceMissing ? 'bg-amber-50 text-amber-800' : 'bg-slate-100 text-slate-600'}`}>
                <Link to={`${base}/gov?tab=evidence`}>증빙 누락 {open.evidenceMissing ?? 0}건</Link></li>
            </>
          )}
        </ul>
        {(open.issues ?? []).length === 0 ? <p className={muted}>열린 이슈가 없습니다.</p> : (
          <ul className="space-y-1.5">
            {open.issues!.map((i) => (
              <li key={i.issueId} className="flex items-center gap-2 text-sm">
                <span className={`shrink-0 rounded px-1.5 text-xs ${ISSUE_GRADE_COLOR[i.grade ?? ''] ?? ''}`}>{ISSUE_GRADE_LABEL[i.grade ?? ''] ?? i.grade}</span>
                <Link to={`${base}/issues?issue=${i.issueId}`} className="flex-1 text-slate-800 hover:text-blue-600 hover:underline">{i.title}</Link>
                <span className={`shrink-0 text-xs ${i.overdue ? 'font-semibold text-red-600' : 'text-slate-500'}`}>
                  {i.targetDate ? `${formatDate(i.targetDate)}${i.overdue ? ' 초과' : ''}` : '목표일 미정'}
                </span>
              </li>
            ))}
          </ul>
        )}
      </Card>

      <Card no={5} title="꼭 읽을 문서" action={<Link to={`${base}/files`} className="text-blue-600 hover:underline">NAS 문서</Link>}>
        {(b.documents ?? []).length === 0 && (b.folders ?? []).length === 0 && <p className={muted}>결정·주요 사건에 연결된 문서가 없습니다.</p>}
        <ul className="space-y-1.5 text-sm">
          {(b.documents ?? []).map((d) => (
            <li key={d.documentId} className="flex items-center gap-2">
              {d.source === 'URL'
                ? <a href={d.location} target="_blank" rel="noreferrer" className="text-blue-700 hover:underline">{d.title}</a>
                : <span title={d.location}>{d.title} <span className="font-mono text-xs text-slate-500">{d.location}</span></span>}
              <span className="ml-auto shrink-0 text-xs text-slate-400">연결 {d.refCount}</span>
            </li>
          ))}
          {(b.folders ?? []).map((f) => (
            <li key={`f${f.folderId}`} className="flex items-center gap-2 text-slate-700">
              <span className="rounded bg-slate-100 px-1.5 text-xs">폴더</span>{f.label}
              <span className="truncate font-mono text-xs text-slate-400">{f.path}</span>
            </li>
          ))}
        </ul>
      </Card>

      <Card no={6} title="만나야 할 사람" action={<Link to={`${base}/members`} className="text-blue-600 hover:underline">참여자</Link>}>
        {(b.people ?? []).length === 0 ? <p className={muted}>활성 참여자가 없습니다.</p> : (
          <ul className="space-y-1.5 text-sm">
            {b.people!.map((p) => (
              <li key={p.userId} className="flex items-center gap-2">
                <span className="w-14 shrink-0 text-xs text-slate-500">{ROLE_LABEL[p.role ?? ''] ?? p.role}</span>
                <span className="font-medium text-slate-900">{p.name}</span>
                <span className="text-xs text-slate-500">{p.dept}</span>
                <span className="ml-auto text-xs text-slate-400">최근 30일 기록 {p.recentActivity}건</span>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </div>
  )
}

/** 온보딩 브리핑 F8 (design 4.8, slice-integration.md §C). 규칙으로 모으고 PM이 검수본을 고정한다 */
export function BriefingPage() {
  const { projectId: pid } = useParams<{ projectId: string }>()
  const projectId = Number(pid)
  const [params, setParams] = useSearchParams()
  const live = params.get('view') === 'live'
  const { data, isLoading, isError, error } = useGetBriefing(projectId, { view: live ? 'live' : 'pinned' })
  const queryClient = useQueryClient()
  const [pinOpen, setPinOpen] = useState(false)
  const [note, setNote] = useState('')
  const pin = usePinBriefing({
    mutation: {
      onSuccess: () => {
        setPinOpen(false)
        setNote('')
        setParams({}, { replace: true })
        return queryClient.invalidateQueries({ queryKey: getGetBriefingQueryKey(projectId).slice(0, 1) })
      },
    },
  })
  const switchView = (v: 'live' | null) => setParams(v ? { view: v } : {}, { replace: true })

  return (
    <div className="flex flex-1 flex-col p-6 print:p-0">
      <div className="mb-4 flex flex-wrap items-end gap-3">
        <div className="mr-auto">
          <Link to={`/projects/${projectId}/home`} className="text-xs text-slate-500 hover:text-slate-800 print:hidden">← 사업 홈</Link>
          <h1 className="text-xl font-bold text-slate-900">
            온보딩 브리핑{data?.briefing?.overview?.name && <span className="ml-2 text-base font-normal text-slate-600">{data.briefing.overview.name}</span>}
          </h1>
          <p className="mt-1 text-xs text-slate-500">처음 투입된 사람이 30분 안에 현황을 파악하도록 사업 기록을 모았습니다. AI 요약이 아니라 기록 그대로이며, 항목을 누르면 근거로 이동합니다.</p>
        </div>
        <div className="flex items-center gap-2 print:hidden">
          <button type="button" onClick={() => window.print()} className={secondaryButtonClass}>인쇄</button>
          {data?.canPin && <button type="button" onClick={() => setPinOpen(true)} className={primaryButtonClass}>이 내용으로 고정</button>}
        </div>
      </div>

      {isLoading && <div className="h-64 animate-pulse rounded-xl bg-slate-100" />}
      {isError && <p className="text-sm text-red-600">{toErrorMessage(error, '브리핑을 불러오지 못했습니다.')}</p>}
      {data && (
        <>
          <div role="status" className={`mb-4 rounded-lg border px-4 py-2.5 text-sm ${data.showing === 'PINNED' ? 'border-emerald-200 bg-emerald-50 text-emerald-900' : 'border-slate-200 bg-slate-50 text-slate-700'}`}>
            {data.showing === 'PINNED' && data.pinned ? (
              <>
                <strong>검수본</strong> · {formatDate(data.pinned.pinnedAt?.slice(0, 10))} {data.pinned.pinnedByName} 고정
                {(data.changesSincePin ?? 0) > 0 && <> · 고정 뒤 새 기록 {data.changesSincePin}건</>}
                <button type="button" onClick={() => switchView('live')} className="ml-2 underline print:hidden">지금 자동본 보기</button>
                {data.pinned.note && <p className="mt-1 whitespace-pre-wrap text-emerald-950">PM 메모: {data.pinned.note}</p>}
              </>
            ) : (
              <>
                <strong>자동본</strong> · {formatDate(data.briefing?.generatedOn)} 기준
                {data.pinned
                  ? <button type="button" onClick={() => switchView(null)} className="ml-2 underline print:hidden">검수본 보기 ({formatDate(data.pinned.pinnedAt?.slice(0, 10))})</button>
                  : <span className="ml-2 text-slate-500">아직 PM이 검수해 고정한 본이 없습니다.</span>}
              </>
            )}
          </div>
          {data.briefing && <BriefingBody b={data.briefing} projectId={projectId} />}
          {(data.history ?? []).length > 1 && (
            <details className="mt-4 text-xs text-slate-500 print:hidden">
              <summary>고정 이력 {data.history!.length}건</summary>
              <ul className="mt-1 space-y-0.5">
                {data.history!.map((h) => <li key={h.briefingId}>{formatDate(h.pinnedAt?.slice(0, 10))} {h.pinnedByName}{h.note && ` — ${h.note.split('\n')[0]}`}</li>)}
              </ul>
            </details>
          )}
        </>
      )}

      {pinOpen && (
        <Modal title="브리핑 고정" subtitle="지금 내용을 검수본으로 저장합니다. 새로 투입된 사람에게 이 본이 먼저 보입니다." onClose={() => setPinOpen(false)}
          footer={
            <>
              <button type="button" onClick={() => setPinOpen(false)} className={secondaryButtonClass}>취소</button>
              <button type="button" disabled={pin.isPending} onClick={() => pin.mutate({ projectId, data: { note: note || undefined } })} className={primaryButtonClass}>고정</button>
            </>
          }>
          <label className="block text-xs text-slate-600">인수인계 메모 (선택)
            <textarea rows={5} value={note} onChange={(e) => setNote(e.target.value)} maxLength={4000}
              placeholder="예: 협력사 담당자와 먼저 인사, 2차 PoC 범위 결정 배경은 결정 로그 참고" className={inputClass} />
          </label>
          <ServerError message={pin.error ? toErrorMessage(pin.error) : null} />
        </Modal>
      )}
    </div>
  )
}
