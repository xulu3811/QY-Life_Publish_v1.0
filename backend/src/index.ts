import http from 'node:http';
import { createApp } from './app.js';
import { attachRealtime } from './realtime/hub.js';
import { env } from './config/env.js';
import { prisma } from './lib/prisma.js';
import { acquireDistributedLock } from './lib/redis.js';
import { dfaEngine } from './services/dfa.js';
import { startLifecycleCron } from './services/lifecycle.js';
import { startOpsMonitorWatchdog } from './services/opsMonitor.js';

const app = createApp();
const server = http.createServer(app);
attachRealtime(server);

// 初始化 L1 归一化 DFA 敏感词引擎
dfaEngine.init().catch(console.error);

// 启动信息/动态/订单/置顶统一生命周期定时清理
startLifecycleCron();

// 启动服务器安全与程序服务 60 秒定时巡检与实时预警守护
startOpsMonitorWatchdog();

// 每月 1 日按有效会员档位清零并下发当月赠送曝光卡（带分布式防重锁 + 严格校验未过期）
const MONTHLY_VIP_CARDS: Record<string, number> = {
  vip: 30,
  premium: 80,
  merchant_vip_month: 50,
  merchant_vip_quarter: 80,
};

setInterval(async () => {
  const now = new Date();
  const cnTime = new Date(now.getTime() + 8 * 3600_000);
  if (cnTime.getUTCDate() !== 1 || cnTime.getUTCHours() !== 0) return;

  const monthKey = `${cnTime.getUTCFullYear()}-${cnTime.getUTCMonth() + 1}`;
  const locked = await acquireDistributedLock(`cron:monthly_vip_cards:${monthKey}`, 3600_000);
  if (!locked) return;

  try {
    const wallets = await prisma.merchantWallet.findMany({ where: { vipCards: { gt: 0 } } });
    for (const w of wallets) {
      await prisma.$transaction([
        prisma.cardTransaction.create({
          data: {
            userId: w.merchantId,
            type: 'DEDUCT',
            amount: w.vipCards,
            retailBefore: w.retailCards,
            retailAfter: w.retailCards,
            vipBefore: w.vipCards,
            vipAfter: 0,
            reason: '月初自动清零上月赠送 VIP 曝光卡',
          },
        }),
        prisma.merchantWallet.update({
          where: { merchantId: w.merchantId },
          data: { vipCards: 0 },
        }),
      ]);
    }

    const activeVips = await prisma.user.findMany({
      where: {
        deletedAt: null,
        status: { not: 'banned' },
        membershipTier: { in: Object.keys(MONTHLY_VIP_CARDS) },
        membershipUntil: { gt: now },
      },
      select: { id: true, membershipTier: true },
    });

    for (const vip of activeVips) {
      const grant = MONTHLY_VIP_CARDS[vip.membershipTier] ?? 0;
      if (grant <= 0) continue;
      await prisma.$transaction(async (tx) => {
        const mw = await tx.merchantWallet.upsert({
          where: { merchantId: vip.id },
          create: { merchantId: vip.id, retailCards: 0, vipCards: grant },
          update: { vipCards: grant },
        });
        await tx.cardTransaction.create({
          data: {
            userId: vip.id,
            type: 'ADD',
            amount: grant,
            retailBefore: mw.retailCards,
            retailAfter: mw.retailCards,
            vipBefore: 0,
            vipAfter: grant,
            reason: `月初自动发放 ${vip.membershipTier} 会员曝光卡`,
          },
        });
      });
    }
    console.log(`[Cron] Monthly VIP cards granted to ${activeVips.length} active members.`);
  } catch (err) {
    console.error('[Cron] Monthly VIP cards job failed:', err);
  }
}, 60 * 60 * 1000);

server.listen(env.port, '127.0.0.1', () => {
  console.log(`\n清远智慧同城生活服务平台 V2.0 商业正式版后端已启动`);
  console.log(`  Bind  : 127.0.0.1:${env.port}`);
  console.log(`  Public: ${env.publicBaseUrl}/api`);
  console.log(`  Pay   : ${env.paymentMode} | SMS: ${env.smsProvider} | AI审核: ${env.aiModerationEnabled}\n`);
});
