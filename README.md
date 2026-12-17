# DayByDay · 日积（成长档案）

一款**本地优先、可完全离线使用**的原生 Android 个人成长、收支与生活档案应用，基于 Kotlin + Jetpack Compose + Room 构建。无需账号与云端服务器，所有记录、照片、账本与备份均保存在用户自己的设备本地。

---

## 核心功能

应用采用五栏统一导航架构（首页、成长、AI 助手、记账、我的）：

- **首页（每日概览）**
  - 汇总当日的时间投入、收支情况、日记与健康状态，支持按日期回顾与快速记录。
- **成长档案（五大子模块 + 沉浸画廊）**
  - **展示**：时间轴、相册视图、收藏夹、原图查看与缩放，支持基于 Google ML Kit 的离线图片中文 OCR 文字提取。
  - **计划**：一万小时累计目标、独立周期计划（周 / 月 / 36 个 10 天）、成长项目与自定义指标追踪、计时器与补录。
  - **日记**：支持日记、周记、复盘、月记与模板编辑，内置多内容块、清单与统计数据引用，自动保存草稿与手帐猫状态反馈。
  - **健康**：日常睡眠、心情、饮水等健康数据记录、趋势统计与 CSV 导出。
  - **统计与画廊**：多维时间/项目统计分析、年度回顾，以及基于内置 WebView（`hall.html`）的沉浸式成长回廊与作品对比视图。
- **AI 助手（可选辅助）**
  - 支持配置兼容 OpenAI / DeepSeek 协议的接口，通过自然语言快速记账、录入成长记录或进行条件查询；支持 Markdown 流式展示。
  - **不阻塞离线核心功能**：不配置 API Key 仍可完整使用本地全部功能；API Key 仅通过 Android Keystore（`SecureAiKeyStore`）加密保存在本机，仓库内不包含任何密钥。
- **收支记账**
  - 支持多账本、多账户管理、自定义收支分类、预算、存钱目标、周期性交易以及账单解析导入。
- **个性化与数据安全**
  - 内置 **7 套主题**（奶油米杏、雾霾蓝灰、豆沙玫瑰、淡紫雾调、极简黑白、原版青绿、深夜炭灰）与连续字号缩放（90%–130%）。
  - 支持调用设备系统锁屏验证（`KeyguardManager`）保护应用访问。
  - 支持完整 ZIP 压缩包本地导出与事务级校验恢复（含数据库与关联媒体）。

---

## 技术栈

| 类别 | 技术选型 |
| --- | --- |
| 语言与 UI | Kotlin `1.9.24`、Jetpack Compose（BOM `2024.10.01`）、Material 3 |
| 本地存储 | Room `2.6.1`（SQLite，Schema v6 增量迁移）、DataStore Preferences |
| 异步与架构 | Kotlin Coroutines、Lifecycle ViewModel、Navigation Compose |
| 媒体与文本 | Coil `2.7.0`、CommonMark `0.24.0`、ML Kit 中文识别 `16.0.1` |
| SDK 与构建 | `minSdk 26`、`targetSdk 35`、`compileSdk 35`、Java 17、AGP `8.7.3`、Gradle `8.9` |

---

## 项目结构

```text
app/src/main/
├── assets/
│   ├── museum/hall.html        # 成长回廊 WebView 页面
│   └── pets/                   # 桌面/状态宠物序列帧资源
├── java/com/growtharchive/
│   ├── ai/                     # AI 协议解析、流式客户端、本地加密密钥存储
│   ├── app/                    # MainActivity、导航骨架、AppContainer、ViewModel
│   ├── data/                   # Room 数据库 (v6)、DAO、实体、增量迁移、账单解析
│   ├── design/                 # 7 套主题配色与字体缩放规范
│   ├── domain/                 # 业务规则、统计服务、备份校验模型
│   └── feature/
│       ├── ai/                 # AI 助手页面与 Markdown 渲染
│       ├── finance/            # 收支记账、预算与账单界面
│       ├── growth/             # 成长项目与周期计划界面
│       ├── health/             # 个人健康记录界面
│       ├── home/               # 首页每日概览
│       ├── journal/            # 日记与复盘编辑器
│       ├── museum/             # 成长画廊桥接页面
│       ├── records/            # 展示时间轴、相册、收藏与图片管理
│       ├── settings/           # 我的 / 设置、ZIP 备份与恢复
│       └── statistics/         # 数据分析与年度回顾
└── res/                        # 图标、主题样式与资源文件
```

Room 数据库 Schema 历史记录位于 `app/schemas/com.growtharchive.data.ArchiveDatabase/`（`1.json` – `6.json`）。

---

## 本地构建与运行

### 环境要求

- **JDK**：17（或兼容 AGP 8.7 的 JDK 17/21）
- **Android SDK**：Platform 35（在 Android Studio 打开或自行创建被 `.gitignore` 忽略的 `local.properties` 指定 `sdk.dir`）
- **Gradle**：项目自带 Gradle Wrapper（`8.9`）

### 常用命令

```powershell
# 运行本地单元测试
.\gradlew.bat :app:testDebugUnitTest

# 构建 Debug APK
.\gradlew.bat :app:assembleDebug

# 构建 Release APK
.\gradlew.bat :app:assembleRelease
```

### 发布签名配置（可选）

如需构建带正式签名的 Release 包，请勿将密钥或密码提交到 Git，按以下步骤在本地配置即可：

1. 复制 `keystore.properties.example` 为 `keystore.properties`（已在 `.gitignore` 中忽略）。
2. 在 `keystore.properties` 中填入你的签名库路径、别名与密码：
   ```properties
   storeFile=../path/to/your-release.keystore
   storePassword=YOUR_STORE_PASSWORD
   keyAlias=YOUR_KEY_ALIAS
   keyPassword=YOUR_KEY_PASSWORD
   ```
3. 执行 `.\gradlew.bat :app:assembleRelease`。
