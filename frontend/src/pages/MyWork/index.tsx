import { Link } from 'react-router-dom'
import { useMyWork } from '@/api/generated/my-work/my-work'
import type { MentionItem, PmRisk, WorkItem } from '@/api/generated/model'
import { displayDDay, formatDate } from '@/lib/date'

const STATUS_LABEL: Record<string, string> = {
  PENDING: '예정',
  IN_PROGRESS: '진행중',
  DONE: '완료',
}

function WorkRow({ item }: { item: WorkItem }) {
  return (
    <li className="flex items-center gap-3 px-4 py-3">
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-medium text-slate-800">{item.name}</p>
        <p className="mt-0.5 truncate text-xs text-slate-500">
          <Link to={`/projects/${item.projectId}/wbs`} className="hover:text-blue-600 hover:underline">
            {item.projectName}
          </Link>
          {item.processName && <> · {item.processName}</>}
        </p>
      </div>
      <span className="shrink-0 rounded bg-slate-100 px-2 py-0.5 text-xs text-slate-600">
        {STATUS_LABEL[item.status ?? ''] ?? item.status} · {item.progress ?? 0}%
      </span>
      <div className="w-28 shrink-0 text-right text-xs">
        <p className="text-slate-500">{formatDate(item.dueDate)}</p>
        {item.dDay != null && (
          <p className={`font-semibold ${item.delayed ? 'text-red-600' : 'text-blue-600'}`}>
            {item.delayed ? '지연 ' : ''}{displayDDay(item.dDay)}
          </p>
        )}
      </div>
    </li>
  )
}

function Section({ title, count, children, empty }: {
  title: string; count: number; children: React.ReactNode; empty: string
}) {
  return (
    <section className="rounded-xl border border-slate-200 bg-white shadow-sm">
      <h2 className="flex items-center gap-2 border-b border-slate-100 px-4 py-3 text-sm font-semibold text-slate-800">
        {title}
        <span className="rounded-full bg-slate-100 px-2 text-xs font-medium text-slate-600">{count}</span>
      </h2>
      {count === 0 ? <p className="px-4 py-6 text-center text-xs text-slate-400">{empty}</p> : children}
    </section>
  )
}

const SIGNAL = {
  DANGER: { label: '위험', cls: 'bg-red-50 text-red-700 border-red-200' },
  CAUTION: { label: '주의', cls: 'bg-orange-50 text-orange-700 border-orange-200' },
} as const

function RiskRow({ risk }: { risk: PmRisk }) {
  const s = SIGNAL[(risk.status ?? 'CAUTION') as keyof typeof SIGNAL] ?? SIGNAL.CAUTION
  return (
    <li className="px-4 py-3">
      <div className="flex items-center gap-2">
        <span className={`rounded-full border px-2 py-0.5 text-xs font-medium ${s.cls}`}>{s.label}</span>
        <Link to={`/projects/${risk.projectId}/home`} className="text-sm font-medium text-slate-800 hover:text-blue-600 hover:underline">
          {risk.projectName}
        </Link>
      </div>
      {(risk.reasons ?? []).length > 0 && (
        <ul className="mt-1 list-disc pl-5 text-xs text-slate-500">
          {(risk.reasons ?? []).map((r) => <li key={r}>{r}</li>)}
        </ul>
      )}
    </li>
  )
}

const TARGET_LABEL: Record<string, string> = { TASK: '업무', ISSUE: '이슈', DECISION: '결정' }

function MentionRow({ m }: { m: MentionItem }) {
  const to = m.targetType === 'TASK' ? `/projects/${m.projectId}/board` : `/projects/${m.projectId}/home`
  return (
    <li className="px-4 py-3">
      <p className="text-xs text-slate-500">
        <span className="font-medium text-slate-700">{m.authorName}</span> ·{' '}
        <Link to={to} className="hover:text-blue-600 hover:underline">{m.projectName}</Link> ·{' '}
        {TARGET_LABEL[m.targetType ?? ''] ?? m.targetType} {m.targetName}
      </p>
      <p className="mt-0.5 truncate text-sm text-slate-700">{m.excerpt}</p>
    </li>
  )
}

/** 내 업무: 여러 사업에서 나에게 배정된 업무, 7일 내 마감, 내가 PM인 사업의 위험 신호 (design 4.15) */
export function MyWorkPage() {
  const { data, isLoading, isError } = useMyWork()

  return (
    <div className="p-8">
      <div className="mb-6">
        <h1 className="text-xl font-bold text-slate-900">내 업무</h1>
        <p className="mt-1 text-sm text-slate-500">참여 중인 모든 사업에서 나에게 배정된 일과 확인할 사업을 모았습니다.</p>
      </div>

      {isLoading && (
        <div className="grid gap-4 lg:grid-cols-2">
          {[0, 1, 2].map((i) => <div key={i} className="h-40 animate-pulse rounded-xl bg-slate-100" />)}
        </div>
      )}
      {isError && <p className="text-sm text-red-600">내 업무를 불러오지 못했습니다.</p>}

      {data && (
        <div className="grid gap-4 lg:grid-cols-2">
          <Section title="7일 내 마감·지연" count={data.dueSoon?.length ?? 0} empty="급한 업무가 없습니다.">
            <ul className="divide-y divide-slate-100">
              {(data.dueSoon ?? []).map((w) => <WorkRow key={w.taskId} item={w} />)}
            </ul>
          </Section>
          <Section title="내가 PM인 사업의 위험 신호" count={data.pmRisks?.length ?? 0} empty="주의·위험 사업이 없습니다.">
            <ul className="divide-y divide-slate-100">
              {(data.pmRisks ?? []).map((r) => <RiskRow key={r.projectId} risk={r} />)}
            </ul>
          </Section>
          <div className="lg:col-span-2">
            <Section title="나를 멘션한 글 (14일)" count={data.mentions?.length ?? 0} empty="최근 멘션이 없습니다.">
              <ul className="divide-y divide-slate-100">
                {(data.mentions ?? []).map((m) => <MentionRow key={m.commentId} m={m} />)}
              </ul>
            </Section>
          </div>
          <div className="lg:col-span-2">
            <Section title="나에게 배정된 업무" count={data.assigned?.length ?? 0} empty="배정된 업무가 없습니다.">
              <ul className="divide-y divide-slate-100">
                {(data.assigned ?? []).map((w) => <WorkRow key={w.taskId} item={w} />)}
              </ul>
            </Section>
          </div>
        </div>
      )}
    </div>
  )
}
