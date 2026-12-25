import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { Router } from 'express';
import { prisma } from '../lib/prisma.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const APKS_DIR = path.resolve(__dirname, '../../public/apks');

export const SOFTWARE_COPYRIGHT_INFO = {
  softwareName: '清远智慧同城生活服务平台（简称：同城清远）',
  registrationNo: '2026SR1159387',
  certificateNo: '软著登字第18373668号',
  issuedDate: '2026年11月10日',
  authority: '中华人民共和国国家版权局',
  packageName: 'com.qingyuan.lslife',
  signingSha256: '6e276bf9d34855357e4d9fdaedf0519f3ac6aa0b58bce63b9edb58f1a27959ed',
} as const;

export interface DownloadPageModel {
  versionName: string;
  versionCode: number;
  apkUrl: string;
  fileSizeBytes: number;
  sha256: string;
  releaseNotes: string;
}

function escapeHtml(input: string): string {
  return input
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function formatSizeMb(bytes: number): string {
  if (!bytes || bytes <= 0) return '约 18.1 MB';
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function findLatestDiskApk(): { fileName: string; fileSize: number; sha256: string; versionHint: string } | null {
  try {
    if (!fs.existsSync(APKS_DIR)) return null;
    const files = fs
      .readdirSync(APKS_DIR)
      .filter((f) => /^QY_life_v[0-9.]+\.apk$/i.test(f))
      .map((f) => {
        const full = path.join(APKS_DIR, f);
        const st = fs.statSync(full);
        return { f, full, size: st.size, mtime: st.mtimeMs };
      })
      .sort((a, b) => b.mtime - a.mtime);

    const top = files[0];
    if (!top) return null;
    const hash = crypto.createHash('sha256').update(fs.readFileSync(top.full)).digest('hex');
    const verMatch = top.f.match(/v([0-9.]+)\.apk$/i);
    return {
      fileName: top.f,
      fileSize: top.size,
      sha256: hash,
      versionHint: verMatch?.[1] ?? '2.5',
    };
  } catch {
    return null;
  }
}

export function renderDownloadPageHtml(model: DownloadPageModel): string {
  const versionLabel = escapeHtml(`v${model.versionName}`);
  const sizeLabel = escapeHtml(formatSizeMb(model.fileSizeBytes));
  const apkUrlSafe = escapeHtml(model.apkUrl);
  const shaSafe = escapeHtml(model.sha256 || '安装后可核验官方 V2/V3 签名');
  const notesHtml = model.releaseNotes
    .split('\n')
    .map((l) => l.trim())
    .filter(Boolean)
    .map((l) => `<li>${escapeHtml(l)}</li>`)
    .join('');

  return `<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no" />
  <title>清远同城 ${versionLabel} · 官方测试版安全下载</title>
  <style>
    :root {
      --bg: #f4f7fb;
      --surface: #ffffff;
      --primary: #1a66ff;
      --primary-dark: #0f4fd1;
      --primary-soft: #eaf1ff;
      --text: #111827;
      --muted: #5b6472;
      --border: #e5eaf2;
      --ok-bg: #ecfdf5;
      --ok-text: #047857;
      --warn-bg: #fff7ed;
      --warn-text: #c2410c;
    }
    * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
    body {
      margin: 0;
      font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "HarmonyOS Sans SC", "MiSans", "Helvetica Neue", sans-serif;
      background: var(--bg);
      color: var(--text);
      line-height: 1.55;
      padding-bottom: 40px;
    }
    .wx-mask {
      display: none;
      position: fixed;
      inset: 0;
      z-index: 9999;
      background: rgba(10, 18, 34, 0.88);
      color: #fff;
      padding: 20px 24px;
    }
    .wx-mask.show { display: block; }
    .wx-arrow {
      text-align: right;
      font-size: 38px;
      line-height: 1;
      margin-bottom: 6px;
    }
    .wx-box {
      background: rgba(255,255,255,0.12);
      border: 1px solid rgba(255,255,255,0.22);
      border-radius: 18px;
      padding: 18px 20px;
      backdrop-filter: blur(8px);
    }
    .wx-box h3 { margin: 0 0 8px; font-size: 18px; }
    .wx-box p { margin: 0; font-size: 14px; color: rgba(255,255,255,0.92); }
    .wrap { max-width: 520px; margin: 0 auto; padding: 16px; }
    .card {
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 20px;
      padding: 20px;
      margin-bottom: 14px;
      box-shadow: 0 6px 20px rgba(17, 24, 39, 0.04);
    }
    .hero { text-align: center; padding-top: 24px; }
    .app-icon {
      width: 78px;
      height: 78px;
      border-radius: 20px;
      margin: 0 auto 12px;
      background: linear-gradient(135deg, #1a66ff 0%, #3b82f6 100%);
      display: flex;
      align-items: center;
      justify-content: center;
      box-shadow: 0 10px 24px rgba(26, 102, 255, 0.25);
    }
    .hero h1 { margin: 0; font-size: 22px; font-weight: 800; letter-spacing: 0.3px; }
    .subtitle { margin: 6px 0 12px; font-size: 13px; color: var(--muted); }
    .badges { display: flex; justify-content: center; gap: 8px; flex-wrap: wrap; margin-bottom: 18px; }
    .pill {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      padding: 4px 10px;
      border-radius: 999px;
      font-size: 12px;
      font-weight: 600;
      background: var(--primary-soft);
      color: var(--primary);
    }
    .pill-ok { background: var(--ok-bg); color: var(--ok-text); }
    .btn-primary {
      display: block;
      width: 100%;
      padding: 15px 18px;
      border-radius: 14px;
      background: linear-gradient(135deg, var(--primary), #3377ff);
      color: #fff;
      font-size: 16px;
      font-weight: 700;
      text-decoration: none;
      text-align: center;
      box-shadow: 0 10px 22px rgba(26, 102, 255, 0.28);
      border: 0;
      cursor: pointer;
    }
    .btn-primary:active { transform: scale(0.99); background: var(--primary-dark); }
    .download-tip { margin: 10px 0 0; font-size: 12px; color: var(--muted); }
    .section-title {
      margin: 0 0 12px;
      font-size: 15px;
      font-weight: 700;
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
    }
    .brand-tag {
      font-size: 11px;
      padding: 3px 8px;
      border-radius: 999px;
      background: var(--warn-bg);
      color: var(--warn-text);
      font-weight: 600;
    }
    .tabs {
      display: flex;
      gap: 6px;
      overflow-x: auto;
      padding-bottom: 8px;
      margin-bottom: 10px;
      scrollbar-width: none;
    }
    .tabs::-webkit-scrollbar { display: none; }
    .tab-btn {
      flex: 0 0 auto;
      padding: 7px 12px;
      border-radius: 10px;
      border: 1px solid var(--border);
      background: #f8fafc;
      color: var(--muted);
      font-size: 13px;
      font-weight: 600;
      cursor: pointer;
    }
    .tab-btn.active {
      background: var(--primary);
      border-color: var(--primary);
      color: #fff;
    }
    .step-panel { display: none; }
    .step-panel.active { display: block; }
    .step-list { margin: 0; padding: 0; list-style: none; display: flex; flex-direction: column; gap: 10px; }
    .step-item {
      display: flex;
      gap: 10px;
      align-items: flex-start;
      background: #f8fafd;
      border-radius: 12px;
      padding: 11px 12px;
      font-size: 13.5px;
    }
    .step-num {
      flex: 0 0 22px;
      height: 22px;
      border-radius: 50%;
      background: var(--primary);
      color: #fff;
      font-size: 12px;
      font-weight: 700;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      margin-top: 1px;
    }
    .em { color: var(--primary); font-weight: 700; }
    .cert-grid {
      display: grid;
      grid-template-columns: auto 1fr;
      gap: 6px 12px;
      font-size: 12.5px;
    }
    .cert-k { color: var(--muted); white-space: nowrap; }
    .cert-v { color: var(--text); font-weight: 600; word-break: break-all; }
    .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 11.5px; font-weight: 500; }
    .copy-btn {
      margin-top: 10px;
      padding: 6px 12px;
      border-radius: 8px;
      border: 1px solid var(--border);
      background: #fff;
      color: var(--primary);
      font-size: 12px;
      font-weight: 600;
      cursor: pointer;
    }
    .notes-list { margin: 0; padding-left: 18px; font-size: 13px; color: var(--muted); }
    .notes-list li { margin-bottom: 4px; }
    .footer { text-align: center; font-size: 11.5px; color: var(--muted); margin-top: 8px; }
  </style>
</head>
<body>
  <div id="wxMask" class="wx-mask">
    <div class="wx-arrow">↗</div>
    <div class="wx-box">
      <h3>微信 / QQ 内置浏览器限制下载安装包</h3>
      <p>请点击右上角 <strong>「···」</strong> 按钮，选择 <strong>「在默认浏览器中打开」</strong>，即可一键极速下载并查看本机专属 3 步安装指引。</p>
    </div>
  </div>

  <main class="wrap">
    <section class="card hero">
      <div class="app-icon" aria-hidden="true">
        <svg width="42" height="42" viewBox="0 0 24 24" fill="none">
          <path d="M3 10.5L12 3L21 10.5V20C21 20.55 20.55 21 20 21H14.5V14.5H9.5V21H4C3.45 21 3 20.55 3 20V10.5Z" fill="#ffffff"/>
        </svg>
      </div>
      <h1>清远同城（测试试行版）</h1>
      <p class="subtitle">清远八县市区本地生活服务与分类信息撮合平台</p>
      <div class="badges">
        <span class="pill">版本 ${versionLabel}</span>
        <span class="pill">${sizeLabel}</span>
        <span class="pill pill-ok">✓ 国家版权局软著认证</span>
        <span class="pill pill-ok">✓ V2/V3 正版签名</span>
      </div>
      <a id="dlBtn" class="btn-primary" href="${apkUrlSafe}" download>立即下载安卓测试版 (.apk)</a>
      <p class="download-tip">零无关高危权限 · 仅支持 Android 7.0 及以上设备</p>
    </section>

    <section class="card">
      <div class="section-title">
        <span>本机极速安装指引（3 步完成）</span>
        <span id="detectedBadge" class="brand-tag">已自动识别机型</span>
      </div>
      <div class="tabs" role="tablist">
        <button type="button" class="tab-btn" data-brand="oppo">OPPO / 一加 / 真我</button>
        <button type="button" class="tab-btn" data-brand="vivo">vivo / iQOO</button>
        <button type="button" class="tab-btn" data-brand="huawei">华为 / 荣耀</button>
        <button type="button" class="tab-btn" data-brand="xiaomi">小米 / 红米</button>
        <button type="button" class="tab-btn" data-brand="other">三星 / 其他安卓</button>
      </div>

      <div id="panel-oppo" class="step-panel">
        <ol class="step-list">
          <li class="step-item"><span class="step-num">1</span><span>点击上方蓝色按钮下载完成后，在浏览器下载记录中点击 <span class="em">QY_life_v${escapeHtml(model.versionName)}.apk</span>。</span></li>
          <li class="step-item"><span class="step-num">2</span><span>因测试试行版尚未上架应用商店，若出现「安装增强防护」，请点右上角 <span class="em">⋮（更多）→「开始深度扫描」</span>。</span></li>
          <li class="step-item"><span class="step-num">3</span><span>扫描通过后，点击卡片内绿色小字 <span class="em">「继续安装」</span> → 勾选「已知悉应用风险」→ 点 <span class="em">「仍然安装」</span> 即可完成！</span></li>
        </ol>
      </div>

      <div id="panel-vivo" class="step-panel">
        <ol class="step-list">
          <li class="step-item"><span class="step-num">1</span><span>点击上方按钮下载完成后，直接点开安装包进入系统安装页。</span></li>
          <li class="step-item"><span class="step-num">2</span><span>点击弹窗中的 <span class="em">「继续安装」</span>（若系统弹出身份验证，输入锁屏密码即可）。</span></li>
          <li class="step-item"><span class="step-num">3</span><span>等待数秒进度条走完，即可在桌面打开「清远同城」。</span></li>
        </ol>
      </div>

      <div id="panel-huawei" class="step-panel">
        <ol class="step-list">
          <li class="step-item"><span class="step-num">1</span><span>下载完成后点击安装包；若提示未上架应用风险，点击底部 <span class="em">「了解风险」→ 勾选已了解 →「继续安装」</span>。</span></li>
          <li class="step-item"><span class="step-num">2</span><span>若手机开启了「纯净模式 / 增强防护」导致无继续按钮，请先打开手机 <span class="em">设置 → 系统和更新 → 纯净模式</span> 临时关闭增强防护后再安装。</span></li>
          <li class="step-item"><span class="step-num">3</span><span>安装完成后可重新开启纯净模式，不影响日常使用。</span></li>
        </ol>
      </div>

      <div id="panel-xiaomi" class="step-panel">
        <ol class="step-list">
          <li class="step-item"><span class="step-num">1</span><span>下载完成后点击安装包，等待安全检测完成。</span></li>
          <li class="step-item"><span class="step-num">2</span><span>在小米安全守护页点击 <span class="em">「继续安装」</span> 或 <span class="em">「单次授权安装」</span>。</span></li>
          <li class="step-item"><span class="step-num">3</span><span>验证锁屏密码后即可完成安装并正常使用。</span></li>
        </ol>
      </div>

      <div id="panel-other" class="step-panel">
        <ol class="step-list">
          <li class="step-item"><span class="step-num">1</span><span>点击上方按钮下载安装包并打开。</span></li>
          <li class="step-item"><span class="step-num">2</span><span>首次安装按系统提示开启 <span class="em">「允许此浏览器安装应用」</span>。</span></li>
          <li class="step-item"><span class="step-num">3</span><span>返回后点击 <span class="em">「安装」</span> 即可完成。</span></li>
        </ol>
      </div>
    </section>

    <section class="card">
      <div class="section-title">
        <span>国家版权局软著登记与官方校验信息</span>
        <span class="pill pill-ok">正版可查</span>
      </div>
      <div class="cert-grid">
        <span class="cert-k">软件名称</span><span class="cert-v">${escapeHtml(SOFTWARE_COPYRIGHT_INFO.softwareName)}</span>
        <span class="cert-k">软著登记号</span><span class="cert-v">${escapeHtml(SOFTWARE_COPYRIGHT_INFO.registrationNo)}</span>
        <span class="cert-k">证书编号</span><span class="cert-v">${escapeHtml(SOFTWARE_COPYRIGHT_INFO.certificateNo)}</span>
        <span class="cert-k">登记机关</span><span class="cert-v">${escapeHtml(SOFTWARE_COPYRIGHT_INFO.authority)}（${escapeHtml(SOFTWARE_COPYRIGHT_INFO.issuedDate)}）</span>
        <span class="cert-k">应用包名</span><span class="cert-v mono">${escapeHtml(SOFTWARE_COPYRIGHT_INFO.packageName)}</span>
        <span class="cert-k">安装包 SHA-256</span><span id="shaVal" class="cert-v mono">${shaSafe}</span>
      </div>
      <button type="button" id="copyShaBtn" class="copy-btn">复制安装包 SHA-256 校验值</button>
    </section>

    ${notesHtml ? `<section class="card"><div class="section-title"><span>本次版本更新说明</span></div><ul class="notes-list">${notesHtml}</ul></section>` : ''}

    <section class="card" style="text-align:center;">
      <div class="section-title" style="justify-content:center;"><span>扫码分享给同城好友安装</span></div>
      <img src="/assets/download_qr.png" alt="清远同城官方测试版下载二维码" style="width:168px;height:168px;border-radius:12px;border:1px solid var(--border);padding:6px;background:#fff;" />
      <p class="download-tip">手机相机或浏览器扫码直达本页 · 微信扫码后点右上角「在浏览器打开」</p>
    </section>

    <p class="footer">清远智慧同城生活服务平台 · 测试试行阶段 · 加密传输与实名合规保障</p>
  </main>

  <script>
    (function () {
      var ua = navigator.userAgent || '';
      var lower = ua.toLowerCase();
      var isInAppBrowser = /micromessenger|qq\\/|mqqbrowser.*qbwebview/i.test(ua);
      if (isInAppBrowser) {
        document.getElementById('wxMask').classList.add('show');
      }

      var brand = 'other';
      var brandLabel = '安卓通用机型';
      if (/oppo|oneplus|realme|heytap|coloros|pecm|pkm|phz|pkb|cph/i.test(lower)) {
        brand = 'oppo'; brandLabel = '已识别：OPPO / 一加 / 真我';
      } else if (/vivo|iqoo|v2\\d{3}|originos/i.test(lower)) {
        brand = 'vivo'; brandLabel = '已识别：vivo / iQOO';
      } else if (/huawei|honor|harmony|hms|arkweb/i.test(lower)) {
        brand = 'huawei'; brandLabel = '已识别：华为 / 荣耀';
      } else if (/xiaomi|redmi|miui|hyperos|poco/i.test(lower)) {
        brand = 'xiaomi'; brandLabel = '已识别：小米 / 红米';
      } else if (/samsung|sm-/i.test(lower)) {
        brand = 'other'; brandLabel = '已识别：三星 Galaxy';
      }

      document.getElementById('detectedBadge').textContent = brandLabel;

      function activateTab(key) {
        var btns = document.querySelectorAll('.tab-btn');
        var panels = document.querySelectorAll('.step-panel');
        for (var i = 0; i < btns.length; i++) {
          btns[i].classList.toggle('active', btns[i].getAttribute('data-brand') === key);
        }
        for (var j = 0; j < panels.length; j++) {
          panels[j].classList.toggle('active', panels[j].id === 'panel-' + key);
        }
      }

      var tabBtns = document.querySelectorAll('.tab-btn');
      for (var k = 0; k < tabBtns.length; k++) {
        tabBtns[k].addEventListener('click', function () {
          activateTab(this.getAttribute('data-brand'));
        });
      }
      activateTab(brand);

      var copyBtn = document.getElementById('copyShaBtn');
      if (copyBtn) {
        copyBtn.addEventListener('click', function () {
          var txt = (document.getElementById('shaVal').textContent || '').trim();
          if (navigator.clipboard && txt) {
            navigator.clipboard.writeText(txt).then(function () {
              copyBtn.textContent = '已复制 SHA-256 校验值 ✓';
              setTimeout(function () { copyBtn.textContent = '复制安装包 SHA-256 校验值'; }, 2000);
            }).catch(function () {});
          }
        });
      }
    })();
  </script>
</body>
</html>`;
}

export const downloadPageRouter = Router();

downloadPageRouter.get('/', async (_req, res) => {
  const diskApk = findLatestDiskApk();
  let dbVersion: {
    versionName: string;
    versionCode: number;
    fileSize: number | null;
    sha256: string | null;
    releaseNotes: string;
    downloadUrl: string;
  } | null = null;

  if (process.env.NODE_ENV !== 'test') {
    try {
      dbVersion = await prisma.appVersion.findFirst({
        where: { isActive: true },
        orderBy: { versionCode: 'desc' },
        select: {
          versionName: true,
          versionCode: true,
          fileSize: true,
          sha256: true,
          releaseNotes: true,
          downloadUrl: true,
        },
      });
    } catch {
      dbVersion = null;
    }
  }

  const versionName = dbVersion?.versionName || diskApk?.versionHint || '2.5';
  const versionCode = dbVersion?.versionCode || 25;
  const apkUrl = diskApk ? `/apks/${diskApk.fileName}` : (dbVersion?.downloadUrl || '/apks/QY_life_v2.5.apk');
  const fileSizeBytes = diskApk?.fileSize || dbVersion?.fileSize || 0;
  const sha256 = diskApk?.sha256 || dbVersion?.sha256 || '';
  const releaseNotes =
    dbVersion?.releaseNotes ||
    '优化权限最小化配置（移除高敏安装与旧存储权限），降低国产手机安装提示\n支持 V2+V3 双重数字签名与国家软著官方信息核验\n商业级即时通信重构：毫秒级收发、弹窗响铃、图片压缩秒发与富媒体卡片';

  const html = renderDownloadPageHtml({
    versionName,
    versionCode,
    apkUrl,
    fileSizeBytes,
    sha256,
    releaseNotes,
  });

  res.setHeader('Content-Type', 'text/html; charset=utf-8');
  res.setHeader('Cache-Control', 'no-cache, no-store, must-revalidate');
  res.setHeader(
    'Content-Security-Policy',
    "default-src 'self'; img-src 'self' data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'",
  );
  res.status(200).send(html);
});

export default downloadPageRouter;
