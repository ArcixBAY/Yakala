'use strict';
const test = require('node:test');
const assert = require('node:assert');
const cases = require('../../shared/link-cases.json');
const { parseLink } = require('../lib/links');

for (const c of cases) {
  test(c.text || '(boş)', () => {
    const got = parseLink(c.text);
    if (c.none) return assert.equal(got, null);
    assert.equal(got.platform, c.platform);
    assert.equal(got.ask, c.ask);
    if (c.url) assert.equal(got.url, c.url);
  });
}
