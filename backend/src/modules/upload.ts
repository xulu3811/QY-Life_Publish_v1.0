import { Router } from 'express';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import multer from 'multer';
import { v4 as uuidv4 } from 'uuid';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAdminAuth, requireAdminRole, requireAuth } from '../middleware/auth.js';
import { requireAuthorizedAdminDevice } from '../middleware/adminDeviceGuard.js';
import { uploadLimiter } from '../middleware/rateLimit.js';
import { verifyPrivateFileToken } from '../lib/jwt.js';
import { env } from '../config/env.js';

const router = Router();

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const UPLOAD_DIR = path.resolve(__dirname, '../../public/uploads');
const APK_DIR = path.resolve(__dirname, '../../public/apks');
const PRIVATE_DIR = env.privateStorageDir;
const CHAT_MEDIA_DIR = path.resolve(PRIVATE_DIR, 'chat_media');

for (const dir of [UPLOAD_DIR, APK_DIR, PRIVATE_DIR, CHAT_MEDIA_DIR]) {
  fs.mkdirSync(dir, { recursive: true });
}

const ALLOWED_IMAGE_EXTS = new Set(['.jpg', '.jpeg', '.png', '.webp', '.gif', '.heic', '.heif']);
const ALLOWED_AUDIO_EXTS = new Set(['.m4a', '.mp3', '.aac', '.wav', '.ogg']);

/** 魔数（Magic Bytes）真实文件头校验，彻底杜绝伪造 mimetype/后缀上传脚本（支持 JPG/PNG/WebP/GIF/HEIC） */
function detectImageMagic(buf: Buffer): 'jpeg' | 'png' | 'webp' | 'gif' | 'heic' | null {
  if (buf.length < 12) return null;
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) return 'jpeg';
  if (buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4e && buf[3] === 0x47) return 'png';
  if (buf.subarray(0, 4).toString('ascii') === 'RIFF' && buf.subarray(8, 12).toString('ascii') === 'WEBP') return 'webp';
  const gif = buf.subarray(0, 6).toString('ascii');
  if (gif === 'GIF87a' || gif === 'GIF89a') return 'gif';
  if (buf.subarray(4, 8).toString('ascii') === 'ftyp') {
    const brand = buf.subarray(8, 12).toString('ascii').toLowerCase();
    if (['heic', 'heix', 'hevc', 'mif1', 'msf1', 'avif'].includes(brand)) return 'heic';
  }
  return null;
}

function detectAudioMagic(buf: Buffer): boolean {
  if (buf.length < 12) return false;
  // MP3 ID3 / frame sync
  if (buf.subarray(0, 3).toString('ascii') === 'ID3' || (buf[0] === 0xff && (buf[1] & 0xe0) === 0xe0)) return true;
  // WAV RIFF..WAVE
  if (buf.subarray(0, 4).toString('ascii') === 'RIFF' && buf.subarray(8, 12).toString('ascii') === 'WAVE') return true;
  // OGG
  if (buf.subarray(0, 4).toString('ascii') === 'OggS') return true;
  // M4A / MP4 ISO Base Media ('ftyp' at byte 4)
  if (buf.subarray(4, 8).toString('ascii') === 'ftyp') return true;
  return false;
}

async function detectApkZipMagic(filePath: string): Promise<boolean> {
  const fh = await fs.promises.open(filePath, 'r');
  try {
    const header = Buffer.alloc(4);
    const { bytesRead } = await fh.read(header, 0, 4, 0);
    return bytesRead === 4 && header[0] === 0x50 && header[1] === 0x4b && header[2] === 0x03 && header[3] === 0x04;
  } finally {
    await fh.close();
  }
}

/** 流式计算 SHA-256 与 MD5，避免 150MB 同步 readFileSync 阻塞事件循环 */
function hashFileStream(filePath: string): Promise<{ sha256: string; md5: string }> {
  return new Promise((resolve, reject) => {
    const sha = crypto.createHash('sha256');
    const md5 = crypto.createHash('md5');
    const stream = fs.createReadStream(filePath);
    stream.on('data', (chunk) => {
      sha.update(chunk);
      md5.update(chunk);
    });
    stream.on('end', () => resolve({ sha256: sha.digest('hex'), md5: md5.digest('hex') }));
    stream.on('error', reject);
  });
}

