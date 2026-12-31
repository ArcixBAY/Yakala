'use strict';
// Electron çerezlerini yt-dlp'nin okuduğu Netscape biçimine çevirir.
function toNetscape(cookies) {
  const rows = cookies.map((c) => [
    (c.httpOnly ? '#HttpOnly_' : '') + c.domain,
    c.domain.startsWith('.') ? 'TRUE' : 'FALSE',
    c.path || '/',
    c.secure ? 'TRUE' : 'FALSE',
    c.expirationDate ? Math.floor(c.expirationDate) : 0,
    c.name,
    c.value,
  ].join('\t'));
  return ['# Netscape HTTP Cookie File', '', ...rows, ''].join('\n');
}

// done: giriş yapıldığını gösteren çerez
const SITES = {
  instagram: { name: 'Instagram', url: 'https://www.instagram.com/accounts/login/', domains: ['instagram.com'], done: 'sessionid' },
  threads: { name: 'Threads', url: 'https://www.threads.com/login', domains: ['threads.com', 'threads.net', 'instagram.com'], done: 'sessionid' },
  tiktok: { name: 'TikTok', url: 'https://www.tiktok.com/login', domains: ['tiktok.com'], done: 'sessionid' },
  x: { name: 'X (Twitter)', url: 'https://x.com/i/flow/login', domains: ['x.com', 'twitter.com'], done: 'auth_token' },
  facebook: { name: 'Facebook', url: 'https://www.facebook.com/login', domains: ['facebook.com'], done: 'c_user' },
  youtube: { name: 'YouTube', url: 'https://accounts.google.com/ServiceLogin?service=youtube', domains: ['youtube.com', 'google.com'], done: 'LOGIN_INFO' },
  reddit: { name: 'Reddit', url: 'https://www.reddit.com/login/', domains: ['reddit.com'], done: 'reddit_session' },
};

module.exports = { toNetscape, SITES };
