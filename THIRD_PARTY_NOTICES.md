# Third-Party Notices / 第三方组件声明

本仓库的 Java 源码、命令/教程数据与文档以 MIT 许可证发布（见 [LICENSE](LICENSE)）。
下列第三方组件不属于 MIT 授权范围，各自遵循其原许可证：

The Java source, command/tutorial data and documentation in this repository
are released under the MIT License (see [LICENSE](LICENSE)). The following
third-party components are **not** covered by MIT and remain under their own
licenses:

## BusyBox

- Files: `app/src/main/assets/terminal/busybox.b64` (arm64, base64),
  `app/src/main/assets/terminal/busybox-x86_64.b64` (x86_64, base64)
- BusyBox is Copyright (C) 1999-2024 Erik Andersen, Rob Landley, Denys
  Vlasenko and others.
- License: GNU General Public License, version 2 (GPLv2).
  See https://busybox.net/license.html and https://www.gnu.org/licenses/old-licenses/gpl-2.0.html
- Source code: https://busybox.net/downloads/ （对应版本源码可在官网下载；
  本应用未修改 BusyBox，仅以静态二进制形式打包分发）。

## PTY helper / PTY 助手

- Files: `app/src/main/assets/terminal/pty.b64` (arm64, base64),
  `app/src/main/assets/terminal/pty-x86_64.b64` (x86_64, base64)
- x86_64 版源码见 `tools/pty.c`，随本仓库以 MIT 发布，NDK 编译。
- arm64 版为作者自有实现编译的静态二进制，功能与 `tools/pty.c` 一致
  （打开 /dev/ptmx、fork shell、双向转发、窗口尺寸设置）。

## Android

- 本应用使用 Android SDK / AndroidX 之外的系统 API（无第三方 Java 库）。
  Android 是 Google LLC 的商标。
- Android is a trademark of Google LLC. This app uses only platform APIs;
  no third-party Java libraries are bundled.
