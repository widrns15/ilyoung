// 웹 푸시 수신 핸들러 — vite-plugin-pwa(generateSW)가 importScripts 로 끌어온다
/* global self, clients */

self.addEventListener('push', (event) => {
  let data = {};
  try {
    data = event.data ? event.data.json() : {};
  } catch {
    data = { body: event.data && event.data.text() };
  }
  const title = data.title || '1+0';
  const options = {
    body: data.body || '',
    icon: '/icons/icon-192.png',
    badge: '/icons/icon-192.png',
    tag: data.tag,
    data: { url: data.url || '/' },
  };
  event.waitUntil(self.registration.showNotification(title, options));
});

// 브라우저가 구독을 바꾸면 같은 키로 다시 구독해 둔다.
// 서버 저장은 앱을 다음에 열 때 syncPushSubscription 이 한다(SW 에는 로그인 세션이 없다).
self.addEventListener('pushsubscriptionchange', (event) => {
  const options = event.oldSubscription && event.oldSubscription.options;
  if (!options) return;
  event.waitUntil(self.registration.pushManager.subscribe(options).catch(() => {}));
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const url = (event.notification.data && event.notification.data.url) || '/';
  event.waitUntil(
    clients
      .matchAll({ type: 'window', includeUncontrolled: true })
      .then((list) => {
        for (const c of list) {
          if ('focus' in c) {
            if (c.navigate) c.navigate(url);
            return c.focus();
          }
        }
        return clients.openWindow(url);
      }),
  );
});
