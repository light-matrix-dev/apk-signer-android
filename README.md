<div align="center">

# 签名 APK · APK Signer Android

**离线本地 · 零上传 · 专业克制的 Android APK 签名与验签工具**

开发者：**King.J.Elizabeth** ｜ 仓库：[light-matrix-dev/apk-signer-android](https://github.com/light-matrix-dev/apk-signer-android)

[[https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white]]()
[[https://img.shields.io/badge/Schemes-v1%20%7C%20v2%20%7C%20v3-F2A7C3]]()
[[https://img.shields.io/badge/Mode-Offline%20First-6E56CF]]()

</div>

---

## 简介

`签名 APK` 是一款面向开发者与高级用户的本地离线 Android 安装包签名工具。所有签名、验签与身份密钥操作均在设备本地完成，不上传任何 APK 文件、签名证书或密码，兼顾安全、效率与克制的深色视觉体验。

## 核心功能

- **多方案签名**：支持 `v1 (JAR)`、`v2`（Android 7.0+）与 `v3`（Android 9.0+，支持密钥轮换链）组合签名。
- **签名校验（验签）**：快速核验 APK 现有签名状态、证书主题（`CN`）及 `SHA-256` 证书指纹。
- **签名身份管理**：支持创建与管理本地签名身份（如 `RSA-2048` / `release` 别名），便于统一版本签发。
- **结果明细与快捷操作**：签名完成后集中展示输出文件名、文件大小、保存路径、签名别名、证书 `CN` 与已校验方案。
- **原生一键安装**：内置 `REQUEST_INSTALL_PACKAGES` 权限检测与 `FileProvider` 安全调用，支持签名后直接拉起系统安装器。
- **局部触摸复制粘贴**：支持对关键结果字段、证书指纹与包名进行局部选中复制及快捷粘贴。
- **设置与分发中心**：内置关于信息、动态包名展示、版本更新检查、官方渠道入口及基础诊断信息复制。

## 使用流程

1. **选择目标 APK**：导入待签名或待验签的 `.apk` 安装包。
2. **选择签名身份**：选用已有本地签名身份，或新建 `RSA-2048` 身份密钥。
3. **验证身份密码**：输入对应签名密码（密码仅在本地内存中参与签名运算）。
4. **配置方案与输出**：勾选 `v1 / v2 / v3` 签名方案并确认输出路径（默认 `内部存储/Download/`）。
5. **完成与后续操作**：签名完成后可立即**安装**或**验签**，也可局部长按复制任一结果字段。

## 系统要求与权限说明

- **系统版本**：Android 7.0+（`v3` 签名建议 Android 9.0+）
- **安装未知应用权限（`REQUEST_INSTALL_PACKAGES`）**：仅在用户点击「立即安装」时按需请求，用于调用系统安装器安装签名后的 APK。
- **本地存储读写**：仅用于读取用户选择的源 APK 及保存输出文件。

## 安全与隐私承诺

- 本应用为**离线本地工具**，不收集、不上传任何 APK、密钥库（Keystore）、私钥或密码。
- 请务必自行妥善备份重要签名密钥与密码；**严禁将真实 `.jks` / `.keystore` 私钥或明文密码提交至公开仓库**。

## 下载与更新

- **官方发布页**：前往本仓库 [Releases](https://github.com/light-matrix-dev/apk-signer-android/releases) 获取最新安装包。
- **官方频道（Telegram）**：`https://t.me/<你的_Telegram_用户名>`
- **问题反馈**：请在 [Issues](https://github.com/light-matrix-dev/apk-signer-android/issues) 提交机型、Android 版本、应用版本号及复现步骤。

## 开发者

- **Developer**：`King.J.Elizabeth`
- **GitHub**：[@light-matrix-dev](https://github.com/light-matrix-dev)

---

<div align="center">
<sub>Built with ❤️ by King.J.Elizabeth</sub>
</div>
