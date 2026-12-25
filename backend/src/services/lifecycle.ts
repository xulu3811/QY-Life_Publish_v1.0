import { prisma } from '../lib/prisma.js';
import { acquireDistributedLock } from '../lib/redis.js';

/** 信息与推广生命周期定时清理任务（使用大写标准枚举 + 分布式防重锁） */
export function startLifecycleCron(): void {
  const runSweep = async () => {
    const locked = await acquireDistributedLock('cron:lifecycle_sweep', 55_000);
    if (!locked) return;

    const now = new Date();
    try {
      // 1. 到期分类信息自动下架（PUBLISHED -> EXPIRED）
      const expiredPosts = await prisma.post.updateMany({
        where: {
          status: 'PUBLISHED',
          expireAt: { lt: now },
        },
        data: { status: 'EXPIRED', isTop: false, topExpireAt: null },
      });

      // 2. 到期同城动态自动归档
      const expiredDynamics = await prisma.dynamicPost.updateMany({
        where: {
          status: 'PUBLISHED',
          expiresAt: { lt: now },
        },
        data: { status: 'EXPIRED' },
      });

      // 3. 到期未支付订单自动关闭
      const expiredOrders = await prisma.billingOrder.updateMany({
        where: {
          status: 'PENDING',
          expiresAt: { lt: now },
        },
        data: { status: 'EXPIRED' },
      });

      // 4. 到期推广任务处理：仅当帖子无其他生效 TOP 任务时才撤销 isTop
      const expiredTasks = await prisma.promotionTask.findMany({
        where: { status: 'ACTIVE', endTime: { lt: now } },
        select: { id: true, postId: true, type: true },
      });

      if (expiredTasks.length > 0) {
        await prisma.promotionTask.updateMany({
          where: { id: { in: expiredTasks.map((t) => t.id) } },
          data: { status: 'EXPIRED' },
        });

        const topPostIds = Array.from(
          new Set(expiredTasks.filter((t) => t.type === 'TOP').map((t) => t.postId)),
        );
        for (const postId of topPostIds) {
          const remainingActiveTop = await prisma.promotionTask.findFirst({
            where: { postId, type: 'TOP', status: 'ACTIVE', endTime: { gt: now } },
            orderBy: { endTime: 'desc' },
          });
          if (!remainingActiveTop) {
            await prisma.post.update({
              where: { id: postId },
              data: { isTop: false, topExpireAt: null },
            });
          } else {
            await prisma.post.update({
              where: { id: postId },
              data: { topExpireAt: remainingActiveTop.endTime },
            });
          }
        }
      }

      if (expiredPosts.count || expiredDynamics.count || expiredOrders.count || expiredTasks.length) {
        console.log(
          `[Lifecycle] swept posts=${expiredPosts.count} dynamics=${expiredDynamics.count} orders=${expiredOrders.count} promos=${expiredTasks.length}`,
        );
      }
    } catch (err) {
      console.error('[Lifecycle] sweep error:', err);
    }
  };

  setInterval(() => {
    runSweep().catch(console.error);
  }, 60_000);
}
