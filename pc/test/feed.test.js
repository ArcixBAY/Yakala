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
    const r = readFeed(c.feed, { version: c.version, target: 'T', today: '2027-01-01' });
    assert.equal(r.update?.version ?? null, c.update);
    assert.equal(r.news?.id ?? null, c.news);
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
  JSON.parse(fs.readFileSync(path.join(__dirname, '../../yayin/durum.json'), 'utf8'));
});
