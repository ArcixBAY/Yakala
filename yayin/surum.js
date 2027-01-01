'use strict';
// Kullanım: node yayin/surum.js 1.2.3 "Yenilikler" <dosyaların klasörü>
const { createHash } = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');

const [no, yenilikler, dir] = process.argv.slice(2);
if (!/^\d+\.\d+\.\d+$/.test(no || '') || !yenilikler || !dir) throw new Error('Kullanım: node yayin/surum.js 1.2.3 "Yenilikler" <klasör>');
const names = { pc: 'Yakala-Kurulum.exe', 'arm64-v8a': 'Yakala-Android.apk', 'armeabi-v7a': 'Yakala-Android-eski-telefon.apk' };
const target = path.join(__dirname, 'durum.json');
const data = JSON.parse(fs.readFileSync(target, 'utf8'));
data.surum = {
  no, yenilikler,
  dosyalar: Object.fromEntries(Object.entries(names).map(([id, name]) => {
    const body = fs.readFileSync(path.join(dir, name));
    return [id, { url: `https://github.com/ArcixBAY/Yakala/releases/download/v${no}/${name}`, boyut: body.length, sha256: createHash('sha256').update(body).digest('hex') }];
  })),
};
fs.writeFileSync(target, `${JSON.stringify(data, null, 2)}\n`);
