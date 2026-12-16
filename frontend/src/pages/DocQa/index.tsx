import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { ask, getStatusQueryKey, reindex } from '@/api/generated/doc-qa/doc-qa'
import type { Action, AskItem, AskResponse, Choice, Passage } from '@/api/generated/model'
import { useGetHome } from '@/api/generated/project/project'
import { EmptyState } from '@/components/EmptyState'
import { askErrorMessage, highlightSegments, itemLink, STATUS_LABEL, STATUS_TONE, useDocQaStatus } from '@/features/docqa/docqa'
import { toErrorMessage } from '@/lib/api-error'
import { FileViewer } from '@/pages/NasFiles/FileViewer'
import type { NasFileInfo } from '@/pages/NasFiles/types'
import { ProblemFilesModal } from './ProblemFilesModal'

const MAX_LEN = 300
const NOTICE = '챗봇은 등록된 데이터와 파일 본문에서 찾아 보여 줍니다. 판단은 원본을 확인하세요.'

/** 대화 한 턴. 화면에만 있고 저장하지 않는다 (Q-6) */
interface Turn {
  id: number
  question: string
  answer?: AskResponse
  error?: string
}

/**
 * 증적 챗봇 (slice-evidence-qa.md §G, 결정 U-5·U-6·W-1·W-2).
 * 규칙 응답(문장 + 목록 카드)과 본문 검색(근거 문단 카드)을 보여 주고, 되묻기·이어 묻기는 버튼의 행동을 그대로 보낸다.
 */
