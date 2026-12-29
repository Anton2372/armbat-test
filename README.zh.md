[English](README.md) · 中文

# Armbat（个人测试分支）

> **注意：** 本仓库是原项目 `dima-xd/armbat` 的非官方个人测试分支，仅用于私人实验和测试。如需获取官方发布版本、完整文档或技术支持，请前往原仓库（`https://github.com/dima-xd/armbat`）。

## 关于

本仓库基于 **Armbat** 进行个人测试——这是一个无需 root 权限即可在纯 64 位（`arm64-v8a`）设备上运行 32 位 ARM（`armeabi-v7a` / `armeabi`）Android 应用和游戏的兼容容器。

## 构建说明

1. 克隆本仓库并初始化子模块（`dynarmic` 和 `boost`）：
   ```bash
   git clone https://github.com/Anton2372/armbat-test.git
   cd armbat-test
   git submodule update --init
   ```
2. 获取所需的 Android 7.0 访客 sysroot 并构建 Release APK：
   ```bash
   runtime/sysroot/tools/fetch-sysroot.sh
   ./gradlew :app:assembleRelease
   ```

## 许可证

本项目依据 **GNU General Public License v3.0 或更高版本（GPL-3.0-or-later）** 授权——完整条款及上游归属信息请参阅 `LICENSE` 和 `NOTICE` 文件。
