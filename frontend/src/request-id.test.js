import {test} from 'node:test';
import assert from 'node:assert/strict';
import {webcrypto} from 'node:crypto';
import {createRequestId} from './request-id.js';

test('HTTPS uses native randomUUID with its Crypto receiver', () => {
  const expected='11223344-5566-4788-99aa-bbccddeeff00';
  const cryptoApi={randomUUID(){assert.equal(this,cryptoApi);return expected;},getRandomValues(){assert.fail('native UUID should be used');}};
  assert.equal(createRequestId(cryptoApi),expected);
});
test('HTTP without randomUUID creates an RFC 4122 v4 ID and retains leading zeroes', () => {
  const cryptoApi={getRandomValues(bytes){assert.equal(this,cryptoApi);bytes.set([0,1,2,3,4,5,255,7,255,9,10,11,12,13,14,15]);return bytes;}};
  assert.equal(createRequestId(cryptoApi),'00010203-0405-4f07-bf09-0a0b0c0d0e0f');
});
test('HTTP fallback produces independent IDs compatible with backend request validation', () => {
  const cryptoApi={getRandomValues:bytes=>webcrypto.getRandomValues(bytes)};
  const ids=Array.from({length:1000},()=>createRequestId(cryptoApi));
  assert.equal(new Set(ids).size,ids.length);
  for(const id of ids)assert.match(id,/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
});
test('missing cryptographic randomness gives a readable error instead of weak IDs', () => {
  for(const cryptoApi of [null,{}])assert.throws(()=>createRequestId(cryptoApi),/Trình duyệt không hỗ trợ tạo mã yêu cầu/);
});
