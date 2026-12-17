import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import {
  useListWaCards, useListWaTransactions, useMatchWaTransaction, useRegisterWaCard, useSyncWa, useUnmatchWaTransaction,
  useUpdateWaCard,
} from '@/api/generated/wa/wa'
import { useListMembers } from '@/api/generated/member/member'
import type {
  ListWaTransactionsParams, WaCardResponse, WaStatusResponse, WaSyncResult, WaTxnListResponse, WaTxnResponse,
} from '@/api/generated/model'
import { formatDate } from '@/lib/date'
import { FormError, Modal, inputClass, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { DraftBadge, DraftModal, WaDraftSection } from './WaDraftPanel'

const WA_STATUS_LABEL: Record<string, string> = {
  PENDING: '결재 전', APPROVED: '결재완료', REJECTED: '반려', CANCELED: '취소',
}
const WA_STATUS_COLOR: Record<string, string> = {
  PENDING: 'bg-slate-100 text-slate-700', APPROVED: 'bg-green-100 text-green-800',
  REJECTED: 'bg-red-100 text-red-700', CANCELED: 'bg-amber-100 text-amber-800',
}

/** 집행 단계 (서버 계산, slice-wa.md §E) */
const STAGE_LABEL: Record<string, string> = {
  UNMATCHED: '미연결', PLANNED: '집행 예정', CONFIRMED: '집행 확정', EXCLUDED: '제외',
}
const STAGE_COLOR: Record<string, string> = {
  UNMATCHED: 'bg-amber-50 text-amber-800', PLANNED: 'bg-blue-50 text-blue-700',
  CONFIRMED: 'bg-green-50 text-green-800', EXCLUDED: 'bg-slate-100 text-slate-500',
}

/** 카드 결제는 금액이 작아 원 단위로 표시한다 (백만원 반올림이면 대부분 0) */
const won = (v: number | null | undefined) => (v == null ? '비공개' : `${v.toLocaleString('ko-KR')}원`)
const dateTime = (v: string | null | undefined) => {
  if (!v) return '—'
  const d = new Date(v)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}.${p(d.getMonth() + 1)}.${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

/**
 * 예산 화면 "법인카드" 탭 (slice-wa.md WA-a·WA-b): 카드 등록·해제(PM), 지금 가져오기(PM·소지자), 거래 목록,
 * 거래를 사업(정부사업은 비목)에 연결하고 적요·세목 입력. 미연결 거래는 PM은 전체, 소지자는 자기 카드만 보고,
 * 이 사업에 연결된 거래는 참여자 모두 본다. 증적 기안(WA-c1): PM이 결재완료 거래를 골라 그룹웨어에 기안한다.
 */
export function WaCardPanel({ projectId, status }: { projectId: number; status: WaStatusResponse }) {
  const queryClient = useQueryClient()
  const refresh = () => void queryClient.invalidateQueries({
    predicate: (q) => typeof q.queryKey[0] === 'string'
      && ['wa/', 'timeline', 'budget', 'grant', 'payments/', 'evidence'].some((s) => (q.queryKey[0] as string).startsWith(`/api/v1/projects/${projectId}/${s}`)),
  })
  const cards = useListWaCards(projectId)
  const [statusFilter, setStatusFilter] = useState('')
  const [matchFilter, setMatchFilter] = useState('')
  const listParams: ListWaTransactionsParams = {
    ...(statusFilter ? { status: statusFilter } : {}), ...(matchFilter ? { match: matchFilter } : {}),
  }
  const txns = useListWaTransactions(projectId, Object.keys(listParams).length ? listParams : undefined)
  const [editing, setEditing] = useState<WaTxnResponse | null>(null)
  const txnItems = txns.data?.items ?? []
  const sync = useSyncWa({ mutation: { onSuccess: refresh } })
  const [registering, setRegistering] = useState(false)
  const [deactivating, setDeactivating] = useState<WaCardResponse | null>(null)
  const update = useUpdateWaCard({ mutation: { onSuccess: () => { refresh(); setDeactivating(null) } } })
  const [selected, setSelected] = useState<number[]>([])
  const [drafting, setDrafting] = useState<number[] | null>(null)
  const selectable = status.canDraft ? txnItems.filter((t) => !t.draftBlock).map((t) => t.txnId!) : []
  const picked = selected.filter((id) => selectable.includes(id))
  const toggle = (id: number) => setSelected((s) => (s.includes(id) ? s.filter((x) => x !== id) : [...s, id]))

  return (
    <div className="flex flex-col gap-5">
      <section className="rounded-xl border border-slate-200 bg-white p-5">
        <div className="mb-3 flex flex-wrap items-center gap-2">
          <h2 className="mr-auto text-base font-semibold text-slate-900">등록 카드</h2>
          {status.canManageCards && (
            <button type="button" onClick={() => setRegistering(true)} className={secondaryButtonClass}>+ 카드 등록</button>
          )}
        </div>
        <p className="mb-3 text-xs text-slate-500">카드번호는 뒤 4자리만 저장합니다. 같은 뒤 4자리라도 소지자가 다르면 따로 등록합니다.</p>
        {cards.isLoading && <div className="h-16 animate-pulse rounded bg-slate-100" />}
        {cards.isError && <p className="text-sm text-red-600">{toErrorMessage(cards.error, '카드 목록을 불러오지 못했습니다.')}</p>}
        {cards.data && cards.data.length === 0 && <p className="text-sm text-slate-500">등록된 카드가 없습니다.</p>}
        {cards.data && cards.data.length > 0 && (
          <ul className="divide-y divide-slate-100">
            {cards.data.map((c) => (
              <li key={c.cardId} className="flex items-center gap-3 py-2 text-sm">
                <span className={`font-medium ${c.active ? 'text-slate-900' : 'text-slate-400 line-through'}`}>{c.label}</span>
                {!c.active && <span className="rounded-full bg-slate-100 px-2 py-0.5 text-xs text-slate-600">해제됨</span>}
                {status.canManageCards && (
                  <button type="button" className="ml-auto text-xs text-blue-700 hover:underline"
                    onClick={() => c.active ? setDeactivating(c) : update.mutate({ projectId, cardId: c.cardId!, data: { active: true } })}>
                    {c.active ? '해제' : '다시 사용'}
                  </button>
                )}
              </li>
            ))}
          </ul>
        )}
        {update.isError && !deactivating && <FormError message={toErrorMessage(update.error, '카드를 바꾸지 못했습니다.')} />}
      </section>

      <section className="rounded-xl border border-slate-200 bg-white p-5">
        <div className="mb-3 flex flex-wrap items-center gap-2">
          <h2 className="mr-auto text-base font-semibold text-slate-900">카드 사용 내역</h2>
          <select aria-label="연결" value={matchFilter} onChange={(e) => setMatchFilter(e.target.value)}
            className="rounded-md border border-slate-300 bg-white px-3 py-2 text-sm">
            <option value="">전체 연결</option>
            <option value="UNMATCHED">미연결</option>
            <option value="MATCHED">이 사업에 연결됨</option>
          </select>
          <select aria-label="WA 결재 상태" value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}
            className="rounded-md border border-slate-300 bg-white px-3 py-2 text-sm">
            <option value="">전체 상태</option>
            {Object.entries(WA_STATUS_LABEL).map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
          {status.canDraft && (
            <button type="button" disabled={picked.length === 0} onClick={() => setDrafting(picked)} className={secondaryButtonClass}>
              증적 기안{picked.length > 0 ? ` (${picked.length}건)` : ''}
            </button>
          )}
          {status.canSync && (
            <button type="button" disabled={sync.isPending} onClick={() => sync.mutate({ projectId })} className={primaryButtonClass}>
              {sync.isPending ? '가져오는 중…' : '지금 가져오기'}
            </button>
          )}
        </div>
        <p className="mb-3 text-xs text-slate-500">
          마지막 수집 {dateTime(status.lastSyncedAt)} · 매일 새벽 자동으로 받습니다. 결재는 WA에서 합니다.
          결재완료된 거래를 연결하면 집행 항목이 생겨 예산 합계에 들어가고, 결재 전 거래는 예정액으로 잡힙니다.
        </p>
        {sync.data && <SyncSummary result={sync.data} />}
        {sync.isError && <FormError message={toErrorMessage(sync.error, 'WA에서 가져오지 못했습니다.')} />}
        {txns.isLoading && <div className="h-24 animate-pulse rounded bg-slate-100" />}
        {txns.isError && <p className="text-sm text-red-600">{toErrorMessage(txns.error, '사용 내역을 불러오지 못했습니다.')}</p>}
        {txns.data?.limitedView && (
          <p className="mb-3 rounded-lg border border-blue-100 bg-blue-50 px-4 py-2.5 text-sm text-blue-800">
            이 사업에 연결된 거래는 모두 보이고, 아직 연결되지 않은 거래는 PM은 전체, 카드 소지자는 자기 카드 내역만 봅니다.
          </p>
        )}
        {txns.data && txnItems.length === 0 && <p className="text-sm text-slate-500">표시할 사용 내역이 없습니다.</p>}
        {txnItems.length > 0 && (
          <table className="w-full text-sm">
            <thead>
              <tr className="border-b border-slate-200 text-left text-xs text-slate-500">
                {status.canDraft && <th className="w-8 py-2"><span className="sr-only">기안 선택</span></th>}
                <th className="py-2 font-medium">사용일</th>
                <th className="py-2 font-medium">카드</th>
                <th className="py-2 font-medium">가맹점</th>
                <th className="py-2 text-right font-medium">금액</th>
                <th className="py-2 pl-4 font-medium">WA 상태</th>
                <th className="py-2 font-medium">집행 단계 · 연결</th>
                <th className="py-2"><span className="sr-only">입력</span></th>
              </tr>
            </thead>
            <tbody>
              {txnItems.map((t) => (
                <tr key={t.txnId} className="border-b border-slate-100 align-top">
                  {status.canDraft && (
                    <td className="py-2">
                      <input type="checkbox" aria-label={`${t.merchant} 기안 선택`} disabled={!!t.draftBlock}
                        title={t.draftBlock ?? '증적 기안에 넣기'} checked={picked.includes(t.txnId!)} onChange={() => toggle(t.txnId!)} />
                    </td>
                  )}
                  <td className="py-2 text-slate-700">{formatDate(t.usedOn)}</td>
                  <td className="py-2 text-slate-700">{t.cardLabel}</td>
                  <td className="py-2 text-slate-900">
                    {t.merchant}
                    {t.accountName && <p className="text-xs text-slate-500">{t.accountName}</p>}
                  </td>
                  <td className="py-2 text-right tabular-nums">{won(t.amount)}</td>
                  <td className="py-2 pl-4">
                    <span className={`rounded-full px-2 py-0.5 text-xs font-medium ${WA_STATUS_COLOR[t.waStatus ?? ''] ?? ''}`}>
                      {WA_STATUS_LABEL[t.waStatus ?? ''] ?? t.waStatus}
                    </span>
                  </td>
                  <td className="py-2">
                    <span className={`rounded-full px-2 py-0.5 text-xs font-medium ${STAGE_COLOR[t.stage ?? ''] ?? ''}`}>
                      {STAGE_LABEL[t.stage ?? ''] ?? t.stage}
                    </span>
                    {t.draftStatus && <span className="ml-1"><DraftBadge status={t.draftStatus} /></span>}
                    {t.matched && (
                      <p className="mt-1 text-xs text-slate-600">
                        {t.budgetLineName ?? '사업'}{t.subItem ? ` · ${t.subItem}` : ''}{t.summary ? ` · ${t.summary}` : ''}
                      </p>
                    )}
                  </td>
                  <td className="py-2 text-right">
                    {t.canEdit && (
                      <button type="button" onClick={() => setEditing(t)} className="text-xs text-blue-700 hover:underline">
                        {t.matched ? '수정' : '연결'}
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>

      {status.enabled && <WaDraftSection projectId={projectId} onChanged={refresh} />}

      {drafting && (
        <DraftModal projectId={projectId} txnIds={drafting} onClose={() => { setDrafting(null); setSelected([]) }} onChanged={refresh} />
      )}
      {editing && txns.data && (
        <MatchModal projectId={projectId} txn={editing} list={txns.data} onClose={() => setEditing(null)}
          onSaved={() => { refresh(); setEditing(null) }} />
      )}
      {registering && <RegisterCardModal projectId={projectId} onClose={() => setRegistering(false)} onSaved={() => { refresh(); setRegistering(false) }} />}
      {deactivating && (
        <DeactivateModal card={deactivating} isPending={update.isPending} error={update.isError ? toErrorMessage(update.error, '해제하지 못했습니다.') : null}
          onClose={() => { update.reset(); setDeactivating(null) }}
          onConfirm={(reason) => update.mutate({ projectId, cardId: deactivating.cardId!, data: { active: false, reason } })} />
      )}
    </div>
  )
}

function SyncSummary({ result }: { result: WaSyncResult }) {
  return (
    <p role="status" className="mb-3 rounded-lg border border-green-100 bg-green-50 px-4 py-2.5 text-sm text-green-800">
      카드 {result.cards}장에서 {result.fetched}건을 받아 새로 {result.created}건, 바뀐 {result.updated}건을 반영했습니다.
      {(result.skippedHolder ?? 0) > 0 && ` 등록한 소지자의 거래가 아닌 ${result.skippedHolder}건은 건너뛰었습니다.`}
      {(result.unknownStatus ?? 0) > 0 && ` 알 수 없는 결재 상태 ${result.unknownStatus}건은 건너뛰었습니다(관리자 문의).`}
      {(result.skippedCurrency ?? 0) > 0 && ` 원화가 아닌 거래 ${result.skippedCurrency}건은 가져오지 않았습니다.`}
    </p>
  )
}

function RegisterCardModal({ projectId, onClose, onSaved }: { projectId: number; onClose: () => void; onSaved: () => void }) {
  const members = useListMembers(projectId)
  const register = useRegisterWaCard({ mutation: { onSuccess: onSaved } })
  const [last4, setLast4] = useState('')
  const [holder, setHolder] = useState('')
  const [sharedName, setSharedName] = useState('')
  const [alias, setAlias] = useState('')
  const [touched, setTouched] = useState(false)
  const shared = holder === 'SHARED'
  const invalid = !/^\d{4}$/.test(last4) ? '카드번호 뒤 4자리(숫자)를 입력하세요'
    : !holder ? '소지자를 고르세요'
      : shared && !sharedName.trim() ? '공용 카드 이름을 입력하세요' : null
  const active = (members.data ?? []).filter((m) => m.active && m.employmentStatus === 'ACTIVE')
  const unique = active.filter((m, i) => active.findIndex((x) => x.userId === m.userId) === i)
  const submit = () => {
    setTouched(true)
    if (invalid) return
    register.mutate({ projectId, data: {
      last4, alias: alias.trim() || undefined,
      ...(shared ? { holderName: sharedName.trim() } : { holderUserId: Number(holder) }),
    } })
  }
  return (
    <Modal title="법인카드 등록" subtitle="카드번호 전체는 입력하지 않습니다" onClose={onClose}
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" onClick={submit} disabled={register.isPending} className={primaryButtonClass}>등록</button>
      </>}>
      <div className="space-y-3 px-6 py-5">
        <label className="block text-sm font-medium text-gray-700">카드번호 뒤 4자리 <span className="text-red-500">*</span>
          <input value={last4} maxLength={4} inputMode="numeric" onChange={(e) => setLast4(e.target.value.replace(/\D/g, ''))} className={inputClass} />
        </label>
        <label className="block text-sm font-medium text-gray-700">소지자 <span className="text-red-500">*</span>
          <select value={holder} onChange={(e) => setHolder(e.target.value)} className={inputClass}>
            <option value="">선택</option>
            {unique.map((m) => <option key={m.userId} value={m.userId}>{m.displayName} ({m.deptName})</option>)}
            <option value="SHARED">공용 카드 (소지자 없음)</option>
          </select>
        </label>
        {shared && (
          <label className="block text-sm font-medium text-gray-700">공용 카드 이름 <span className="text-red-500">*</span>
            <input value={sharedName} onChange={(e) => setSharedName(e.target.value)} className={inputClass} />
          </label>
        )}
        <label className="block text-sm font-medium text-gray-700">별칭
          <input value={alias} placeholder="예: 연구장비 구매용" onChange={(e) => setAlias(e.target.value)} className={inputClass} />
        </label>
        <FormError message={touched ? invalid : null} />
        {register.isError && <FormError message={toErrorMessage(register.error, '등록하지 못했습니다.')} />}
      </div>
    </Modal>
  )
}

function DeactivateModal({ card, isPending, error, onClose, onConfirm }: {
  card: WaCardResponse; isPending: boolean; error: string | null; onClose: () => void; onConfirm: (reason: string) => void
}) {
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  return (
    <Modal title="법인카드 해제" subtitle={card.label} onClose={onClose}
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" disabled={isPending} onClick={() => { setTouched(true); if (reason.trim()) onConfirm(reason.trim()) }}
          className={primaryButtonClass}>해제</button>
      </>}>
      <div className="space-y-3 px-6 py-5">
        <p className="text-sm text-slate-700">해제하면 이 카드의 내역을 더 가져오지 않고 목록에서도 빠집니다. 사유는 타임라인에 남습니다.</p>
        <label className="block text-sm font-medium text-gray-700">해제 사유 <span className="text-red-500">*</span>
          <textarea rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
        </label>
        <FormError message={touched && !reason.trim() ? '사유를 입력하세요' : error} />
      </div>
    </Modal>
  )
}

/** 거래 연결(매칭)·적요·세목 입력, 연결 해제 (slice-wa.md WA-b) */
function MatchModal({ projectId, txn, list, onClose, onSaved }: {
  projectId: number; txn: WaTxnResponse; list: WaTxnListResponse; onClose: () => void; onSaved: () => void
}) {
  const match = useMatchWaTransaction({ mutation: { onSuccess: onSaved } })
  const unmatch = useUnmatchWaTransaction({ mutation: { onSuccess: onSaved } })
  const needsLine = !!list.needsBudgetLine
  const lineOptions = list.budgetLines ?? []
  const [lineId, setLineId] = useState(txn.budgetLineId != null ? String(txn.budgetLineId) : '')
  const [summary, setSummary] = useState(txn.summary ?? '')
  const [subItem, setSubItem] = useState(txn.subItem ?? '')
  const [unmatching, setUnmatching] = useState(false)
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const hasPayment = txn.paymentId != null
  const invalid = needsLine && !lineId ? '비목을 고르세요'
    : summary.trim().length > 200 ? '적요는 200자 이내입니다'
      : subItem.trim().length > 50 ? '세목은 50자 이내입니다' : null
  const save = () => {
    setTouched(true)
    if (invalid) return
    match.mutate({ projectId, txnId: txn.txnId!, data: {
      ...(lineId ? { budgetLineId: Number(lineId) } : {}),
      ...(summary.trim() ? { summary: summary.trim() } : {}),
      ...(subItem.trim() ? { subItem: subItem.trim() } : {}),
    } })
  }
  const doUnmatch = () => {
    setTouched(true)
    if (hasPayment && !reason.trim()) return
    unmatch.mutate({ projectId, txnId: txn.txnId!, data: reason.trim() ? { reason: reason.trim() } : {} })
  }
  const pending = match.isPending || unmatch.isPending
  return (
    <Modal title={txn.matched ? '거래 연결 수정' : '거래를 이 사업에 연결'} subtitle={`${formatDate(txn.usedOn)} · ${txn.merchant} · ${won(txn.amount)}`}
      onClose={onClose}
      footer={unmatching ? <>
        <button type="button" onClick={() => setUnmatching(false)} className={secondaryButtonClass}>돌아가기</button>
        <button type="button" disabled={pending} onClick={doUnmatch} className={primaryButtonClass}>연결 해제</button>
      </> : <>
        {txn.matched && (
          <button type="button" onClick={() => { setTouched(false); setUnmatching(true) }} className="mr-auto text-sm text-red-600 hover:underline">
            연결 해제
          </button>
        )}
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" disabled={pending} onClick={save} className={primaryButtonClass}>저장</button>
      </>}>
      <div className="space-y-3 px-6 py-5">
        {unmatching ? (
          <>
            <p className="text-sm text-slate-700">
              {hasPayment
                ? '이 거래로 만든 집행 항목이 지워지고 예산 합계에서 빠집니다. 다른 사업에 연결하려면 먼저 여기서 해제하세요.'
                : '이 사업과의 연결을 풉니다. 적요·세목은 남습니다.'}
            </p>
            <label className="block text-sm font-medium text-gray-700">해제 사유 {hasPayment && <span className="text-red-500">*</span>}
              <textarea rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
            </label>
            <FormError message={touched && hasPayment && !reason.trim() ? '사유를 입력하세요' : null} />
            {unmatch.isError && <FormError message={toErrorMessage(unmatch.error, '연결을 해제하지 못했습니다.')} />}
          </>
        ) : (
          <>
            <p className="text-xs text-slate-500">
              {txn.cardLabel} · WA {WA_STATUS_LABEL[txn.waStatus ?? ''] ?? txn.waStatus}
              {txn.accountName ? ` · 계정과목 ${txn.accountName}` : ''}
            </p>
            {txn.sapSummary && <p className="rounded bg-slate-50 px-3 py-2 text-xs text-slate-600">SAP 적요: {txn.sapSummary}</p>}
            {needsLine ? (
              <label className="block text-sm font-medium text-gray-700">비목 <span className="text-red-500">*</span>
                <select value={lineId} onChange={(e) => setLineId(e.target.value)} className={inputClass}>
                  <option value="">선택</option>
                  {lineOptions.map((l) => <option key={l.lineId} value={String(l.lineId)}>{l.name}</option>)}
                </select>
                {lineOptions.length === 0 && <span className="mt-1 block text-xs text-amber-700">협약·비목을 먼저 등록해야 연결할 수 있습니다.</span>}
              </label>
            ) : (
              <p className="text-sm text-slate-700">사내 사업은 비목 없이 사업에 연결합니다.</p>
            )}
            <label className="block text-sm font-medium text-gray-700">적요
              <textarea rows={2} value={summary} maxLength={200} onChange={(e) => setSummary(e.target.value)} className={inputClass} />
            </label>
            <label className="block text-sm font-medium text-gray-700">세목
              <input value={subItem} maxLength={50} list="wa-sub-items" placeholder="예: 시약" onChange={(e) => setSubItem(e.target.value)}
                className={inputClass} />
              <datalist id="wa-sub-items">
                {(list.subItemSuggestions ?? []).map((v) => <option key={v} value={v} />)}
              </datalist>
            </label>
            {txn.waStatus === 'APPROVED' && !hasPayment && (
              <p className="text-xs text-slate-500">결재완료 거래라 연결하면 집행 항목이 만들어집니다.</p>
            )}
            <FormError message={touched ? invalid : null} />
            {match.isError && <FormError message={toErrorMessage(match.error, '저장하지 못했습니다.')} />}
          </>
        )}
      </div>
    </Modal>
  )
}