/** 尝试通过 sharp 重编码去 EXIF/防多态图，若原生模块不可用则保留已验真魔数的安全图 */
async function sanitizeAndWriteImage(buffer: Buffer, destDir: string): Promise<{ filename: string; sha256: string }> {
  const kind = detectImageMagic(buffer);
  if (!kind) {
    throw new ApiError(400, '非法图像文件：文件头校验未通过（仅支持真实 JPG/PNG/WebP/GIF）');
  }

  let outputBuffer = buffer;
  let ext = kind === 'jpeg' ? '.jpg' : `.${kind}`;

  try {
    const sharpMod = await import('sharp');
    const sharp = sharpMod.default;
    outputBuffer = await sharp(buffer).rotate().webp({ quality: 82 }).toBuffer();
    ext = '.webp';
  } catch {
    if (kind === 'heic') {
      throw new ApiError(400, 'HEIC 图片转码失败，请使用标准 JPG/PNG/WebP 图片重试');
    }
    // 保持原始已通过魔数校验的图像字节
  }

  const filename = `${uuidv4()}${ext}`;
  const fullPath = path.resolve(destDir, filename);
  await fs.promises.writeFile(fullPath, outputBuffer);
  const sha256 = crypto.createHash('sha256').update(outputBuffer).digest('hex');
  return { filename, sha256 };
}

const memoryImageUpload = multer({
  storage: multer.memoryStorage(),
  limits: { fileSize: 15 * 1024 * 1024 },
  fileFilter: (_req, file, cb) => {
    const ext = path.extname(file.originalname || '').toLowerCase();
    const mimeOk =
      file.mimetype.startsWith('image/') ||
      file.mimetype === 'application/octet-stream';
    if (mimeOk || ALLOWED_IMAGE_EXTS.has(ext)) {
      cb(null, true);
    } else {
      cb(new ApiError(400, '只允许上传合法图片格式 (.jpg, .jpeg, .png, .webp, .gif)'));
    }
  },
});

const memoryAudioUpload = multer({
  storage: multer.memoryStorage(),
  limits: { fileSize: 5 * 1024 * 1024 },
  fileFilter: (_req, file, cb) => {
    const ext = path.extname(file.originalname).toLowerCase();
    if (file.mimetype.startsWith('audio/') && ALLOWED_AUDIO_EXTS.has(ext)) {
      cb(null, true);
    } else {
      cb(new ApiError(400, '只允许上传合法音频格式 (.m4a, .mp3, .aac, .wav, .ogg)'));
    }
  },
});

/** 严格固定使用 .apk 后缀 + 逻辑与（&&）校验，彻底封堵同源存储型 XSS */
const apkUpload = multer({
  storage: multer.diskStorage({
    destination: (_req, _file, cb) => cb(null, APK_DIR),
    filename: (_req, _file, cb) => cb(null, `qylife_${Date.now()}_${uuidv4().slice(0, 8)}.apk`),
  }),
  limits: { fileSize: 150 * 1024 * 1024 },
  fileFilter: (_req, file, cb) => {
    const ext = path.extname(file.originalname).toLowerCase();
    const mimeOk =
      file.mimetype === 'application/vnd.android.package-archive' ||
      file.mimetype === 'application/octet-stream';
    if (ext === '.apk' && mimeOk) {
      cb(null, true);
    } else {
      cb(new ApiError(400, '仅允许上传合法 .apk 安装包文件'));
    }
  },
});

/** POST /api/upload — 公开业务图片上传（帖子配图、头像等，固定 env.publicBaseUrl 杜绝 Host 头投毒） */
router.post(
  '/',
  requireAuth,
  uploadLimiter,
  memoryImageUpload.single('image'),
  asyncHandler(async (req, res) => {
    if (!req.file) throw new ApiError(400, '未找到上传的图片文件');
    const { filename, sha256 } = await sanitizeAndWriteImage(req.file.buffer, UPLOAD_DIR);
    return ok(res, { url: `${env.publicBaseUrl}/uploads/${filename}`, mediaHash: sha256 });
  }),
);

/** POST /api/upload/batch — 批量帖子配图上传（最多 9 张） */
router.post(
  '/batch',
  requireAuth,
  uploadLimiter,
  memoryImageUpload.array('images', 9),
  asyncHandler(async (req, res) => {
    const files = req.files as Express.Multer.File[] | undefined;
    if (!files?.length) throw new ApiError(400, '未找到上传的图片文件');
    const urls: string[] = [];
    const hashes: string[] = [];
    for (const file of files) {
      const { filename, sha256 } = await sanitizeAndWriteImage(file.buffer, UPLOAD_DIR);
      urls.push(`${env.publicBaseUrl}/uploads/${filename}`);
      hashes.push(sha256);
    }
    return ok(res, { urls, hashes });
  }),
);

/** POST /api/upload/private — 私有合规文件上传（身份证照/营业执照/微信付款凭证，存入非公开目录） */
router.post(
  '/private',
  requireAuth,
  uploadLimiter,
  memoryImageUpload.single('image'),
  asyncHandler(async (req, res) => {
    if (!req.file) throw new ApiError(400, '未找到上传的私有凭证图片');
    const bucket = String(req.body?.bucket || 'kyc').replace(/[^a-z0-9_-]/gi, '') || 'kyc';
    const subDir = path.resolve(PRIVATE_DIR, bucket);
    if (!subDir.startsWith(PRIVATE_DIR)) throw new ApiError(400, '非法存储分组');
    fs.mkdirSync(subDir, { recursive: true });

    const { filename, sha256 } = await sanitizeAndWriteImage(req.file.buffer, subDir);
    const privateKey = `${bucket}/${filename}`;
    return ok(res, { privateKey, mediaHash: sha256 });
  }),
);

