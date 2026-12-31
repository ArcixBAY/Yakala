'use strict';
// Panodaki metinden linki bulur, hangi platform olduğunu ve
// "indirmek ister misin?" diye sormaya değer bir video linki olup olmadığını söyler.
// Aynı kurallar Android'de Links.kt içinde; ikisi de shared/link-cases.json ile sınanır.

const ANY = /^\/[^/]+/;
const PLATFORMS = [
  { name: 'YouTube Shorts', hosts: ['youtube.com'], path: /^\/shorts\/[\w-]+/, login: 'youtube' },
  { name: 'YouTube', hosts: ['youtube.com'], path: /^\/(watch$|live\/|clip\/|embed\/)/, login: 'youtube' },
  { name: 'YouTube', hosts: ['youtu.be'], path: ANY, login: 'youtube' },
  { name: 'Instagram', hosts: ['instagram.com'], path: /^\/(?:[^/]+\/)?(reel|reels|p|tv|stories|share)\/[^/]+/, login: 'instagram' },
  { name: 'Threads', hosts: ['threads.net', 'threads.com'], path: /^\/(@[^/]+\/post|t)\/[^/]+/, login: 'threads' },
  { name: 'TikTok', hosts: ['vm.tiktok.com', 'vt.tiktok.com'], path: ANY, login: 'tiktok' },
  { name: 'TikTok', hosts: ['tiktok.com'], path: /^\/(@[^/]+\/video|t|v|embed)\/[^/]+/, login: 'tiktok' },
  { name: 'X (Twitter)', hosts: ['x.com', 'twitter.com'], path: /^\/(?:[^/]+|i\/web)\/status\/\d+/, login: 'x' },
  { name: 'Facebook', hosts: ['fb.watch'], path: ANY, login: 'facebook' },
  { name: 'Facebook', hosts: ['facebook.com', 'fb.com'], path: /^\/(watch|reel|share|story\.php|video\.php|[^/]+\/(videos|posts)|groups)/, login: 'facebook' },
  { name: 'Reddit', hosts: ['redd.it'], path: ANY, login: 'reddit' },
  { name: 'Reddit', hosts: ['reddit.com'], path: /\/(comments|s)\/[^/]+/, login: 'reddit' },
  { name: 'Pinterest', hosts: ['pin.it'], path: ANY },
  { name: 'Pinterest', hosts: ['pinterest.com', 'pinterest.co.uk', 'pinterest.de', 'pinterest.fr'], path: /^\/pin\/[^/]+/ },
  { name: 'Snapchat', hosts: ['snapchat.com'], path: /^\/(spotlight|t|@[^/]+\/spotlight)\/[^/]+/ },
  { name: 'Bluesky', hosts: ['bsky.app'], path: /\/post\/[^/]+/ },
  { name: 'LinkedIn', hosts: ['linkedin.com'], path: /^\/(posts|feed\/update|learning)\/[^/]+/ },
  { name: 'Twitch', hosts: ['clips.twitch.tv'], path: ANY },
  { name: 'Twitch', hosts: ['twitch.tv'], path: /\/(clip|videos|v)\/[^/]+/ },
  { name: 'Kick', hosts: ['kick.com'], path: /\/(videos|clips)\/[^/]+/ },
  { name: 'Vimeo', hosts: ['vimeo.com'], path: /\/\d+/ },
  { name: 'Dailymotion', hosts: ['dai.ly'], path: ANY },
  { name: 'Dailymotion', hosts: ['dailymotion.com'], path: /^\/video\/[^/]+/ },
  { name: 'VK', hosts: ['vk.com', 'vkvideo.ru', 'vk.ru'], path: /(video|clip)-?\d+/ },
  { name: 'OK.ru', hosts: ['ok.ru'], path: /^\/(video|live)\/[^/]+/ },
  { name: 'Tumblr', hosts: ['tumblr.com'], path: /\/\d{6,}/ },
  { name: 'Telegram', hosts: ['t.me'], path: /^\/(?:s\/)?[^/]+\/\d+/ },
  { name: 'Bilibili', hosts: ['b23.tv'], path: ANY },
  { name: 'Bilibili', hosts: ['bilibili.com'], path: /^\/(video|bangumi)\/[^/]+/ },
  { name: 'Likee', hosts: ['likee.video', 'likee.com'], path: /\/(video|v)\/[^/]+/ },
  { name: 'Rumble', hosts: ['rumble.com'], path: /^\/(v|embed\/)[^/]+/ },
  { name: 'Streamable', hosts: ['streamable.com'], path: ANY },
  { name: '9GAG', hosts: ['9gag.com'], path: /^\/gag\/[^/]+/ },
  { name: 'Imgur', hosts: ['imgur.com'], path: ANY },
  { name: 'Weibo', hosts: ['weibo.com', 'weibo.cn'], path: ANY },
];

function hostMatches(host, wanted) {
  return host === wanted || host.endsWith('.' + wanted);
}

/** @returns {null | {url: string, platform: string|null, login: string|null, ask: boolean}} */
function parseLink(text) {
  const match = /https?:\/\/[^\s<>"'`]+/i.exec(String(text || '').slice(0, 5000));
  if (!match) return null;
  const raw = match[0].replace(/[).,;!?\]}…]+$/, '');
  let parsed;
  try { parsed = new URL(raw); } catch { return null; }
  const host = parsed.hostname.toLowerCase();
  const sameHost = PLATFORMS.filter((p) => p.hosts.some((h) => hostMatches(host, h)));
  if (!sameHost.length) return { url: raw, platform: null, login: null, ask: false };
  const exact = sameHost.find((p) => p.path.test(parsed.pathname));
  const platform = exact || sameHost[sameHost.length - 1];
  return { url: raw, platform: platform.name, login: platform.login || null, ask: Boolean(exact) };
}

module.exports = { parseLink };
