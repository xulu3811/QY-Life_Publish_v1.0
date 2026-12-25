import test from 'node:test';
import assert from 'node:assert/strict';
import {
  inspectFileBufferForMalware,
  inspectProcessEntry,
  parseNginxWebThreats,
} from '../src/services/securityCenter.js';

test('Malware scanner catches ELF binary, PHP webshell, crypto miner, and double-ext disguise while allowing clean images', () => {
  // Clean JPEG header
  const cleanJpg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0x49, 0x46]);
  assert.equal(inspectFileBufferForMalware('photo.jpg', cleanJpg, true).malicious, false);

  // ELF disguised as jpg in uploads
  const elfBuf = Buffer.from([0x7f, 0x45, 0x4c, 0x46, 0x02, 0x01, 0x01, 0x00]);
  const elfRes = inspectFileBufferForMalware('avatar.jpg', elfBuf, true);
  assert.equal(elfRes.malicious, true);
  assert.equal(elfRes.rule, 'ELF_BINARY_DETECTED');

  // PHP webshell
  const shellBuf = Buffer.from('<?php eval(base64_decode($_POST["x"])); ?>', 'utf8');
  const shellRes = inspectFileBufferForMalware('test.txt', shellBuf, false);
  assert.equal(shellRes.malicious, true);
  assert.equal(shellRes.rule, 'PHP_JSP_WEBSHELL');

  // Crypto miner stratum
  const minerBuf = Buffer.from('stratum+tcp://pool.supportxmr.com:3333 -u wallet', 'utf8');
  const minerRes = inspectFileBufferForMalware('config.json', minerBuf, false);
  assert.equal(minerRes.malicious, true);
  assert.equal(minerRes.rule, 'CRYPTO_MINER_STRATUM');

  // Double extension in upload zone
  const doubleExtRes = inspectFileBufferForMalware('shell.php.jpg', cleanJpg, true);
  assert.equal(doubleExtRes.malicious, true);
  assert.equal(doubleExtRes.rule, 'DOUBLE_EXT_DISGUISE');
});

test('Process anomaly detector catches xmrig miner, /tmp execution, and fileless deleted binaries', () => {
  assert.equal(inspectProcessEntry(100, 'node /srv/qylife/backend/dist/index.js', '/usr/bin/node').suspicious, false);

  const miner = inspectProcessEntry(999, './xmrig --donate-level 1', '/home/ubuntu/xmrig');
  assert.equal(miner.suspicious, true);
  assert.equal(miner.rule, 'KNOWN_MINER_OR_BOTNET_PROC');

  const tmpProc = inspectProcessEntry(1001, '/tmp/.hidden_bot', '/tmp/.hidden_bot');
  assert.equal(tmpProc.suspicious, true);
  assert.equal(tmpProc.rule, 'PROC_FROM_TMP_EXEC');

  const fileless = inspectProcessEntry(1002, 'kworker', '/var/tmp/payload (deleted)');
  assert.equal(fileless.suspicious, true);
});

test('Nginx Web threat parser accurately extracts .env probes, LFI, SQLi, and ranks attacking IPs', () => {
  const sampleLog = [
    '1.2.3.4 - - [15/Dec/2026:11:30:01 +0800] "GET /.env HTTP/1.1" 404 153 "-" "curl/8.0"',
    '1.2.3.4 - - [15/Dec/2026:11:30:02 +0800] "GET /../../etc/passwd HTTP/1.1" 400 150 "-" "python"',
    '5.6.7.8 - - [15/Dec/2026:11:30:05 +0800] "GET /api/posts?id=1%20UNION%20SELECT%201 HTTP/1.1" 400 120 "-" "sqlmap"',
    '9.9.9.9 - - [15/Dec/2026:11:30:08 +0800] "GET /api/health HTTP/1.1" 200 64 "-" "QYAdminAndroid/1.0"',
  ].join('\n');

  const parsed = parseNginxWebThreats(sampleLog, 20);
  assert.equal(parsed.totalThreats, 3);
  assert.equal(parsed.topAttackIps[0].ip, '1.2.3.4');
  assert.equal(parsed.topAttackIps[0].count, 2);
  assert.equal(parsed.events.length, 3);
});
