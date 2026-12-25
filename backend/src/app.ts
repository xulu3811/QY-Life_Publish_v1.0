import express from 'express';
import cors from 'cors';
import helmet from 'helmet';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { env } from './config/env.js';
import { ok } from './lib/http.js';
import { notFound, errorHandler } from './middleware/error.js';
import { generalApiLimiter } from './middleware/rateLimit.js';
import { requireAuthorizedAdminDevice } from './middleware/adminDeviceGuard.js';

import authRoutes from './modules/auth.js';
import userRoutes from './modules/users.js';
import merchantRoutes from './modules/merchants.js';
import publishRoutes from './modules/publish.js';
import membershipRoutes from './modules/membership.js';
import notificationRoutes from './modules/notifications.js';
import addressRoutes from './modules/addresses.js';
import aiRoutes from './modules/ai.js';
import adminRoutes from './modules/admin.js';
import uploadRoutes from './modules/upload.js';
import chatRoutes from './modules/chat.js';
import walletRoutes from './modules/wallet.js';
import signinRoutes from './modules/signin.js';
import homeRoutes from './modules/home.js';
import friendRoutes from './modules/friend.js';
import { publicAppVersionRouter, adminAppVersionRouter } from './modules/appVersion.js';
import { downloadPageRouter } from './modules/downloadPage.js';
import billingRoutes from './modules/billing.js';
import promotionsRoutes from './modules/promotions.js';
import categoryRoutes from './routes/category.js';
import dynamicsRoutes from './modules/dynamics.js';
import opsRoutes from './modules/ops.js';
import securityCenterRoutes from './modules/securityCenter.js';
import { opsRequestMetricsMiddleware } from './services/opsMonitor.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const uploadsDir = path.resolve(__dirname, '../public/uploads');
const assetsDir = path.resolve(__dirname, '../public/assets');
const apksDir = path.resolve(__dirname, '../public/apks');
fs.mkdirSync(uploadsDir, { recursive: true });
fs.mkdirSync(assetsDir, { recursive: true });
fs.mkdirSync(apksDir, { recursive: true });
fs.mkdirSync(env.privateStorageDir, { recursive: true });

function staticSecurityHeaders(res: express.Response, isDownload = false) {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Content-Security-Policy', 'sandbox');
  if (isDownload) {
    res.setHeader('Content-Disposition', 'attachment');
  }
}

export function createApp() {
  const app = express();

  app.set('trust proxy', 1);
  app.use(helmet({ crossOriginResourcePolicy: false }));

  // 生产环境严格按白名单放行 CORS，杜绝任意跨域反射
  app.use(
    cors({
      origin(origin, callback) {
        if (!origin) return callback(null, true); // 原生 App / 同源请求无 Origin
        if (!env.isProd || env.corsOrigins.includes(origin)) {
          return callback(null, true);
        }
        return callback(new Error('CORS origin not allowed'));
      },
      credentials: false,
    }),
  );

  app.use(express.json({ limit: '2mb' }));
  app.use(opsRequestMetricsMiddleware);
  app.use('/api', generalApiLimiter);

  // 严禁全量暴露 /public；仅暴露受沙箱安全头保护的公开资源目录
  app.use(
    ['/uploads', '/api/uploads'],
    express.static(uploadsDir, {
      setHeaders: (res) => staticSecurityHeaders(res, false),
    }),
  );
  app.use(
    ['/assets', '/api/assets'],
    express.static(assetsDir, {
      maxAge: '7d',
      setHeaders: (res) => staticSecurityHeaders(res, false),
    }),
  );
  app.use(
    ['/apks', '/api/apks'],
    express.static(apksDir, {
      setHeaders: (res, filePath) => {
        staticSecurityHeaders(res, true);
        if (filePath.toLowerCase().endsWith('.apk')) {
          const baseName = path.basename(filePath);
          res.setHeader('Content-Type', 'application/vnd.android.package-archive');
          res.setHeader('Content-Disposition', `attachment; filename="${baseName}"`);
        }
      },
    }),
  );

  // 官方分机型测试版下载与软著核验落地页（面向普通用户公开访问，零管理权限暴露）
  app.use(['/download', '/api/app/download'], downloadPageRouter);

  app.get('/api/health', (_req, res) =>
    ok(res, {
      status: 'up',
      version: '2.0.0',
      paymentMode: env.paymentMode,
      aiModerationEnabled: env.aiModerationEnabled,
      time: new Date().toISOString(),
    }),
  );

  app.get(['/api', '/api/'], (_req, res) =>
    ok(res, {
      name: '清远智慧同城生活服务平台 V2.0 商业正式版 API',
      version: '2.0.0',
      status: 'up',
    }),
  );

  app.use('/api/auth', authRoutes);
  app.use('/api/users', userRoutes);
  app.use('/api/categories', categoryRoutes);
  app.use('/api/merchants', merchantRoutes);
  app.use('/api/dynamics', dynamicsRoutes);
  app.use('/api/posts', publishRoutes);
  app.use('/api/membership', membershipRoutes);
  app.use('/api/notifications', notificationRoutes);
  app.use('/api/addresses', addressRoutes);
  app.use('/api/ai', aiRoutes);
  app.use('/api/upload', uploadRoutes);
  app.use('/api/chat', chatRoutes);
  app.use('/api/wallet', walletRoutes);
  app.use('/api/user/signin', signinRoutes);
  app.use('/api/home', homeRoutes);
  app.use('/api/friend', friendRoutes);
  app.use('/api/billing', billingRoutes);
  app.use('/api/promotions', promotionsRoutes);

  // 严格分离公开版本查询与管理员版本发布路由，且所有运营台接口强制三台硬件设备白名单准入
  app.use('/api/app', publicAppVersionRouter);
  app.use('/api/admin', requireAuthorizedAdminDevice);
  app.use('/api/admin/ops', opsRoutes);
  app.use('/api/admin/security-center', securityCenterRoutes);
  app.use('/api/admin', adminRoutes);
  app.use('/api/admin', adminAppVersionRouter);

  app.use(notFound);
  app.use(errorHandler);

  return app;
}