/** GET /api/upload/private/:token — 校验授权硬件设备 + 5 分钟管理员签名票据后安全流式读取私有图片 */
router.get(
  '/private/:token',
  requireAuthorizedAdminDevice,
  asyncHandler(async (req, res) => {
    let payload;
    try {
      payload = verifyPrivateFileToken(req.params.token);
    } catch {
      throw new ApiError(403, '私有文件访问令牌无效或已过期');
    }

    const fullPath = path.resolve(PRIVATE_DIR, payload.fileKey);
    if (!fullPath.startsWith(PRIVATE_DIR) || !fs.existsSync(fullPath)) {
      throw new ApiError(404, '私有文件不存在或已销毁');
    }

    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('Content-Security-Policy', 'sandbox');
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.sendFile(fullPath);
  }),
);

/** POST /api/upload/upload-image — 聊天图片上传（带 SHA-256 媒体防篡改摘要） */
router.post(
  '/upload-image',
  requireAuth,
  uploadLimiter,
  memoryImageUpload.single('image'),
  asyncHandler(async (req, res) => {
    if (!req.file) throw new ApiError(400, '未找到上传的图片文件');
    const { filename, sha256 } = await sanitizeAndWriteImage(req.file.buffer, UPLOAD_DIR);
    return ok(res, { url: `${env.publicBaseUrl}/uploads/${filename}`, mediaHash: sha256 });
  }),
);

/** POST /api/upload/audio — 聊天语音上传（魔数校验 + SHA-256 摘要） */
router.post(
  '/audio',
  requireAuth,
  uploadLimiter,
  memoryAudioUpload.single('audio'),
  asyncHandler(async (req, res) => {
    if (!req.file) throw new ApiError(400, '未找到上传的音频文件');
    if (!detectAudioMagic(req.file.buffer)) {
      throw new ApiError(400, '非法音频文件：文件头魔数校验未通过');
    }
    const ext = path.extname(req.file.originalname).toLowerCase();
    const safeExt = ALLOWED_AUDIO_EXTS.has(ext) ? ext : '.m4a';
    const filename = `${uuidv4()}${safeExt}`;
    const fullPath = path.resolve(UPLOAD_DIR, filename);
    await fs.promises.writeFile(fullPath, req.file.buffer);
    const sha256 = crypto.createHash('sha256').update(req.file.buffer).digest('hex');
    return ok(res, { url: `${env.publicBaseUrl}/uploads/${filename}`, mediaHash: sha256 });
  }),
);

/** POST /api/upload/admin — 管理员上传公开运营图片（如 Banner、商户微信收款码） */
router.post(
  '/admin',
  requireAuthorizedAdminDevice,
  requireAdminAuth,
  requireAdminRole('admin', 'finance'),
  memoryImageUpload.single('image'),
  asyncHandler(async (req, res) => {
    if (!req.file) throw new ApiError(400, '未找到上传的图片文件');
    const { filename, sha256 } = await sanitizeAndWriteImage(req.file.buffer, UPLOAD_DIR);
    return ok(res, { url: `${env.publicBaseUrl}/uploads/${filename}`, mediaHash: sha256 });
  }),
);

/** POST /api/upload/apk — 管理员上传 Android APK（强制 ZIP/APK 魔数 + 流式 SHA-256） */
router.post(
  '/apk',
  requireAuthorizedAdminDevice,
  requireAdminAuth,
  requireAdminRole('admin'),
  apkUpload.single('apk'),
  asyncHandler(async (req, res) => {
    if (!req.file) throw new ApiError(400, '未找到上传的 APK 文件');

    const isZip = await detectApkZipMagic(req.file.path);
    if (!isZip) {
      await fs.promises.unlink(req.file.path).catch(() => {});
      throw new ApiError(400, '非法 APK 文件：ZIP/APK 文件头校验失败');
    }

    const { sha256, md5 } = await hashFileStream(req.file.path);
    const url = `${env.publicBaseUrl}/apks/${req.file.filename}`;
    return ok(res, {
      url,
      fileSize: req.file.size,
      sha256,
      md5,
      filename: req.file.filename,
    });
  }),
);

export function deletePrivateFileSafe(privateKey?: string | null): void {
  if (!privateKey) return;
  const fullPath = path.resolve(PRIVATE_DIR, privateKey);
  if (fullPath.startsWith(PRIVATE_DIR) && fs.existsSync(fullPath)) {
    fs.unlinkSync(fullPath);
  }
}

export default router;