export function DocQaPage() {
  const { projectId } = useParams<{ projectId: string }>()
  const pid = Number(projectId)
  const [params] = useSearchParams()
  const qc = useQueryClient()

  const { data: home } = useGetHome(pid, { query: { retry: false } })
  const secret = home?.securityLevel === 'SECRET'
  const { data: status, isLoading: statusLoading, isError: statusError } = useDocQaStatus(pid, { secret, enabled: !!home })

  const [turns, setTurns] = useState<Turn[]>([])
  // ?q=는 입력 칸에 채우기만 한다 (W-1: 들어오자마자 보내지 않는다)
  const [input, setInput] = useState(params.get('q') ?? '')
  const [viewing, setViewing] = useState<NasFileInfo | null>(null)
  const [showProblems, setShowProblems] = useState(false)
  const [reindexMsg, setReindexMsg] = useState<string | null>(null)
  const nextId = useRef(1)
  const bottom = useRef<HTMLDivElement>(null)

  const askMut = useMutation({ mutationFn: (v: { question: string; action?: Action }) => ask(pid, v) })
  const reindexMut = useMutation({
    mutationFn: () => reindex(pid),
    onSuccess: () => {
      setReindexMsg('다시 색인을 요청했습니다. 파일이 많으면 몇 분 걸립니다.')
      void qc.invalidateQueries({ queryKey: getStatusQueryKey(pid) })
    },
    onError: (e) => setReindexMsg(toErrorMessage(e, '다시 색인을 요청하지 못했습니다.')),
  })

  useEffect(() => {
    bottom.current?.scrollIntoView?.({ block: 'end' })
  }, [turns])

  const send = (question: string, action?: Action) => {
    const q = question.trim().slice(0, MAX_LEN)
    if (!q || askMut.isPending) return
    const id = nextId.current++
    setTurns((t) => [...t, { id, question: q }])
    askMut.mutate({ question: q, action }, {
      onSuccess: (answer) => setTurns((t) => t.map((x) => (x.id === id ? { ...x, answer } : x))),
      onError: (e) => setTurns((t) => t.map((x) => (x.id === id ? { ...x, error: askErrorMessage(e) } : x))),
    })
  }

  const press = (c: Choice) => send(c.label ?? c.action?.q ?? '', c.action)

  const openFile = (fileKey: string, name: string, path?: string) =>
    setViewing({ name, fileKey, size: 0, lastModified: '', extension: name.includes('.') ? name.split('.').pop()!.toLowerCase() : '', path: path ?? '' })

  const header = (
    <div className="border-b border-slate-200 bg-white px-6 py-4">
      <h1 className="text-lg font-semibold text-slate-900">증적 챗봇</h1>
      <p className="mt-0.5 text-xs text-slate-500">{home?.name}</p>
    </div>
  )

  if (secret) {
    return <div className="flex h-screen flex-col">{header}<div className="p-6"><EmptyState message="기밀 사업은 증적 챗봇을 쓸 수 없습니다. 색인도 하지 않습니다." /></div></div>
  }
  if (statusLoading || !home) {
    return <div className="flex h-screen flex-col">{header}<div className="p-6"><div className="h-24 animate-pulse rounded-lg bg-slate-100" /></div></div>
  }
  if (statusError || !status) {
    return <div className="flex h-screen flex-col">{header}<div className="p-6"><p className="text-sm text-red-600">챗봇 현황을 불러오지 못했습니다.</p></div></div>
  }
  if (!status.enabled) {
    return <div className="flex h-screen flex-col">{header}<div className="p-6"><EmptyState message="증적 챗봇이 꺼져 있습니다. 관리자에게 문의하세요." /></div></div>
  }

  return (
    <div className="flex h-screen flex-col">
      {header}

      <div className="flex-1 overflow-y-auto bg-slate-50 px-6 py-5">
        <div className="mx-auto max-w-3xl space-y-5">
          <p className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800" role="note">{NOTICE}</p>

          {turns.length === 0 && (
            <section aria-label="추천 질문" className="rounded-xl border border-slate-200 bg-white p-5">
              <p className="text-sm text-slate-800">무엇을 찾을까요? 증빙·기한·집행 현황을 묻거나, 파일에 적힌 내용을 찾을 수 있습니다.</p>
              <div className="mt-3 flex flex-wrap gap-2">
                {(status.suggestions ?? []).map((s) => (
                  <button key={s} type="button" onClick={() => send(s)}
                    className="rounded-full border border-blue-200 bg-blue-50 px-3 py-1 text-xs text-blue-700 hover:bg-blue-100">{s}</button>
                ))}
              </div>
            </section>
          )}

          {turns.map((t) => (
            <div key={t.id} className="space-y-2">
              <div className="flex justify-end">
                <p className="max-w-[80%] rounded-2xl rounded-br-sm bg-blue-600 px-4 py-2 text-sm text-white">{t.question}</p>
              </div>
              {t.error && <p role="alert" className="max-w-[90%] rounded-2xl rounded-bl-sm bg-red-50 px-4 py-2 text-sm text-red-700">{t.error}</p>}
              {!t.error && !t.answer && <p className="text-xs text-slate-400">찾는 중…</p>}
              {t.answer && (
                <Answer projectId={pid} answer={t.answer} onPress={press} onOpen={openFile} disabled={askMut.isPending} />
              )}
            </div>
          ))}
          <div ref={bottom} />
        </div>
      </div>

      <form className="border-t border-slate-200 bg-white px-6 py-3"
        onSubmit={(e) => { e.preventDefault(); send(input); setInput('') }}>
        <div className="mx-auto flex max-w-3xl gap-2">
          <input aria-label="질문" value={input} maxLength={MAX_LEN} onChange={(e) => setInput(e.target.value)}
            placeholder='예: "선금 세금계산서 어디 있어?", "다음 보고 기한 언제야?"'
            className="flex-1 rounded-lg border border-slate-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-blue-500" />
          <button type="submit" disabled={!input.trim() || askMut.isPending}
            className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white hover:bg-blue-700 disabled:opacity-50">묻기</button>
        </div>
        <div className="mx-auto mt-2 flex max-w-3xl flex-wrap items-center gap-x-3 gap-y-1 text-xs text-slate-500" aria-label="색인 현황">
          {status.reasonDisabled === 'NO_FOLDER' ? (
            <span>등록된 폴더가 없어 찾을 파일이 없습니다. <Link to={`/projects/${pid}/files`} className="text-blue-600 underline">증적 파일</Link>에서 폴더를 등록하세요.</span>
          ) : (
            <span>
              색인 {status.indexed ?? 0} · 대기 {status.pending ?? 0} · 실패 {status.failed ?? 0} · 건너뜀 {status.skipped ?? 0}
              {status.lastIndexedAt && ` · 마지막 색인 ${status.lastIndexedAt.replace('T', ' ').slice(0, 16)}`}
            </span>
          )}
          {status.canReindex && (
            <>
              <button type="button" onClick={() => setShowProblems(true)} className="text-blue-600 hover:underline">실패·건너뜀 목록</button>
              <button type="button" disabled={reindexMut.isPending}
                onClick={() => { if (confirm('이 사업의 파일을 모두 다시 색인할까요? 파일이 많으면 몇 분 걸립니다.')) reindexMut.mutate() }}
                className="text-blue-600 hover:underline disabled:opacity-50">다시 색인</button>
            </>
          )}
          {reindexMsg && <span role="status" className="text-slate-700">{reindexMsg}</span>}
        </div>
      </form>

      {showProblems && <ProblemFilesModal projectId={pid} onClose={() => setShowProblems(false)} />}
      {viewing && <FileViewer file={viewing} onClose={() => setViewing(null)} />}
    </div>
  )
}

