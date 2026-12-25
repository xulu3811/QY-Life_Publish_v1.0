# 清远智慧同城生活服务平台（V1.0 商业基线）

面向清远八县市区的同城分类信息与本地生活服务撮合平台，包含 **清远同城 C 端 Android App**、**清远运营台原生 Android 管理端**、**Web 运营管控台** 及 **Node.js + TypeScript + Prisma 全栈后端**。

## 仓库目录结构

| 目录 | 说明 | 核心技术栈 |
| --- | --- | --- |
| [`android/`](android/) | **清远同城 C 端 APP**（`com.qingyuan.lslife`，当前基线 `v2.7`） | Kotlin · Jetpack Compose · Material 3 · Hilt · Retrofit · Room |
| [`admin-android/`](admin-android/) | **清远运营台原生管理端**（`com.qingyuan.lslife.admin`，当前基线 `v2.1`） | Kotlin · Compose · MVI · OkHttp SPKI Pinning · WorkManager / WSS 实时哨兵 |
| [`admin-web/`](admin-web/) | **清远运营台 Web 管控后台** | React 18 · TypeScript · Vite |
| [`backend/`](backend/) | **全栈商业后端服务**（REST API + WebSocket 实时通信 + 运维安全中心） | Node.js 20+ · Express · TypeScript · Prisma · PostgreSQL · Redis |
| [`docs/`](docs/) | 架构手册、开发者指南与合规上线检查清单 | Markdown |

## 核心架构特性

- **纯净分类信息撮合模式**：聚焦本地信息发布、同城浏览、推广置顶、清远币（PC，`10 PC = 1 元人民币`）与商家蓝 V 认证，不涉足购物车/物流发货等电商交易闭环。
- **原生轻量化位置解析**：无第三方沉重地图 SDK 依赖，基于原生定位与本地行政区划字典（`pcas.json` + 清远八县市区乡镇离线坐标表）自动识别县区与乡镇街道。
- **无模式动态属性表单**：PostgreSQL `JSONB` 配合 `CategorySchemaRegistry` / `SchemaEngine`，免发版动态扩展多品类结构化筛选与发布字段。
- **端到端加密通信与审核防线**：WebSocket 实时 IM（载荷加密 + 级联哈希存证）、L1 DFA 敏感词引擎、实名与商家资质加密存储与人工审批流。
- **全链路运维与安全保障**：后台内置服务器硬件/端口/进程实时哨兵（WSS 秒级预警）、Nginx 恶意探针识别、已发布商品/服务全量治理、商户微信收款核销以及应用签名/OTA 自动升级页（`/download`）。

## 快速开始

> ⚠️ 仓库已剔除 `.env`、签名密钥、`.apk` 安装包与本地构建缓存（`node_modules/`、`build/`、`.gradle/` 等）。本地运行或打包前请先配置环境变量。

### 1. 后端服务 (`backend/`)

```bash
cd backend
cp .env.example .env
# 编辑 .env 填入 PostgreSQL、Redis 与随机 64 位十六进制密钥
npm install
npx prisma generate
npx prisma db push
npm run seed
npm run build
npm test
npm start
```

### 2. Web 运营台 (`admin-web/`)

```bash
cd admin-web
npm install
npm run dev      # 本地开发
npm run build    # 生产构建输出至 dist/
```

### 3. Android 客户端 (`android/` & `admin-android/`)

使用 **Android Studio（JDK 17）** 打开对应目录，或执行 Gradle 构建（如需打签名正式版，请在外部安全目录准备签名配置，切勿将 `.jks` / `signing.properties` 提交至代码仓库）：

```bash
# C 端 APP（清远同城）
cd android
./gradlew assembleRelease

# 原生管理端（清远运营台）
cd admin-android
./gradlew assembleRelease
```

## 安全与开源排除说明

为保证代码库轻量与安全合规，推送前已自动过滤：
- 密钥与隐私配置：`.env`、`signing.properties`、`*.jks`、`*.key`、服务端私钥证书；
- 编译产物与依赖缓存：`node_modules/`、`dist/`、`build/`、`app/build/`、`.gradle/`、`.kotlin/`、`releases/*.apk`；
- 非源码大文件与临时产物：未引用设计底图（`assets/`）、软著排版 `.docx` 文档、用户上传目录与日志。
