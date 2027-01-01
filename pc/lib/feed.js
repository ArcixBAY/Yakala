'use strict';
// Yeni sürüm ve duyuru bilgisi (yayin/durum.json). Android karşılığı: Feed.kt. İkisi shared/feed-cases.json ile sınanır.
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');

const FEED_URL = 'https://raw.githubusercontent.com/ArcixBAY/Yakala/main/yayin/durum.json';
const FILES = 'https://github.com/ArcixBAY/Yakala/releases/download/';

function newer(a, b) {
  const [x, y] = [a, b].map((v) => String(v).split('.').map(Number));
  for (let i = 0; i < 3; i++) if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) > (y[i] || 0);
  return false;
}
const DAY = /^\d{4}-\d\d-\d\d$/;
const text = (v, max) => (typeof v === 'string' ? v.trim().slice(0, max) : '');

/** Ham durum dosyasından bu cihazı ilgilendirenleri çıkarır. today: "2027-01-01" */
function readFeed(data, { version, target, today, base = FILES }) {
  const out = { update: null, news: [] };
  const s = data?.surum;
  const f = s?.dosyalar?.[target];
  if (f && /^\d+\.\d+\.\d+$/.test(s.no) && newer(s.no, version) && String(f.url).startsWith(base)
    && /^[0-9a-f]{64}$/.test(f.sha256) && f.boyut > 0) {
    out.update = { version: s.no, notes: text(s.yenilikler, 500), url: f.url, size: f.boyut, sha256: f.sha256 };
  }
  const add = (id, n) => { if (id && text(n.baslik, 100)) out.news.push({ id, title: text(n.baslik, 100), body: text(n.metin, 1000) }); };
  // Özel günler: her yıl aynı gün olanlar "gun" (ay-gün), tarihi değişenler "bas" ve "bit" ile yazılır.
  for (const t of Array.isArray(data?.takvim) ? data.takvim : []) {
    const id = text(t?.id, 50);
    if (!id) continue;
    if (t.gun && today.slice(5) === t.gun && !(t.ilk && today < t.ilk)) add(`${id}-${today.slice(0, 4)}`, t);
    else if (DAY.test(t.bas) && DAY.test(t.bit) && t.bas <= today && today <= t.bit) add(id, t);
  }
  const d = data?.duyuru;
  if (d && DAY.test(d.bitis) && today <= d.bitis) add(text(d.id, 60), d);
  return out;
}

/** Dosyayı indirir, boyutu ve özeti tutmazsa siler ve hata verir. */
async function fetchVerified(fetch, update, file, onProgress) {
  fs.rmSync(path.dirname(file), { recursive: true, force: true });
  fs.mkdirSync(path.dirname(file), { recursive: true });
  const res = await fetch(update.url);
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  const hash = crypto.createHash('sha256');
  const out = await fs.promises.open(file, 'w');
  let got = 0;
  try {
    for await (const chunk of res.body) {
      got += chunk.length;
      if (got > update.size) break;
      hash.update(chunk);
      await out.writeFile(chunk);
      onProgress(Math.floor((got / update.size) * 100));
    }
  } finally { await out.close(); }
  if (got !== update.size || hash.digest('hex') !== update.sha256) {
    fs.rmSync(file, { force: true });
    throw new Error('dosya doğrulanamadı');
  }
}

module.exports = { FEED_URL, FILES, readFeed, fetchVerified, newer };
