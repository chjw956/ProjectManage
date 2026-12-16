import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import {
  getListEvidenceTypesQueryKey, useCreateEvidenceType, useListEvidenceTypes, useUpdateEvidenceType,
} from '@/api/generated/evidence/evidence'
import type { EvidenceTypeResponse } from '@/api/generated/model'
import { ServerError, inputClass, primaryButtonClass } from '@/components/Modal'
import { toErrorMessage } from '@/lib/api-error'
import { EVIDENCE_TARGET_LABEL } from '@/lib/constants'

/**
 * 증빙 유형 코드표 관리 (PMO, 결정 D-8). 관리자 콘솔 "증빙 유형" 탭 (slice-admin.md A-9).
 * 지우지 않고 "사용 안 함"으로 끈다. 기본 대상이 있으면 그 대상을 등록할 때 자동으로 들어간다.
 * 별칭은 증적 챗봇이 질문에서 이 유형을 알아보는 다른 이름이다 (slice-evidence-qa.md Q-12).
 */
export function EvidenceTypesPanel() {
  const queryClient = useQueryClient()
  const { data, isLoading } = useListEvidenceTypes({ includeInactive: true })
  const refresh = () => queryClient.invalidateQueries({ queryKey: getListEvidenceTypesQueryKey() })
  const [editing, setEditing] = useState<EvidenceTypeResponse | 'new' | null>(null)
  const [code, setCode] = useState('')
  const [name, setName] = useState('')
  const [target, setTarget] = useState('')
  const [aliases, setAliases] = useState('')
  const done = { mutation: { onSuccess: () => { setEditing(null); void refresh() } } }
  const create = useCreateEvidenceType(done)
  const update = useUpdateEvidenceType({ mutation: { onSuccess: () => { setEditing(null); void refresh() } } })

  const startEdit = (t: EvidenceTypeResponse | 'new') => {
    setEditing(t)
    setCode(t === 'new' ? '' : t.code ?? '')
    setName(t === 'new' ? '' : t.name ?? '')
    setTarget(t === 'new' ? '' : t.defaultTarget ?? '')
    setAliases(t === 'new' ? '' : (t.aliases ?? []).join(', '))
  }
  const save = () => {
    const body = { code: code.trim(), name: name.trim(), ...(target ? { defaultTarget: target } : {}), aliases: aliases.trim() }
    if (editing === 'new') create.mutate({ data: body })
    else if (editing) update.mutate({ typeId: editing.evidenceTypeId!, data: { ...body, active: editing.active } })
  }
  const toggle = (t: EvidenceTypeResponse) => update.mutate({
    typeId: t.evidenceTypeId!,
    data: { code: t.code!, name: t.name!, ...(t.defaultTarget ? { defaultTarget: t.defaultTarget } : {}), active: !t.active },
  })

  return (
    <section className="rounded-lg border border-slate-200 bg-white">
      <p className="border-b border-slate-100 px-4 py-3 text-xs text-slate-500">
        집행 항목·의무 일정에 필요한 증빙 종류. 변경은 감사 로그에 남습니다. 지우지 않고 "사용 안 함"으로 끕니다.
      </p>
      <div className="space-y-3 px-4 py-4">
        {isLoading && <div className="h-24 animate-pulse rounded bg-slate-100" />}
        <table className="w-full text-sm">
          <thead className="text-xs text-slate-500">
            <tr><th className="py-1 text-left">이름</th><th className="text-left">코드</th><th className="text-left">자동 대상</th><th className="text-left">챗봇 별칭</th><th className="text-left">사용</th><th /></tr>
          </thead>
          <tbody>
            {(data ?? []).map((t) => (
              <tr key={t.evidenceTypeId} className={`border-t border-slate-100 ${t.active ? '' : 'text-slate-400'}`}>
                <td className="py-2">{t.name}</td>
                <td><code className="text-xs">{t.code}</code></td>
                <td>{t.defaultTarget ? EVIDENCE_TARGET_LABEL[t.defaultTarget] : '수동'}</td>
                <td className="text-xs text-slate-500">{(t.aliases ?? []).join(', ') || '—'}</td>
                <td>
                  <button type="button" onClick={() => toggle(t)} className="text-xs text-blue-600 hover:underline">
                    {t.active ? '사용 중' : '사용 안 함'}
                  </button>
                </td>
                <td className="text-right"><button type="button" onClick={() => startEdit(t)} className="text-xs text-slate-600 hover:underline">수정</button></td>
              </tr>
            ))}
          </tbody>
        </table>
        {editing ? (
          <div className="grid grid-cols-[1fr_1fr_1fr_2fr_auto] items-end gap-2 rounded-md border border-slate-200 p-3">
            <label className="text-xs text-slate-600">코드
              <input value={code} disabled={editing !== 'new'} onChange={(e) => setCode(e.target.value.toUpperCase())}
                placeholder="EXAMPLE_CODE" className={inputClass} />
            </label>
            <label className="text-xs text-slate-600">이름
              <input value={name} onChange={(e) => setName(e.target.value)} className={inputClass} />
            </label>
            <label className="text-xs text-slate-600">자동 대상
              <select value={target} onChange={(e) => setTarget(e.target.value)} className={inputClass}>
                <option value="">수동</option><option value="PAYMENT">집행</option><option value="OBLIGATION">의무 일정</option>
              </select>
            </label>
            <label className="text-xs text-slate-600">챗봇 별칭 (쉼표로 구분)
              <input value={aliases} maxLength={500} onChange={(e) => setAliases(e.target.value)}
                placeholder="예: 세계, 계산서" className={inputClass} />
            </label>
            <button type="button" disabled={!code.trim() || !name.trim()} onClick={save} className={primaryButtonClass}>저장</button>
          </div>
        ) : (
          <button type="button" onClick={() => startEdit('new')} className="text-sm text-blue-600 hover:underline">+ 유형 추가</button>
        )}
        <ServerError message={create.error ? toErrorMessage(create.error) : update.error ? toErrorMessage(update.error) : null} />
      </div>
    </section>
  )
}
