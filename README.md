# Linux命令手册

手机上的 Linux 命令学习手册：229 条命令离线查、14 个项目教程跟着练、内置真终端直接敲，还能接自己的 AI 供应商问命令。纯本地运行，无账号、无服务器，断网全可用。

[中文](#中文) · [English](#english)

当前版本 **v3.20.3**，包名 `com.yuez.linuxzs`，Android 5.0（API 21）及以上，arm64 / x86_64 双架构终端。

## 中文

### 界面预览（v3.20.3）

| 首页 | 命令详情 | 分类 |
| --- | --- | --- |
| ![首页](docs/screenshots/01-home.svg) | ![命令详情](docs/screenshots/02-command-detail.svg) | ![分类](docs/screenshots/03-category.svg) |

| 项目教程 | 内置终端 | 终端菜单 |
| --- | --- | --- |
| ![项目教程](docs/screenshots/04-tutorial.svg) | ![内置终端](docs/screenshots/05-terminal.svg) | ![终端菜单](docs/screenshots/06-terminal-menu.svg) |

| 更多与设置 | AI 助手 |
| --- | --- |
| ![更多与设置](docs/screenshots/07-settings.svg) | ![AI 助手](docs/screenshots/08-ai-assistant.svg) |

### 功能

- **229 条命令，13 个分类**：文件目录、文本处理、系统信息、系统运维、网络工具、权限用户、进程作业、Shell、Shell 语法、编辑器、压缩归档、软件包管理、开发工具；基础 103 条、进阶 126 条。
- **每条命令讲透**：别名、用法格式、常用参数与要点（带类型标注）、典型场景、至少 5 个示例、提示与易错警告、相关命令对称跳转；标注在内置终端里能不能真跑、受限在哪。
- **搜索与学习进度**：按命令名、别名、描述、场景全字段搜索，带搜索历史；收藏、标记已掌握、最近浏览，分类页看学习百分比，首页有今日推荐和继续学习。
- **14 个项目教程，共 116 步**：安装 Linux 操作系统、使用 Linux 命令、管理文件与目录、管理文本文件、配置网络功能、管理软件包与进程、管理用户和用户组、管理权限与所有者、管理磁盘分区与文件系统、编写 shell 脚本、配置 DHCP / DNS / FTP 服务器、部署前后端分离的应用系统。每步有目标、命令、预期结果和注意事项，可标记完成、记进度，命令可一键送进终端练。
- **内置真终端**：PTY + BusyBox，真实 shell（mksh），不是模拟输入框。VT100/xterm 子集模拟：备用屏、回滚、真彩色、鼠标、括号粘贴、OSC 8/52；`vi`、`top`、`less` 都能跑。快捷键栏（Esc / Tab / Alt / Ctrl-C / Ctrl-D / `:wq` 等）、长按选字复制、字号捏合调整、6 种配色、AI 协助带屏幕内容提问、命令插入返回原会话不新开。
- **AI 助手（自带供应商）**：本地配置 OpenAI 兼容接口（DeepSeek、OpenAI、Gemini、OpenRouter、硅基流动、自定义网关等），Base URL 可改，http / https 都可；拉模型勾选添加、已添加不被刷新覆盖、手动输入、模型搜索与分页、收藏星标、上下文长度与压缩设置；流式回复、思考折叠展开、Markdown 渲染、历史会话本地保存、杀进程可恢复；token 用量只认供应商返回的真实 usage，不本地编造。API Key 经 AndroidKeyStore AES-GCM 加密存本机，不上传任何自有服务器（本应用没有服务器）。
- **外观**：浅色 / 深色 / 跟随系统，横屏、大字体、窄屏适配，动画与图标统一。

### 诚实说明（做不到的不装）

- 终端是 BusyBox 环境，以普通应用身份运行在应用沙盒里：只能访问公共目录与自己的沙盒，`/etc`、`/var` 等系统目录不存在；不能装软件包（没有 apt / yum / pip），跑不了 docker / systemctl 这类系统服务命令。详情页对每条命令都标注了「可运行 / 受限运行 / 仅讲概念」和原因。
- `vim` 是 BusyBox `vi` 的别名，基本编辑可用，插件、分屏、`:set` 等高级功能没有。
- 教程里涉及虚拟机、服务器配置的步骤（装系统、DHCP/DNS/FTP 等）在手机终端里只能看和练等价命令，真机房环境要自己搭。
- AI 功能需要你自己提供供应商和 Key，应用不内置任何 Key、不代付额度；不配 AI 时其余功能完全不受影响。
- 本仓库只有客户端源码；APK 由作者在 Releases 发布（或按下方说明自己编译，debug 签名与正式版签名不同，覆盖安装前需先卸载正式版，数据会丢）。

### 构建

纯 Java 动态 UI，无 Gradle、无第三方库，构建脚本直接调 Android SDK 工具链：

```bash
bash build.sh
```

需要 JDK 17+ 和 Android SDK（build-tools + platforms）。SDK 不在默认位置时设置 `ANDROID_HOME`。不设置签名环境变量时用 debug keystore 签名（仅供本地测试）；正式签名通过环境变量传入，密钥不进仓库：

```bash
KEYSTORE=/path/to/your.jks STORE_PASS=... KEY_ALIAS=... KEY_PASS=... bash build.sh
```

产物在 `out/LinuxHandbook-v3.20.3.apk`。终端二进制（BusyBox / PTY）在仓库里以 base64 文本（`*.b64`）存放，`build.sh` 构建前自动解码并校验 SHA-256。`tools/pty.c` 是 x86_64 终端 PTY 助手的源码（NDK 编译）。

### 项目结构

```
app/src/main/java/com/yuez/linuxzs/   全部 Java 源码（动态 UI）
app/src/main/assets/data/             commands.json（229 条）/ projects.json（14 项目 116 步）
app/src/main/assets/terminal/         BusyBox + PTY 二进制的 base64（arm64 / x86_64，构建时解码）
app/src/main/res/                     图标、动画、主题
tools/pty.c                           PTY 助手源码
build.sh                              构建脚本
docs/screenshots/                     README 截图
```

### 许可证

本项目源码以 [MIT](LICENSE) 发布。内置的 BusyBox 二进制是 GPLv2 软件，PTY 助手与其它第三方组件见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

---

## English

**Linux Handbook** is an offline Linux command learning app for Android: look up 229 commands, follow 14 hands-on project tutorials (116 steps), practice in a real built-in terminal, and optionally connect your own AI provider to ask questions. Fully local — no account, no server, works offline.

Current version **v3.20.3**, package `com.yuez.linuxzs`, Android 5.0 (API 21)+, terminal binaries for arm64 and x86_64.

### Screenshots (v3.20.3)

| Home | Command detail | Categories |
| --- | --- | --- |
| ![Home](docs/screenshots/01-home.svg) | ![Command detail](docs/screenshots/02-command-detail.svg) | ![Categories](docs/screenshots/03-category.svg) |

| Tutorials | Built-in terminal | Terminal menu |
| --- | --- | --- |
| ![Tutorials](docs/screenshots/04-tutorial.svg) | ![Terminal](docs/screenshots/05-terminal.svg) | ![Terminal menu](docs/screenshots/06-terminal-menu.svg) |

| Settings | AI assistant |
| --- | --- |
| ![Settings](docs/screenshots/07-settings.svg) | ![AI assistant](docs/screenshots/08-ai-assistant.svg) |

Note: the app UI and command content are in Chinese.

### Features

- **229 commands in 13 categories** (files, text processing, system info/ops, networking, permissions/users, processes, Shell, editors, archives, packages, dev tools); 103 basic, 126 advanced.
- **Thorough entries**: aliases, usage format, common options with type notes, typical scenarios, 5+ examples each, tips and pitfalls, symmetric related-command links, and an honest label for whether the command actually runs in the built-in terminal.
- **Search & progress**: full-field search with history, favourites, "mastered" marks, recent items, per-category progress, daily recommendation.
- **14 project tutorials, 116 steps**: installing Linux, using commands, files/directories, text files, networking, packages/processes, users/groups, permissions, disks/filesystems, shell scripting, DHCP/DNS/FTP servers, and deploying a separated front/back-end app. Each step has a goal, commands, expected output and notes; progress is tracked and commands can be sent to the terminal.
- **Real built-in terminal**: PTY + BusyBox with a real shell (mksh), VT100/xterm subset emulation (alternate screen, scrollback, true colour, mouse, bracketed paste, OSC 8/52); `vi`, `top` and `less` work. Shortcut key bar, long-press text selection, pinch font sizing, 6 colour schemes, ask-AI-with-screen-content, and command insertion returns to the original session.
- **AI assistant (bring your own provider)**: local OpenAI-compatible configuration (DeepSeek, OpenAI, Gemini, OpenRouter, SiliconFlow, custom gateways), editable Base URL over http or https, checkbox model import that never overwrites added models, streaming replies, collapsible reasoning, Markdown rendering, local history with crash recovery, and token usage taken only from the provider's real `usage` field. API keys are encrypted with AndroidKeyStore AES-GCM on-device; there is no first-party server.
- **Appearance**: light / dark / follow-system themes, landscape, large-font and narrow-screen support.

### Honest limits

- The terminal is a BusyBox sandbox running as a normal app: only public directories and its own sandbox are reachable, `/etc` and `/var` do not exist, packages cannot be installed (no apt/yum/pip), and system-service commands (docker, systemctl, …) do not run. Every command entry is labelled runnable / limited / concept-only with the reason.
- `vim` is an alias to BusyBox `vi`: basic editing works, plugins/splits/`:set` do not.
- Tutorial steps about VMs and server setup can only be read and practised with equivalent commands on the phone.
- AI requires your own provider and key; no key is bundled. Everything else works without AI.
- This repository contains the client source only. APKs are published by the author in Releases; a self-built debug-signed APK cannot overwrite the release build (uninstall first, data will be lost).

### Build

Pure Java with dynamic UI — no Gradle, no third-party libraries. The build script drives the Android SDK toolchain directly:

```bash
bash build.sh
```

Requires JDK 17+ and the Android SDK (build-tools + platforms). Set `ANDROID_HOME` if the SDK is elsewhere. Without signing environment variables it signs with a debug keystore (local testing only); for release signing pass your key via environment variables — keys never enter the repo:

```bash
KEYSTORE=/path/to/your.jks STORE_PASS=... KEY_ALIAS=... KEY_PASS=... bash build.sh
```

Output: `out/LinuxHandbook-v3.20.3.apk`. Terminal binaries (BusyBox / PTY) are stored in the repo as base64 text (`*.b64`); `build.sh` decodes and SHA-256-verifies them before building. `tools/pty.c` is the source of the x86_64 PTY helper (built with the NDK).

### License

Source code is released under the [MIT License](LICENSE). The bundled BusyBox binaries are GPLv2 software; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for third-party components.
