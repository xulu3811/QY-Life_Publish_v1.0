import 'dotenv/config';
import bcrypt from 'bcryptjs';
import { prisma } from '../src/lib/prisma.js';

/**
 * 安全的首次管理员初始化脚本（零硬编码密码，强制从环境变量读取）
 * 用法：BOOTSTRAP_ADMIN_USERNAME=qy_admin BOOTSTRAP_ADMIN_PASSWORD=<强密码> npx tsx scripts/bootstrap-admin.ts
 */
async function main() {
  const username = (process.env.BOOTSTRAP_ADMIN_USERNAME ?? '').trim();
  const password = (process.env.BOOTSTRAP_ADMIN_PASSWORD ?? '').trim();

  if (!username || username.length < 3) {
    throw new Error('请设置环境变量 BOOTSTRAP_ADMIN_USERNAME（至少 3 位）');
  }
  if (!password || password.length < 12) {
    throw new Error('请设置强密码环境变量 BOOTSTRAP_ADMIN_PASSWORD（至少 12 位）');
  }

  const passwordHash = await bcrypt.hash(password, 12);
  const admin = await prisma.adminUser.upsert({
    where: { username },
    create: {
      username,
      password: passwordHash,
      role: 'superadmin',
      isActive: true,
      tokenVersion: 1,
    },
    update: {
      password: passwordHash,
      role: 'superadmin',
      isActive: true,
      tokenVersion: { increment: 1 },
    },
  });

  console.log(`[Bootstrap] Superadmin ready: username=${admin.username} id=${admin.id}`);
}

main()
  .catch((err) => {
    console.error('[Bootstrap] Failed:', (err as Error).message);
    process.exit(1);
  })
  .finally(() => prisma.$disconnect());
