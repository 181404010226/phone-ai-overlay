# Phone AI Overlay · 手机全局悬浮球 AI 助手

把电脑上满血运行的本地 AI 智能体（如 Antigravity CLI `agy`）装进 Android 手机的**全局悬浮球**。手机与电脑处于同一局域网 Wi-Fi，在任意界面长按悬浮球说话，松手自动抓取当前屏幕截图 + 原声语音直传电脑端 AI，结果以半透明浮窗回到手机屏幕上。

不局限于单一游戏场景——既可以在手机桌面/办公/刷网页时随手提**通用长需求、写代码、远程驱动电脑干活**，也可以在游戏对局中自动切换为**自定义动态建议浮窗**（内置《金铲铲之战 S19》自定义羁绊/主C主坦/换低费棋子插件作为示例，可自由扩展或替换）。

## 核心特性

- **零超时异步任务队列（告别 `timeout`）**：手机端 `POST /api/jobs` 在 `<100ms` 内拿到 `job_id`，改为每 `1.3s` 轻量轮询 `GET /api/jobs/<id>`。哪怕在手机上提了一个耗时几十分钟的编程/重构长需求，或者中途切 App、熄屏、Wi-Fi 短暂波动，客户端都会自动重连并实时显示耗时与执行步骤，顶栏支持随时点 **`⏹停止`** 中止任务。
- **原生多模态直传**：零本地 ASR/OCR 依赖，截图与 `.m4a` 原声语音直接交给多模态智能体并行读取。
- **双场景自动识别**：
  - **通用全能模式（`general`）**：在非游戏界面或提出开发/文档/日常长需求时，返回完整 Markdown 长回复，浮窗内支持顺滑触控滚动（无字数截断）。
  - **游戏自定义搭子模式（`tft` 示例插件）**：取消死板的整套模板卡，按当下局势动态输出「发展羁绊方向 + 主C/主坦与核心装 + 优先补抓棋子 + 建议替换的低费棋子」及可选海克斯 3 选 1。
- **极简交互与防误触**：
  - **长按悬浮球**：开始录音，滑开即可取消，松手自动截屏并发送；
  - **单击悬浮球**：仅展开/隐藏浮窗，不会误触发截屏；
  - **拖拽悬浮球 / 浮窗顶栏**：任意停靠屏幕边缘。
- **局域网双热更新**：
  - 浮窗页面（`gateway/hud.html`）由电脑网关 `/hud` 实时下发，改完样式无需重装 App；
  - 手机端首页支持检测 `/api/version` 并通过 Wi-Fi 一键拉取 `/api/apk` 覆盖安装新版 APK。
- **零依赖极简架构**：电脑端网关仅使用 Python 3.10+ 标准库；Android 端不依赖 Gradle，纯 JDK 17 + Android SDK 直接编译出约 100–300 KB 的极轻量 APK。

## 工作架构

```text
┌─────────────────────────────┐         LAN Wi-Fi HTTP         ┌────────────────────────────────────┐
│   Android 全局悬浮球 App     │ ──── POST /api/jobs (<100ms) ─▶│   Python 局域网异步网关 (server.py) │
│  · MediaProjection 截屏      │ ◀─── GET /api/jobs/<id> (1.3s) │  · 异步任务队列 + 实时进度解析       │
│  · MediaRecorder 原声录音    │ ◀─── GET /hud (热更浮窗 UI)    │  · 持久化 stream-json 会话管理       │
│  · WebView HUD + 原生兜底    │                                │  · 可插拔场景 Prompt (通用 / 游戏)   │
└─────────────────────────────┘                                └─────────────────┬──────────────────┘
                                                                                 │ stdio stream-json
                                                                                 ▼
                                                               ┌────────────────────────────────────┐
                                                               │     本地 AI 智能体 (agy CLI)         │
                                                               │  · 原生读图 + 听原声语音            │
                                                               │  · 支持多轮上下文与长任务执行        │
                                                               └────────────────────────────────────┘
```

## 快速开始

### 1. 准备工作（电脑端）

