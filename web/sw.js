const CACHE = 'bidmart-community-v1';
const PRECACHE = [
  '/', '/manifest.webmanifest', '/static/app.css', '/static/app.js', '/static/icons.js',
  '/static/byang-avatar.jpg', '/static/icon-192.png', '/static/icon-512.png',
  '/static/login-quiet-paper.jpg'
];
self.addEventListener('install', event => {
  event.waitUntil(caches.open(CACHE).then(cache => cache.addAll(PRECACHE)).catch(() => {}).then(() => self.skipWaiting()));
});
self.addEventListener('activate', event => {
  event.waitUntil(caches.keys().then(keys => Promise.all(keys.filter(k => k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener('fetch', event => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/api/')) return;
  event.respondWith(fetch(req).catch(() => caches.match(req)).then(r => r || caches.match('/')));
});
