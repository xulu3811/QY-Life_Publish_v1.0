import test from 'node:test';
import assert from 'node:assert/strict';
import { renderDownloadPageHtml, SOFTWARE_COPYRIGHT_INFO } from '../src/modules/downloadPage.js';

test('Official beta download page embeds national copyright registration, per-brand guides, and WeChat guard', () => {
  const html = renderDownloadPageHtml({
    versionName: '2.5',
    versionCode: 25,
    apkUrl: '/apks/QY_life_v2.5.apk',
    fileSizeBytes: 18_970_000,
    sha256: 'a'.repeat(64),
    releaseNotes: '权限瘦身\n即时通信升级',
  });

  assert.ok(html.includes(SOFTWARE_COPYRIGHT_INFO.registrationNo));
  assert.ok(html.includes('2026SR1159387'));
  assert.ok(html.includes('软著登字第18373668号'));
  assert.ok(html.includes('com.qingyuan.lslife'));
  assert.ok(html.includes('/apks/QY_life_v2.5.apk'));
  assert.ok(html.includes('OPPO / 一加 / 真我'));
  assert.ok(html.includes('vivo / iQOO'));
  assert.ok(html.includes('华为 / 荣耀'));
  assert.ok(html.includes('小米 / 红米'));
  assert.ok(html.includes('MicroMessenger') || html.includes('micromessenger'));
  assert.ok(html.includes('开始深度扫描'));
});
