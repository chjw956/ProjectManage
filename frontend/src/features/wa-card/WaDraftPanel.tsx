import { useEffect, useRef, useState } from 'react'
import {
  getWaDraftSendInfo, useCancelWaDraft, useCreateWaDraft, useDecideWaDraft, useListWaDrafts, useMarkWaDraftSent,
  usePreviewWaDraft,
} from '@/api/generated/wa/wa'
import type { WaDraftResponse, WaDraftSendInfo } from '@/api/generated/model'
import { formatDate } from '@/lib/date'
import { FormError, Modal, inputClass, primaryButtonClass, secondaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { sendGroupwareDraft } from './groupwareDraft'

/** 증적 기안 상태 (slice-wa.md 결정 C-28) */
const DRAFT_STATUS_LABEL: Record<string, string> = {
  PENDING: '올렸는지 확인 필요', DRAFTED: '기안됨', APPROVED: '결재완료', REJECTED: '반려', CANCELED: '취소',
}
const DRAFT_STATUS_COLOR: Record<string, string> = {
  PENDING: 'bg-amber-100 text-amber-800', DRAFTED: 'bg-blue-100 text-blue-800', APPROVED: 'bg-green-100 text-green-800',
  REJECTED: 'bg-red-100 text-red-700', CANCELED: 'bg-slate-100 text-slate-600',
}

export function DraftBadge({ status }: { status?: string | null }) {
  if (!status) return null
  return (
    <span className={`rounded-full px-2 py-0.5 text-xs font-medium ${DRAFT_STATUS_COLOR[status] ?? ''}`}>
      증적 {DRAFT_STATUS_LABEL[status] ?? status}
    </span>
  )
}

/**
 * 증적 기안 목록 (slice-wa.md §F-5). 결재 결과는 그룹웨어에서 받아올 수 없어 PM이 표시한다 (C-29).
 */
export function WaDraftSection({ projectId, onChanged }: { projectId: number; onChanged: () => void }) {
  const drafts = useListWaDrafts(projectId)
  const [resuming, setResuming] = useState<WaDraftResponse | null>(null)
  const [deciding, setDeciding] = useState<{ draft: WaDraftResponse; decision: 'APPROVED' | 'REJECTED' } | null>(null)
  const [numbering, setNumbering] = useState<WaDraftResponse | null>(null)
  const items = drafts.data ?? []

  return (
    <section className="rounded-xl border border-slate-200 bg-white p-5">
      <h2 className="mb-1 text-base font-semibold text-slate-900">증적 기안</h2>
      <p className="mb-3 text-xs text-slate-500">
        결재완료된 거래를 골라 그룹웨어에 증적 결재 문서를 올립니다. 결재 결과는 그룹웨어에서 확인한 뒤 여기서 표시합니다.
      </p>
      {drafts.isLoading && <div className="h-12 animate-pulse rounded bg-slate-100" />}
      {drafts.isError && <p className="text-sm text-red-600">{toErrorMessage(drafts.error, '기안 목록을 불러오지 못했습니다.')}</p>}
      {drafts.data && items.length === 0 && <p className="text-sm text-slate-500">아직 올린 증적 기안이 없습니다.</p>}
      {items.length > 0 && (
        <ul className="divide-y divide-slate-100">
          {items.map((d) => (
            <li key={d.draftId} className="flex flex-wrap items-start gap-3 py-2.5 text-sm">
              <div className="min-w-0 flex-1">
                <div className="flex flex-wrap items-center gap-2">
                  <DraftBadge status={d.status} />
                  <span className="text-slate-900">거래 {d.txnCount}건</span>
                  {d.waDraftNo && <span className="text-xs text-slate-600">문서 {d.waDraftNo}</span>}
                  <span className="text-xs text-slate-500">
                    {d.drafterName} · {formatDate(d.createdAt?.slice(0, 10))}{d.sentVia === 'MANUAL' ? ' · 직접 기안' : ''}
                  </span>
                </div>
                <p className="mt-0.5 truncate text-xs text-slate-500">
                  {(d.txns ?? []).map((t) => `${formatDate(t.usedOn)} ${t.merchant}`).join(', ')}
                </p>
                {d.decidedReason && <p className="mt-0.5 text-xs text-slate-600">사유: {d.decidedReason}</p>}
              </div>
              {d.canAct && (
                <div className="flex shrink-0 gap-3 text-xs">
                  {d.status === 'PENDING' && (
                    <button type="button" className="text-blue-700 hover:underline" onClick={() => setResuming(d)}>이어서 처리</button>
                  )}
                  {(d.status === 'DRAFTED' || d.status === 'APPROVED') && !d.waDraftNo && (
                    <button type="button" className="text-blue-700 hover:underline" onClick={() => setNumbering(d)}>문서 번호</button>
                  )}
                  {d.status === 'DRAFTED' && (
                    <>
                      <button type="button" className="text-blue-700 hover:underline"
                        onClick={() => setDeciding({ draft: d, decision: 'APPROVED' })}>결재완료</button>
                      <button type="button" className="text-red-600 hover:underline"
                        onClick={() => setDeciding({ draft: d, decision: 'REJECTED' })}>반려</button>
                    </>
                  )}
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      {resuming && (
        <DraftModal projectId={projectId} resumeDraftId={resuming.draftId!} onClose={() => setResuming(null)}
          onChanged={onChanged} />
      )}
      {deciding && (
        <DecisionModal projectId={projectId} draft={deciding.draft} decision={deciding.decision}
          onClose={() => setDeciding(null)} onDone={() => { onChanged(); setDeciding(null) }} />
      )}
      {numbering && (
        <DocNoModal projectId={projectId} draft={numbering} onClose={() => setNumbering(null)}
          onDone={() => { onChanged(); setNumbering(null) }} />
      )}
    </section>
  )
}

type Phase = 'preview' | 'sending' | 'sent' | 'manual'

/**
 * 증적 기안 창: 미리보기 → 기안(예약) → 브라우저가 그룹웨어로 보냄 → 결과 (C-26).
 * 보내기가 실패하거나 주소가 없으면 HTML 복사 → 직접 기안 → 문서 번호 입력, 또는 취소.
 * {@code resumeDraftId}가 있으면 예약 상태로 남은 기안을 이어서 처리한다.
 */
export function DraftModal({ projectId, txnIds, resumeDraftId, onClose, onChanged }: {
  projectId: number; txnIds?: number[]; resumeDraftId?: number; onClose: () => void; onChanged: () => void
}) {
  const preview = usePreviewWaDraft()
  const create = useCreateWaDraft()
  const markSent = useMarkWaDraftSent()
  const cancel = useCancelWaDraft()
  const [phase, setPhase] = useState<Phase>(resumeDraftId ? 'manual' : 'preview')
  const [info, setInfo] = useState<WaDraftSendInfo | null>(null)
  const [loadError, setLoadError] = useState<string | null>(null)
  const [sendError, setSendError] = useState<string | null>(null)
  const [docNo, setDocNo] = useState('')
  const [cancelling, setCancelling] = useState(false)
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const [copied, setCopied] = useState(false)
  const started = useRef(false)

  useEffect(() => {
    if (started.current) return
    started.current = true
    if (resumeDraftId) {
      getWaDraftSendInfo(projectId, resumeDraftId).then(setInfo)
        .catch((e: unknown) => setLoadError(toErrorMessage(e, '기안 내용을 불러오지 못했습니다.')))
    } else if (txnIds) {
      preview.mutate({ projectId, data: { txnIds } })
    }
  }, [projectId, resumeDraftId, txnIds, preview])

  const draftId = info?.draft?.draftId
  const html = info?.html ?? preview.data?.html ?? ''

  const send = async (si: WaDraftSendInfo) => {
    if (!si.url) { setPhase('manual'); return }
    setPhase('sending')
    setSendError(null)
    const r = await sendGroupwareDraft(si.url, { empNo: si.empNo ?? '', originId: si.originId ?? '', html: si.html ?? '' })
    if (!r.ok) { setSendError(r.error); setPhase('manual'); return }
    try {
      await markSent.mutateAsync({ projectId, draftId: si.draft!.draftId!, data: { via: 'API' } })
      onChanged()
      setPhase('sent')
    } catch (e) {
      setSendError(`그룹웨어에는 올라갔지만 기록하지 못했습니다. "직접 기안했음"으로 처리하세요. (${toErrorMessage(e, '')})`)
      setPhase('manual')
    }
  }

  const confirm = async () => {
    if (!txnIds || !preview.data?.previewHash) return
    try {
      const si = await create.mutateAsync({ projectId, data: { txnIds, previewHash: preview.data.previewHash } })
      setInfo(si)
      onChanged()
      await send(si)
    } catch {
      // create.error로 안내
    }
  }

  const manualDone = () => {
    if (!draftId) return
    markSent.mutate({ projectId, draftId, data: { via: 'MANUAL', ...(docNo.trim() ? { docNo: docNo.trim() } : {}) } },
      { onSuccess: () => { onChanged(); onClose() } })
  }
  const saveDocNo = () => {
    if (!draftId || !docNo.trim()) return
    markSent.mutate({ projectId, draftId, data: { docNo: docNo.trim() } }, { onSuccess: () => { onChanged(); onClose() } })
  }
  const doCancel = () => {
    setTouched(true)
    if (!draftId || !reason.trim()) return
    cancel.mutate({ projectId, draftId, data: { reason: reason.trim() } }, { onSuccess: () => { onChanged(); onClose() } })
  }
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(html)
      setCopied(true)
    } catch {
      setCopied(false)
    }
  }

  const footer = phase === 'preview' ? <>
    <button type="button" onClick={onClose} className={secondaryButtonClass}>닫기</button>
    <button type="button" onClick={() => void confirm()} disabled={!preview.data || create.isPending} className={primaryButtonClass}>
      기안하기
    </button>
  </> : phase === 'sent' ? <>
    <button type="button" onClick={onClose} className={secondaryButtonClass}>닫기</button>
    <button type="button" onClick={saveDocNo} disabled={!docNo.trim() || markSent.isPending} className={primaryButtonClass}>문서 번호 저장</button>
  </> : phase === 'manual' && info ? (cancelling ? <>
    <button type="button" onClick={() => setCancelling(false)} className={secondaryButtonClass}>돌아가기</button>
    <button type="button" onClick={doCancel} disabled={cancel.isPending} className={primaryButtonClass}>기안 취소</button>
  </> : <>
    <button type="button" onClick={() => { setTouched(false); setCancelling(true) }} className="mr-auto text-sm text-red-600 hover:underline">
      안 올라감 (취소)
    </button>
    {info.url && <button type="button" onClick={() => void send(info)} className={secondaryButtonClass}>그룹웨어로 다시 보내기</button>}
    <button type="button" onClick={manualDone} disabled={markSent.isPending} className={primaryButtonClass}>직접 기안했음</button>
  </>) : <button type="button" onClick={onClose} className={secondaryButtonClass}>닫기</button>

  return (
    <Modal title="증적 기안" subtitle={phase === 'preview' ? '그룹웨어에 올라갈 본문을 확인하세요' : undefined}
      onClose={onClose} widthClass="max-w-3xl" footer={footer}>
      <div className="space-y-3 px-6 py-5">
        {loadError && <FormError message={loadError} />}
        {preview.isPending && <div className="h-40 animate-pulse rounded bg-slate-100" />}
        {preview.isError && <FormError message={toErrorMessage(preview.error, '미리보기를 만들지 못했습니다.')} />}
        {phase === 'preview' && preview.data && (
          <>
            <p className="text-sm text-slate-700">
              거래 {preview.data.txnCount}건. 기안하면 이 거래들은 결과를 처리할 때까지 고칠 수 없습니다.
              이 PC에서 그룹웨어가 실행 중이어야 바로 올라갑니다.
            </p>
            {(preview.data.warnings ?? []).map((w) => (
              <p key={w} className="rounded border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800">{w}</p>
            ))}
          </>
        )}
        {phase === 'sending' && <p role="status" className="text-sm text-slate-700">그룹웨어로 보내는 중입니다…</p>}
        {phase === 'sent' && (
          <>
            <p role="status" className="rounded-lg border border-green-100 bg-green-50 px-4 py-2.5 text-sm text-green-800">
              그룹웨어에 기안을 올렸습니다. 증빙이 &lsquo;제출&rsquo;로 바뀌었습니다.
            </p>
            <label className="block text-sm font-medium text-gray-700">기안 문서 번호 (선택, 나중에 입력해도 됩니다)
              <input value={docNo} maxLength={100} onChange={(e) => setDocNo(e.target.value)} className={inputClass} />
            </label>
          </>
        )}
        {phase === 'manual' && info && (cancelling ? (
          <>
            <p className="text-sm text-slate-700">그룹웨어에 올라가지 않았으면 취소합니다. 거래를 다시 고르고 기안할 수 있습니다.</p>
            <label className="block text-sm font-medium text-gray-700">취소 사유 <span className="text-red-500">*</span>
              <textarea rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
            </label>
            <FormError message={touched && !reason.trim() ? '사유를 입력하세요' : null} />
          </>
        ) : (
          <>
            {sendError && <FormError message={sendError} />}
            <p className="text-sm text-slate-700">
              {info.url
                ? '그룹웨어에 이미 올라갔는지 먼저 확인하세요. 올라가지 않았으면 다시 보내거나, 본문을 복사해 그룹웨어에서 직접 기안하세요.'
                : '본문을 복사해 그룹웨어에서 직접 기안한 뒤 "직접 기안했음"을 누르세요.'}
            </p>
            <div className="flex items-center gap-2">
              <button type="button" onClick={() => void copy()} className={secondaryButtonClass}>본문 HTML 복사</button>
              {copied && <span role="status" className="text-xs text-green-700">복사했습니다</span>}
            </div>
            <label className="block text-sm font-medium text-gray-700">기안 문서 번호 (선택)
              <input value={docNo} maxLength={100} onChange={(e) => setDocNo(e.target.value)} className={inputClass} />
            </label>
          </>
        ))}
        {create.isError && <FormError message={toErrorMessage(create.error, '기안하지 못했습니다.')} />}
        {markSent.isError && <FormError message={toErrorMessage(markSent.error, '저장하지 못했습니다.')} />}
        {cancel.isError && <FormError message={toErrorMessage(cancel.error, '취소하지 못했습니다.')} />}
        {html && phase !== 'sending' && !cancelling && (
          <iframe title="기안 본문 미리보기" sandbox="" srcDoc={html} className="h-72 w-full rounded border border-slate-200 bg-white" />
        )}
      </div>
    </Modal>
  )
}

function DecisionModal({ projectId, draft, decision, onClose, onDone }: {
  projectId: number; draft: WaDraftResponse; decision: 'APPROVED' | 'REJECTED'; onClose: () => void; onDone: () => void
}) {
  const decide = useDecideWaDraft({ mutation: { onSuccess: onDone } })
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const rejecting = decision === 'REJECTED'
  const submit = () => {
    setTouched(true)
    if (rejecting && !reason.trim()) return
    decide.mutate({ projectId, draftId: draft.draftId!, data: { decision, ...(reason.trim() ? { reason: reason.trim() } : {}) } })
  }
  return (
    <Modal title={rejecting ? '증적 기안 반려' : '증적 기안 결재완료'} subtitle={`거래 ${draft.txnCount}건${draft.waDraftNo ? ` · 문서 ${draft.waDraftNo}` : ''}`}
      onClose={onClose}
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" onClick={submit} disabled={decide.isPending} className={primaryButtonClass}>{rejecting ? '반려' : '결재완료'}</button>
      </>}>
      <div className="space-y-3 px-6 py-5">
        <p className="text-sm text-slate-700">
          {rejecting
            ? '반려하면 거래를 다시 고치고 기안할 수 있고, 증빙은 미제출로 돌아갑니다.'
            : '그룹웨어에서 결재가 끝났으면 표시합니다. 증빙 확인완료는 증빙 탭에서 따로 합니다.'}
        </p>
        <label className="block text-sm font-medium text-gray-700">{rejecting ? '반려 사유' : '메모'} {rejecting && <span className="text-red-500">*</span>}
          <textarea rows={2} value={reason} onChange={(e) => setReason(e.target.value)} className={inputClass} />
        </label>
        <FormError message={touched && rejecting && !reason.trim() ? '사유를 입력하세요' : null} />
        {decide.isError && <FormError message={toErrorMessage(decide.error, '저장하지 못했습니다.')} />}
      </div>
    </Modal>
  )
}

function DocNoModal({ projectId, draft, onClose, onDone }: {
  projectId: number; draft: WaDraftResponse; onClose: () => void; onDone: () => void
}) {
  const markSent = useMarkWaDraftSent({ mutation: { onSuccess: onDone } })
  const [docNo, setDocNo] = useState('')
  return (
    <Modal title="기안 문서 번호" subtitle={`거래 ${draft.txnCount}건`} onClose={onClose}
      footer={<>
        <button type="button" onClick={onClose} className={secondaryButtonClass}>취소</button>
        <button type="button" disabled={!docNo.trim() || markSent.isPending} className={primaryButtonClass}
          onClick={() => markSent.mutate({ projectId, draftId: draft.draftId!, data: { docNo: docNo.trim() } })}>저장</button>
      </>}>
      <div className="space-y-3 px-6 py-5">
        <label className="block text-sm font-medium text-gray-700">그룹웨어 기안 문서 번호
          <input value={docNo} maxLength={100} onChange={(e) => setDocNo(e.target.value)} className={inputClass} />
        </label>
        {markSent.isError && <FormError message={toErrorMessage(markSent.error, '저장하지 못했습니다.')} />}
      </div>
    </Modal>
  )
}
