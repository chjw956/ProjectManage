import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import {
  getListNotificationsQueryKey,
  useListNotifications,
  useMarkAllNotificationsRead,
  useMarkNotificationRead,
} from '@/api/generated/notification/notification'
import type { NotificationResponse } from '@/api/generated/model'

/** 알림 갱신 주기 (S1-6: 60초마다 다시 불러오기, 실시간 푸시는 범위 밖) */
export const NOTIFICATION_REFRESH_MS = 60_000

const TYPE_LABEL: Record<string, string> = {
  MEMBER_ADDED: '참여',
  TASK_ASSIGNED: '배정',
  ACCESS_REQUESTED: '열람 요청',
  ACCESS_DECIDED: '열람 결과',
  MEMBER_DEPT_CHANGED: '부서 이동',
  PM_REVOKED: 'PM 공백',
}

function timeAgo(iso?: string): string {
  if (!iso) return ''
  const diffMin = Math.floor((Date.now() - new Date(iso).getTime()) / 60_000)
  if (diffMin < 1) return '방금'
  if (diffMin < 60) return `${diffMin}분 전`
  if (diffMin < 60 * 24) return `${Math.floor(diffMin / 60)}시간 전`
  return `${Math.floor(diffMin / (60 * 24))}일 전`
}

/** 사이드바 상단 알림 배지 + 목록 (읽음·모두 읽음, 사업으로 이동) */
export function NotificationBell() {
  const [open, setOpen] = useState(false)
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { data, isError } = useListNotifications(
    { unread: false },
    { query: { refetchInterval: NOTIFICATION_REFRESH_MS } },
  )
  const invalidate = () => queryClient.invalidateQueries({ queryKey: getListNotificationsQueryKey() })
  const markRead = useMarkNotificationRead({ mutation: { onSuccess: invalidate } })
  const markAll = useMarkAllNotificationsRead({ mutation: { onSuccess: invalidate } })

  const items = (data ?? []).slice(0, 20)
  const unread = (data ?? []).filter((n) => !n.readAt).length

  const onClickItem = (n: NotificationResponse) => {
    if (!n.readAt && n.notificationId != null) markRead.mutate({ notificationId: n.notificationId })
    setOpen(false)
    if (n.projectId != null) navigate(`/projects/${n.projectId}/home`)
  }

  return (
    <div className="relative">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-label={`알림 ${unread}건`}
        className="relative rounded-md p-1.5 text-slate-300 hover:bg-slate-800 hover:text-white"
      >
        <svg width="18" height="18" viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="1.5">
          <path d="M10 3a5 5 0 0 0-5 5v3l-1.5 2.5h13L15 11V8a5 5 0 0 0-5-5zM8 15.5a2 2 0 0 0 4 0" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
        {unread > 0 && (
          <span
            data-testid="notification-badge"
            className="absolute -right-1 -top-1 min-w-[18px] rounded-full bg-red-500 px-1 text-center text-[10px] font-bold leading-[18px] text-white"
          >
            {unread > 99 ? '99+' : unread}
          </span>
        )}
      </button>

      {open && (
        <div
          role="dialog"
          aria-label="알림 목록"
          className="absolute left-0 top-9 z-50 w-80 rounded-lg border border-slate-200 bg-white text-slate-800 shadow-xl"
        >
          <div className="flex items-center justify-between border-b border-slate-100 px-4 py-2.5">
            <span className="flex items-center gap-2">
              <span className="text-sm font-semibold">알림</span>
              <button
                type="button"
                onClick={() => { setOpen(false); navigate('/my/notifications') }}
                className="text-[11px] text-slate-500 hover:text-blue-600 hover:underline"
              >
                알림 설정
              </button>
            </span>
            <button
              type="button"
              onClick={() => markAll.mutate()}
              disabled={unread === 0 || markAll.isPending}
              className="text-xs text-blue-600 hover:underline disabled:text-slate-300 disabled:no-underline"
            >
              모두 읽음
            </button>
          </div>
          {isError && <p className="px-4 py-6 text-center text-xs text-red-600">알림을 불러오지 못했습니다.</p>}
          {!isError && items.length === 0 && (
            <p className="px-4 py-6 text-center text-xs text-slate-400">새 알림이 없습니다.</p>
          )}
          <ul className="max-h-96 overflow-y-auto">
            {items.map((n) => (
              <li key={n.notificationId}>
                <button
                  type="button"
                  onClick={() => onClickItem(n)}
                  className={`block w-full px-4 py-3 text-left hover:bg-slate-50 ${n.readAt ? '' : 'bg-blue-50/50'}`}
                >
                  <div className="flex items-center gap-2 text-[11px] text-slate-500">
                    <span className="rounded bg-slate-100 px-1.5 py-0.5 font-medium text-slate-600">
                      {TYPE_LABEL[n.type ?? ''] ?? n.type}
                    </span>
                    <span>{timeAgo(n.createdAt)}</span>
                    {!n.readAt && <span className="ml-auto h-1.5 w-1.5 rounded-full bg-blue-500" aria-label="읽지 않음" />}
                  </div>
                  <p className="mt-1 text-xs leading-relaxed text-slate-700">{n.message}</p>
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  )
}