- Python 3.10+
- 已安装并登录 [Antigravity CLI (`agy`)](https://antigravity.google/docs/cli/reference.md)（运行 `agy login --status` 确认登录态正常）

### 2. 启动局域网网关

```bash
# 默认标准权限模式（安全默认，适合日常问答与游戏场景）
python gateway/server.py --host 0.0.0.0 --port 18765

# 如需在手机端直接远程触发电脑读写文件/执行命令等长任务，可显式开启完全权限并指定工作目录：
python gateway/server.py --host 0.0.0.0 --port 18765 --workdir /path/to/your/workspace --full-permissions
```

常用参数与环境变量：

| 参数 / 环境变量 | 说明 | 默认值 |
| --- | --- | --- |
| `--host` / `--port` | 监听地址与端口（环境变量 `AI_OVERLAY_PORT`） | `0.0.0.0` / `18765` |
| `--model` | 默认极速档位模型（环境变量 `AI_OVERLAY_MODEL`） | `gemini-4-neon-medium` |
| `--high-model` | 深度思考档位模型（环境变量 `AI_OVERLAY_HIGH_MODEL`） | `gemini-4-neon-xhigh` |
| `--workdir` | AI 智能体默认工作目录 | 仓库根目录 |
| `--full-permissions` | 向 `agy` 传递 `--mode auto --dangerously-skip-permissions`（允许无交互自动执行工具） | 关闭（需显式开启） |
| `AGY_PROXY_URL` | 可选，显式指定供 `agy` 使用的 HTTP 代理地址 | 继承系统环境变量 |

启动后终端会打印当前局域网地址（例如 `http://192.168.1.100:18765`），浏览器访问该地址即可打开内置测试页与健康状态检查。

### 3. 安装与连接 Android 手机端

在 [Releases](https://github.com/181404010226/phone-ai-overlay/releases) 下载 `PhoneAIOverlay-v1.4.2.apk`（Android 8.0+）或按下方步骤从源码构建：

1. 安装并打开 App，将顶部网关地址改为电脑局域网 IP（如 `http://192.168.1.100:18765`）。
2. 点 **「1. 测试网关连通」**，确认显示已就绪。
3. 点 **「2. 开启悬浮窗权限」**，并允许麦克风权限。
4. 点 **「3. 启动 AI 悬浮球助手」**，授予录屏权限后即可切到任意 App 或桌面使用。

> **网络与安全边界：** 本工具面向个人可信任家庭局域网设计，未内置公网鉴权与 TLS 加密。请**仅在可信任的本地 Wi-Fi 内使用**，切勿将 `18765` 端口映射到公网或在公共 Wi-Fi 下开启 `--full-permissions` 模式。

## 源码结构

| 目录 / 文件 | 内容 |
| --- | --- |
| `gateway/server.py` | 零依赖 Python 异步任务网关（`/api/jobs`、`/api/jobs/<id>`、`/cancel`、`/hud`、`/health`、`/api/apk`） |
| `gateway/hud.html` | 局域网热更新 WebView 浮窗界面（支持实时进度、Markdown 长回复、自定义游戏建议卡） |
| `gateway/s19_comp_db.py` / `s19_knowledge.py` | 双场景提示词与内置游戏示例插件（《金铲铲 S19》自定义羁绊/核心位/替换低费参考） |
| `android/` | 零 Gradle 原生 Java Android 工程（悬浮球、MediaProjection 截屏、AAC 录音、断网重连轮询、APK 热更新） |
| `scripts/build_apk.py` | 零 Gradle 一键编译签名脚本（自动探测 JDK 17 与 Android SDK，自动生成本地测试密钥库） |
| `tests/test_gateway.py` | 网关单元测试（双场景归一化、Mock 异步接口、自定义计划结构校验） |

## 从源码构建与测试

### 运行单元测试

```bash
python -m unittest discover -s tests -v
```

### 从源码编译 Android APK（无需 Gradle）

需要 JDK 17 与 Android SDK（Platform 35 + Build Tools 34/35），通过 `JAVA_HOME` 与 `ANDROID_SDK_ROOT`（或 `ANDROID_HOME`）指定路径即可：

```bash
python scripts/build_apk.py
```

首次构建会自动在本地生成未纳入版本控制的调试签名密钥库，并在 `dist/` 与 `gateway/` 下产出 V2+V3 签名 APK（`PhoneAIOverlay-v1.4.2.apk`）。

### 自定义游戏图标（可选）

公开仓库不包含第三方游戏美术资源，浮窗会自动使用清晰的分费彩色徽章显示棋子与装备名。如需本地启用自定义图标，可将图片与 `index.json` 放入 `android/assets/icons/` 后重新执行 `python scripts/build_apk.py`。

## License

[MIT](LICENSE)
