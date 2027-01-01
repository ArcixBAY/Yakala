'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { explainError } = require('../lib/engine');

test('eklenti hata kodları', () => {
  assert.equal(explainError('ERROR: [x] 1: YKL_STORY_GONE yt-dlp: You need to log in').code, 'gone');
  assert.equal(explainError('ERROR: [x] 1: YKL_SESSION HTTP 200 /').code, 'login');
  assert.match(explainError('ERROR: login required', true).message, /Giriş yapılmış/);
});
