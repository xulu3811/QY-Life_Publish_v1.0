import type { Prisma } from '@prisma/client';
import { prisma } from '../lib/prisma.js';

type DbClient = Prisma.TransactionClient | typeof prisma;

export class UserWalletService {
  /**
   * 原子扣减清远币（PC），支持融入外部交互事务避免跨事务丢账
   */
  async consumeCoins(
    userId: string,
    amount: number,
    tradeType: string,
    relatedBizId?: string,
    remark?: string,
    txClient?: Prisma.TransactionClient,
  ): Promise<{ success: true; balanceAfter: number }> {
    if (!Number.isInteger(amount) || amount <= 0) {
      throw new Error('AMOUNT_MUST_BE_POSITIVE_INT');
    }

    const run = async (tx: DbClient) => {
      const wallet = await tx.userWallet.findUnique({ where: { userId } });
      if (!wallet) {
        throw new Error('WALLET_NOT_FOUND');
      }
      if (wallet.coinBalance < amount) {
        throw new Error('INSUFFICIENT_BALANCE');
      }

      const updated = await tx.userWallet.updateMany({
        where: {
          userId,
          version: wallet.version,
          coinBalance: { gte: amount },
        },
        data: {
          coinBalance: { decrement: amount },
          version: { increment: 1 },
        },
      });

      if (updated.count === 0) {
        throw new Error('CONCURRENT_CONFLICT');
      }

      const balanceAfter = wallet.coinBalance - amount;
      await tx.walletLog.create({
        data: {
          userId,
          amount: -amount,
          balanceAfter,
          tradeType,
          relatedBizId,
          remark,
        },
      });

      return { success: true as const, balanceAfter };
    };

    return txClient ? run(txClient) : prisma.$transaction((tx) => run(tx));
  }

  /**
   * 原子发放清远币（PC），支持融入外部交互事务
   */
  async rewardCoins(
    userId: string,
    amount: number,
    tradeType: string,
    relatedBizId?: string,
    remark?: string,
    addRechargedCents = 0,
    txClient?: Prisma.TransactionClient,
  ): Promise<{ success: true; balanceAfter: number }> {
    if (!Number.isInteger(amount) || amount <= 0) {
      throw new Error('AMOUNT_MUST_BE_POSITIVE_INT');
    }

    const run = async (tx: DbClient) => {
      const wallet = await tx.userWallet.upsert({
        where: { userId },
        create: {
          userId,
          coinBalance: amount,
          totalRechargedCents: Math.max(0, addRechargedCents),
          version: 1,
        },
        update: {
          coinBalance: { increment: amount },
          totalRechargedCents: addRechargedCents > 0 ? { increment: addRechargedCents } : undefined,
          version: { increment: 1 },
        },
      });

      await tx.walletLog.create({
        data: {
          userId,
          amount,
          balanceAfter: wallet.coinBalance,
          tradeType,
          relatedBizId,
          remark,
        },
      });

      return { success: true as const, balanceAfter: wallet.coinBalance };
    };

    return txClient ? run(txClient) : prisma.$transaction((tx) => run(tx));
  }
}

export const userWalletService = new UserWalletService();
