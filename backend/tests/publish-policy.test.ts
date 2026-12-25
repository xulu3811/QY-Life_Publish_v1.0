import test from 'node:test';
import assert from 'node:assert/strict';
import { parsePolicyBool, PUBLISH_REQUIRE_REALNAME_KEY } from '../src/services/publishPolicy.js';

test('Publish real-name policy parser defaults safely to strict true and parses ON/OFF strings cleanly', () => {
  assert.equal(PUBLISH_REQUIRE_REALNAME_KEY, 'publish_require_realname_for_service');
  assert.equal(parsePolicyBool(undefined), true);
  assert.equal(parsePolicyBool(null), true);
  assert.equal(parsePolicyBool(''), true);
  assert.equal(parsePolicyBool('garbage'), true);

  assert.equal(parsePolicyBool('true'), true);
  assert.equal(parsePolicyBool('TRUE'), true);
  assert.equal(parsePolicyBool('1'), true);
  assert.equal(parsePolicyBool('on'), true);

  assert.equal(parsePolicyBool('false'), false);
  assert.equal(parsePolicyBool('FALSE'), false);
  assert.equal(parsePolicyBool('0'), false);
  assert.equal(parsePolicyBool('off'), false);
  assert.equal(parsePolicyBool('no'), false);
});
