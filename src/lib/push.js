import { supabase } from './supabase'

const VAPID_PUBLIC = import.meta.env.VITE_VAPID_PUBLIC_KEY

export const pushSupported = () =>
  typeof window !== 'undefined' &&
  'serviceWorker' in navigator &&
  'PushManager' in window &&
  'Notification' in window

function urlBase64ToUint8Array(base64) {
  const padding = '='.repeat((4 - (base64.length % 4)) % 4)
  const b64 = (base64 + padding).replace(/-/g, '+').replace(/_/g, '/')
  const raw = atob(b64)
  const arr = new Uint8Array(raw.length)
  for (let i = 0; i < raw.length; i++) arr[i] = raw.charCodeAt(i)
  return arr
}

export async function isPushEnabled() {
  if (!pushSupported()) return false
  const reg = await navigator.serviceWorker.getRegistration()
  const sub = await reg?.pushManager.getSubscription()
  return Boolean(sub)
}

// 알림 권한 요청 → 구독 → Supabase 저장. 반드시 사용자 제스처(클릭) 안에서 호출.
export async function enablePush(profile) {
  if (!pushSupported()) throw new Error('이 기기는 알림을 지원하지 않아요.')
  if (!VAPID_PUBLIC) throw new Error('알림 키(VAPID)가 설정되지 않았어요.')
  const perm = await Notification.requestPermission()
  if (perm !== 'granted') throw new Error('알림 권한이 필요해요.')
  const reg = await navigator.serviceWorker.ready
  const sub = await reg.pushManager.subscribe({
    userVisibleOnly: true,
    applicationServerKey: urlBase64ToUint8Array(VAPID_PUBLIC),
  })
  await saveSubscription(profile, sub)
}

async function saveSubscription(profile, sub) {
  const json = sub.toJSON()
  const { error } = await supabase.from('push_subscriptions').upsert(
    {
      profile_id: profile.id,
      couple_id: profile.couple_id,
      endpoint: sub.endpoint,
      p256dh: json.keys.p256dh,
      auth: json.keys.auth,
    },
    { onConflict: 'endpoint' },
  )
  if (error) throw error
}

// 이 기기의 구독을 서버에 다시 올린다(앱 진입·복귀 때 호출).
// iOS는 구독 주소를 조용히 무효화하고, notify 함수는 410을 받으면 그 행을 지운다.
// 그러면 토글은 '켜짐'인데 서버엔 보낼 곳이 없어 상대 알림이 끊기므로, 열 때마다 되살린다.
export async function syncPushSubscription(profile) {
  if (!pushSupported() || !profile?.couple_id) return
  if (Notification.permission !== 'granted') return
  try {
    const reg = await navigator.serviceWorker.getRegistration()
    const sub = await reg?.pushManager.getSubscription()
    if (sub) await saveSubscription(profile, sub)
  } catch {
    /* 다음 진입 때 다시 시도 */
  }
}

// 설정의 '테스트 알림' — 상대 기기 몇 대에 보냈는지 돌려준다(0이면 상대 구독이 없다는 뜻).
export async function sendTestPush(fromName) {
  const { data, error } = await supabase.functions.invoke('notify', {
    body: { title: '1+0 테스트 알림', body: `${fromName || '상대'}님이 보낸 테스트 알림이에요.`, url: '/' },
  })
  if (error) throw new Error('테스트 알림을 보내지 못했어요.')
  return data?.sent ?? 0
}

export async function disablePush() {
  const reg = await navigator.serviceWorker.getRegistration()
  const sub = await reg?.pushManager.getSubscription()
  if (!sub) return
  await supabase.from('push_subscriptions').delete().eq('endpoint', sub.endpoint)
  await sub.unsubscribe()
}

// 파트너에게 활동 알림 — 실패는 조용히 무시(알림 때문에 본 동작이 막히면 안 됨)
export async function notifyPartner({ title, body, url = '/' }) {
  try {
    await supabase.functions.invoke('notify', { body: { title, body, url } })
  } catch {
    /* noop */
  }
}
