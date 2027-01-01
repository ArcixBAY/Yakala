'use strict';
const test = require('node:test');
const assert = require('node:assert');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { readFeed, fetchVerified } = require('../lib/feed');

for (const c of require('../../shared/feed-cases.json')) {
  test(`durum: ${c.name}`, () => {
    const r = readFeed(c.feed, { version: c.version, target: 'T', today: c.today || '2027-01-01' });
    assert.equal(r.update?.version ?? null, c.update);
    assert.equal(r.news.map((n) => n.id).join() || null, c.news);
  });
}
test('indirilen dosya doğrulanır', async () => {
  const body = Buffer.from('merhaba');
  const file = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'ykl-')), 'x', 'a.exe');
  const good = { url: 'u', size: body.length, sha256: crypto.createHash('sha256').update(body).digest('hex') };
  const get = async () => new Response(body);
  await fetchVerified(get, good, file, () => {});
  assert.equal(fs.readFileSync(file, 'utf8'), 'merhaba');
  await assert.rejects(fetchVerified(get, { ...good, sha256: '0'.repeat(64) }, file, () => {}));
  assert.equal(fs.existsSync(file), false);
  await assert.rejects(fetchVerified(get, { ...good, size: 3 }, file, () => {}));
});
test('yayındaki durum dosyası okunabiliyor', () => {
  const data = JSON.parse(fs.readFileSync(path.join(__dirname, '../../yayin/durum.json'), 'utf8'));
  const on = (today) => readFeed(data, { version: '1.0.0', target: 'pc', today }).news.map((n) => n.id);
  // 2027'deki bütün özel günler, bayramların ilk ve son günü ve sınırları
  const want = { '03-08': '', '03-09': 'ramazan-2027', '03-11': 'ramazan-2027', '03-12': '', '04-23': '23-nisan-2027', '05-01': '1-mayis-2027',
    '05-15': '', '05-16': 'kurban-2027', '05-18': 'kurban-2027', '05-19': '19-mayis-2027', '05-20': '', '07-15': '15-temmuz-2027',
    '08-30': '30-agustos-2027', '10-29': '29-ekim-2027', '10-30': '' };
  for (const [day, id] of Object.entries(want)) assert.equal(on(`2027-${day}`).join(), id, day);
  assert.equal(on('2028-01-01').join(), 'yilbasi-2028');
});
