<div align="center">

# ☘️ Trefoil Custom

### T3 Code, within reach — Android & Windows Desktop

基于 [tajchert/trefoil](https://github.com/tajchert/trefoil)（v0.28.0）深度定制的 **Android + Windows 桌面双端同源** [T3 Code](https://github.com/pingdotgg/t3code) 原生客户端：随时随地查看多供应商 Agent、处理审批与密文请求、编排子代理并保持会话推进。

[![Latest release](https://img.shields.io/github/v/release/mcl0z/trefoil?include_prereleases&label=release&color=2e7d32)](https://github.com/mcl0z/trefoil/releases)
![Android 10+](https://img.shields.io/badge/Android-10%2B-3ddc84?logo=android&logoColor=white)
![Windows x64](https://img.shields.io/badge/Windows-x64%20Desktop-0078d4?logo=windows&logoColor=white)
![Kotlin · Compose](https://img.shields.io/badge/Kotlin-Compose%20Multiplatform-7f52ff?logo=kotlin&logoColor=white)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)

**[⬇️ 下载最新版（Android APK / Windows .zip & .msi）](https://github.com/mcl0z/trefoil/releases)** · [全部发布记录](https://github.com/mcl0z/trefoil/releases) · [上游项目](https://github.com/tajchert/trefoil) · [实现状态](docs/IMPLEMENTATION_STATUS.md)

<br>

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/threads.png" width="260" alt="Thread list with Grok, Antigravity, Claude, Codex, Cursor and OpenCode threads grouped into Needs you, Working and Recent"></td>
    <td align="center"><img src="docs/screenshots/orchestration.png" width="260" alt="Claude Fable running Codex, Grok, Antigravity and Claude subagents in one turn"></td>
    <td align="center"><img src="docs/screenshots/agents.png" width="260" alt="Agents sheet listing each subagent with its provider, model and reasoning effort"></td>
  </tr>
  <tr>
    <td align="center"><sub><b>多供应商统一列表</b></sub></td>
    <td align="center"><sub><b>多代理协同编排</b></sub></td>
    <td align="center"><sub><b>跨供应商子代理面板</b></sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/tablet.png" width="780" alt="Tablet layout with the navigation rail, the thread list and a conversation waiting for a command approval side by side"></td>
  </tr>
  <tr>
    <td align="center"><sub><b>平板 / 桌面多栏自适应布局</b></sub></td>
  </tr>
</table>

</div>

---

## ✨ 定制版核心增强（基于上游 v0.28.0，截至 `v0.28.0-custom.32`）

### 🖥️ Android + Windows 双端同源桌面端
- **共享 Compose UI 架构**：全新 `android/desktop` 桌面模块与移动端共享核心 UI 与协议栈，提供 **Windows 免安装便携版（`.zip`）** 与 **标准安装包（`.msi`）**。
- **桌面端快捷附件交互**：输入框直接按 `Ctrl+V` / `Cmd+V` 可自动识别系统剪贴板中的本地文件列表或截图位图并转为附件（纯文本粘贴不受影响）；拖动文件到主窗口即可通过浮层提示松手加入当前会话附件。
- **全套原版供应商图标**：桌面端完整打包并渲染全部 13 个供应商矢量/位图图标（Antigravity、Claude、Codex、Cursor、Grok、OpenCode、Kiro、Muse、Fx、Pi、ACP Registry 等）。
- **云端自动构建**：推送 `v*-custom.*` 标签自动触发 GitHub Actions 云端打包 Windows 便携版与 MSI 安装包并附加到对应 Release。

### ✅ 吸底三态任务进度条（Docked Todo Progress Bar）
- **三态交互**：默认在输入框上方以单行胶囊展示当前进度与正在执行的步骤；点击原地向上展开可滚动完整清单；向下轻滑或点击收起键可折叠收纳到输入框背后，仅露出精巧唤出药丸。
- **持久化记忆**：折叠/展开偏好持久化至外观配置，跨任务、跨会话与重启应用均自动记忆。
- **动态胶囊避让**：任务条显示时，耗时（`● 2m`）与子代理胶囊自动平滑上浮骑在任务条上边线上，折叠后回落至输入框顶边线。

### 🎨 自定义会话图标（双端持久化）
- **文字生成**：支持输入 1~4 字符智能缩放生成徽章，内置 10 套精选渐变色板，支持圆角方形 / 圆形样式切换。
- **本地图片导入**：支持系统图片选择器或手动输入文件路径，自动居中方形裁剪并缩放到 `256×256` PNG 持久化至应用私有目录，跨重启不失效；随时可一键恢复默认图标。
- **多入口编辑**：会话列表长按菜单、对话页右上角 `⋮` 菜单（「自定义图标」）以及对话页顶栏头像均可直接点击编辑。

### ⚡ 全量 T3 Code 运行时交互与协议补齐
- **安全密文输入（`request_secret`）**：完整支持单/多字段密文输入、显隐切换、外链跳转、`delivery: "file"` 24 小时临时文件提示与安全提交。
- **增强型审批与问答**：支持动态审批选项、`pushHooks`、`fullAccessOverride`、拒绝原因反馈以及子线程审批在主对话底部内联穿透；提问卡支持 `"message"` 模式、选项说明预览、自定义回答、忽略与历史回放，并独立支持 `link_request` 与 `feedback_request`。
- **实时命令流与强制停止**：运行中命令支持实时流式输出（自动清洗 ANSI 转义符）；遇到卡死回合支持一键 Force Stop。
- **完整工具与时间线生态**：补齐全部 116 个 T3 MCP 工具中文/英文标签、用量限额倒计时与验证链接卡片、`compaction` / `handoff` 分割线以及子线程创建/分叉一键跳转。
- **高效输入体验**：支持 `Plan` 模式、Checkpoint 检查点回滚、`/` 斜杠命令菜单（内置命令、供应商指令与 Skills）、`@` 引用，以及带实时缩略图与上传进度条的文件附件发送。

### 🌐 简体中文、字体排版与细节打磨
- **双语本地化**：完整简体中文 / 英文界面实时切换，无需重启。
- **T3 Code 风格设置页**：支持主题切换、模型收藏、供应商更新、服务器配置与全局响应式字体切换（内置 `Inter`、`JetBrains Mono`、`Comic Sans`、`Comic Sans Bold` 与 `jf open 粉圆` 中文圆体）。
- **视觉与动效**：Telegram 风格单/双勾消息送达与开始处理回执、流式 Markdown 渐显、Shimmer 扫光实时状态、滚动自动收起输入框以及流畅页面转场动效。

---

## 🚀 快速开始

### 1. 下载安装
前往 [Releases 页面](https://github.com/mcl0z/trefoil/releases) 选择对应平台：
- **Android（Android 10+）**：下载 `trefoil-*-release.apk` 直接安装（同签名证书可直接覆盖升级）。
- **Windows（x64）**：
  - 推荐下载 `Trefoil-windows-x64-portable.zip`，解压后双击 `Trefoil.exe` 免安装即用；
  - 或下载 `Trefoil-windows-x64.msi` 进行标准安装。

### 2. 连接你的 T3 Code 实例
确保目标主机上已经安装并运行 T3 Code，打开 Trefoil 后选择任意连接方式：
- **🔑 通过 SSH 连接**：输入主机 IP、用户名与密码/私钥并校验指纹。Trefoil 自动发现运行中的 T3 服务并将所有 HTTP/WebSocket 流量封装在 SSH 隧道内，无需公网暴露或额外组网。
- **🔗 直接配对（Direct Pairing）**：在 T3 环境中生成配对链接粘贴导入。公网强制 HTTPS；局域网私有 IPv4 可在环境设置中显式开启 HTTP。
- **🛰️ T3 Connect**：在 T3 Code 的 **Settings → Sharing & access** 开启 T3 Connect 并配对一次，客户端会自动在 LAN、Tailscale 与 Tunnel 路由间择优切换。

### 🛡️ 安全与隐私
- 凭证在 Android 端由 Android Keystore 加密存储且排除系统备份，桌面端独立保存在用户本地配置目录。
- 忘记环境会清除本地凭据；在 T3 服务端吊销会话即可立即撤销访问权限。
- 客户端退出不影响远端 Agent 继续执行任务；不确定状态的写入不会自动重放。

---

## 🛠️ 从源码构建

环境要求：**JDK 21**，构建 Android 端另需 **Android SDK Platform 37.0**（配置 `ANDROID_HOME` 或 `android/local.properties`）。

### 运行与打包桌面端（Windows / macOS / Linux）
```sh
cd android
# 编译校验桌面端
./gradlew :desktop:compileKotlin

# 本地直接启动桌面端
./gradlew :desktop:run

# 生成当前平台便携分发目录与安装包
./gradlew :desktop:createDistributable
./gradlew :desktop:packageMsi   # 仅 Windows
./gradlew :desktop:packageDmg   # 仅 macOS
```

### 构建 Android 端
```sh
cd android
# 调试版 APK
./gradlew :app:assembleDebug

# 发布版 APK（输出至 android/app/build/outputs/apk/release/）
./gradlew :app:assembleRelease
```

### GitHub Actions 云端打包
仓库内置 [`.github/workflows/release-dual.yml`](.github/workflows/release-dual.yml)：
- 推送 `v*-custom.*` 标签时自动触发 `windows-latest` 构建 `Trefoil-windows-x64-portable.zip` 与 `Trefoil-windows-x64.msi` 并自动上传到同名 GitHub Release；
- 也支持在 GitHub Actions 页面通过 `workflow_dispatch` 手动按需构建 Android 或 Windows 产物。

---

## 🗂️ 项目结构

| 路径 | 说明 |
|---|---|
| `android/core/model` | 客户端跨端领域模型与不可变状态 |
| `android/core/protocol` | T3 Effect RPC 协议编解码与传输 |
| `android/core/ssh` | SSH 认证、主机发现、命令与端口转发 |
| `android/core/session` | 会话鉴权、事件订阅与指令调度 |
| `android/app` | 共享 Compose UI、Android 入口与加密存储 |
| `android/desktop` | Compose Desktop 桌面端入口、剪贴板/拖放与本地持久化 |
| `protocol` | 平台无关协议规范与测试夹具 |

应用包名：`com.tajchert.trefoil`。

---

## 📄 开源协议与致谢

- 协议：**Apache-2.0** · [License](LICENSE) · [Notices](NOTICE)
- 上游项目：[tajchert/trefoil](https://github.com/tajchert/trefoil) · 基础组件参考 [Flocket](https://github.com/tajchert/flocket)
- T3 Code 协议与图标归属：[T3 Code MIT License](licenses/T3-Code-MIT.txt)
- 内置中文字体：[jf open 粉圆（jf-openhuninn）](https://justfont.com/huninn/)（SIL Open Font License 1.1）

<sub>Trefoil is an independent client for T3 Code.</sub>