function Answer({ projectId, answer, onPress, onOpen, disabled }: {
  projectId: number
  answer: AskResponse
  onPress: (c: Choice) => void
  onOpen: (fileKey: string, name: string, path?: string) => void
  disabled: boolean
}) {
  const items = answer.items ?? []
  const passages = answer.passages ?? []
  return (
    <div className="max-w-[90%] space-y-2 rounded-2xl rounded-bl-sm border border-slate-200 bg-white px-4 py-3">
      <p className="text-sm text-slate-900">{answer.message}</p>

      {items.length > 0 && (
        <ul className="divide-y divide-slate-100 rounded-lg border border-slate-100">
          {items.map((it, i) => <ItemRow key={`${it.kind}-${it.refId}-${i}`} projectId={projectId} item={it} onOpen={onOpen} />)}
        </ul>
      )}

      {passages.length > 0 && (
        <div className="space-y-2">
          {passages.map((p, i) => <PassageCard key={`${p.fileKey}-${i}`} passage={p} onOpen={onOpen} />)}
        </div>
      )}

      {passages.length > 0 && (answer.excludedSensitive ?? 0) > 0 && (
        <p className="text-xs text-slate-500">금액 권한이 필요한 자료 {answer.excludedSensitive}건은 제외했습니다.</p>
      )}

      {(answer.choices ?? []).length > 0 && (
        <div className="flex flex-wrap gap-2" aria-label="후보">
          {answer.choices!.map((c, i) => (
            <button key={i} type="button" disabled={disabled} onClick={() => onPress(c)}
              className="rounded-full border border-blue-300 bg-white px-3 py-1 text-xs text-blue-700 hover:bg-blue-50 disabled:opacity-50">{c.label}</button>
          ))}
        </div>
      )}

      {(answer.followUps ?? []).length > 0 && (
        <div className="flex flex-wrap gap-2 border-t border-slate-100 pt-2" aria-label="이어 묻기">
          {answer.followUps!.map((c, i) => (
            <button key={i} type="button" disabled={disabled} onClick={() => onPress(c)}
              className="rounded-full bg-slate-100 px-3 py-1 text-xs text-slate-700 hover:bg-slate-200 disabled:opacity-50">{c.label}</button>
          ))}
        </div>
      )}
    </div>
  )
}

function ItemRow({ projectId, item, onOpen }: { projectId: number; item: AskItem; onOpen: (fileKey: string, name: string, path?: string) => void }) {
  const link = itemLink(projectId, item)
  const badge = item.status ? (
    <span className={`shrink-0 rounded px-1.5 py-0.5 text-[11px] font-medium ${STATUS_TONE[item.status] ?? 'bg-slate-100 text-slate-600'}`}>
      {STATUS_LABEL[item.status] ?? item.status}
    </span>
  ) : null
  let title: React.ReactNode = <span className="text-slate-900">{item.label}</span>
  if (item.kind === 'FILE' && item.fileKey) {
    title = <button type="button" onClick={() => onOpen(item.fileKey!, item.label ?? '', item.path)} className="text-left text-blue-700 hover:underline">📄 {item.label}</button>
  } else if (item.kind === 'FILE' && item.url) {
    title = <a href={item.url} target="_blank" rel="noreferrer" className="text-blue-700 hover:underline">🔗 {item.label}</a>
  } else if (link) {
    title = <Link to={link} className="text-slate-900 hover:text-blue-700 hover:underline">{item.label}</Link>
  }
  return (
    <li className={`flex items-start gap-2 px-3 py-2 text-sm ${item.kind === 'FILE' ? 'pl-6' : ''}`}>
      {badge}
      <div className="min-w-0">
        {title}
        {item.sub && item.kind !== 'FILE' && <p className="text-xs text-slate-500">{item.sub}</p>}
      </div>
    </li>
  )
}

function PassageCard({ passage, onOpen }: { passage: Passage; onOpen: (fileKey: string, name: string, path?: string) => void }) {
  const segments = highlightSegments(passage.text ?? '', passage.matches)
  return (
    <article className="rounded-lg border border-slate-200 bg-slate-50 p-3">
      <div className="flex items-center justify-between gap-2">
        <p className="truncate text-xs font-medium text-slate-700" title={passage.path}>
          {passage.fileName}{passage.locator && <span className="ml-1 text-slate-400">{passage.locator}</span>}
        </p>
        {passage.fileKey && (
          <button type="button" onClick={() => onOpen(passage.fileKey!, passage.fileName ?? '', passage.path)}
            className="shrink-0 text-xs text-blue-600 hover:underline">원본 보기</button>
        )}
      </div>
      <p className="mt-1 whitespace-pre-wrap text-sm leading-relaxed text-slate-800">
        {segments.map((s, i) => (s.hit ? <mark key={i} className="rounded bg-yellow-200 px-0.5">{s.text}</mark> : <span key={i}>{s.text}</span>))}
      </p>
    </article>
  )
}
