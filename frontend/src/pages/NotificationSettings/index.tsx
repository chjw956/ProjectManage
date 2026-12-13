import { useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import {
  getGetNotificationSettingsQueryKey,
  useGetNotificationSettings,
  useUpdateNotificationSettings,
} from '@/api/generated/notification/notification'
import type { NotificationSettingItem } from '@/api/generated/model'
import { toErrorMessage } from '@/lib/api-error'

const CHANNEL_LABEL: Record<string, string> = { MAIL: '메일', MESSENGER: '메신저' }

/** 내 알림 수신 설정 (slice-notify.md §F). 앱 내 알림은 항상 켜져 있다 */
export function NotificationSettingsPage() {
  const queryClient = useQueryClient()
  const { data, isLoading, isError } = useGetNotificationSettings()
  const update = useUpdateNotificationSettings({
    mutation: {
      onSuccess: (next) => queryClient.setQueryData(getGetNotificationSettingsQueryKey(), next),
    },
  })

  const available = new Map((data?.channels ?? []).map((c) => [c.channel ?? '', c.available ?? false]))
  const anyAvailable = [...available.values()].some(Boolean)

  const toggle = (item: NotificationSettingItem, channel: 'MAIL' | 'MESSENGER', enabled: boolean) =>
    update.mutate({ data: { items: [{ type: item.type ?? '', channel, enabled }] } })

  const cell = (item: NotificationSettingItem, channel: 'MAIL' | 'MESSENGER') => {
    const on = channel === 'MAIL' ? item.mail : item.messenger
    const locked = channel === 'MAIL' ? item.mailLocked : item.messengerLocked
    const usable = available.get(channel) ?? false
    const label = `${item.label} ${CHANNEL_LABEL[channel]}`
    return (
      <td className="px-3 py-2 text-center">
        <label className="inline-flex items-center gap-1.5">
          <input
            type="checkbox"
            aria-label={label}
            checked={on ?? false}
            disabled={locked || !usable || update.isPending}
            onChange={(e) => toggle(item, channel, e.target.checked)}
          />
          {locked && <span className="text-[11px] text-slate-500" title="기한 누락을 막기 위해 끌 수 없습니다">필수</span>}
        </label>
      </td>
    )
  }

  return (
    <div className="mx-auto max-w-3xl space-y-4 p-6">
      <div>
        <h1 className="text-xl font-bold text-slate-800">알림 설정</h1>
        <p className="mt-1 text-sm text-slate-600">
          알림은 항상 화면(헤더 알림)에 남습니다. 여기서는 메일·메신저로도 받을지 정합니다.
          기밀 사업 알림은 메일·메신저에 사업명과 내용 없이 링크만 갑니다.
        </p>
      </div>

      {isLoading && <div className="h-40 animate-pulse rounded-lg bg-slate-100" />}
      {isError && <p className="text-sm text-red-700">알림 설정을 불러오지 못했습니다.</p>}
      {data && !anyAvailable && (
        <p className="rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-800">
          메일·메신저 발송은 아직 사용하지 않습니다. 설정은 발송을 시작하면 적용됩니다.
        </p>
      )}
      {update.isError && <p role="alert" className="text-sm text-red-700">{toErrorMessage(update.error)}</p>}

      {data && (data.items ?? []).length === 0 && <p className="text-sm text-slate-500">설정할 알림이 없습니다.</p>}
      {data && (data.items ?? []).length > 0 && (
        <table className="w-full rounded-lg border border-slate-200 bg-white text-sm">
          <thead className="bg-slate-50 text-xs text-slate-500">
            <tr>
              <th className="px-3 py-2 text-left">알림</th>
              <th className="px-3 py-2">화면</th>
              {(['MAIL', 'MESSENGER'] as const).map((ch) => (
                <th key={ch} className="px-3 py-2">
                  {CHANNEL_LABEL[ch]}
                  {!(available.get(ch) ?? false) && <span className="ml-1 font-normal text-slate-400">(사용 안 함)</span>}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {(data.items ?? []).map((item) => (
              <tr key={item.type} className="border-t border-slate-100">
                <td className="px-3 py-2 text-slate-800">{item.label}</td>
                <td className="px-3 py-2 text-center text-xs text-slate-500">항상</td>
                {cell(item, 'MAIL')}
                {cell(item, 'MESSENGER')}
              </tr>
            ))}
          </tbody>
        </table>
      )}

      <Link to="/my" className="text-sm text-blue-600 hover:underline">← 내 업무</Link>
    </div>
  )
}
