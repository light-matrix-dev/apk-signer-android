·★·★·★·★· K I N G . J . E L I Z A B E T H ·★·★·★·★·

LIGHT SIGN

Offline Android APK Signer & Signature Manager

An independent Android engineering project. Built for local APK signing, certificate management, and signature verification.

"中文介绍" (#中文介绍) · "Features" (#features) · "Architecture" (#architecture) · "Development" (#development) · "Build" (#build)

---

·★·★·★·★·  K I N G . J . E L I Z A B E T H  ·★·★·★·★·

★·☪Ⅰ·中文介绍

LIGHT SIGN（轻签）是一款面向 Android 设备的本地 APK 签名与证书管理工具。

项目诞生于一个实际的开发需求：

为什么 Android 应用的签名、证书管理和交付，一定要依赖电脑？

在传统 Android 开发流程中，APK 签名通常涉及命令行工具、Keystore 文件、证书管理以及安装验证。

对于主要使用手机进行应用开发、构建和交付的独立开发者而言，这些步骤增加了额外的操作成本。

LIGHT SIGN 希望将这些工作整合进一个独立的 Android 应用，让签名工具回到 Android 设备本身。

核心理念

- 本地优先：核心签名流程以设备本地处理为设计原则。
- 离线运行：不依赖远程签名服务。
- 密钥自主：用户掌握自己的签名身份。
- 原生体验：使用 Android 原生文件访问及安装流程。
- 结果可核验：签名结果与证书信息应当能够独立验证。

---

★·☪Ⅱ·Features

★·★·☪1·APK 签名

项目面向 Android APK 签名场景，目标支持：

- V1 Signature Scheme
- V2 Signature Scheme
- V3 Signature Scheme

★·★·☪2·签名身份管理

围绕 Android Keystore 签名身份管理设计：

- RSA-2048 密钥身份
- Keystore 创建与导入
- 签名身份管理
- 证书信息查看

★·★·☪3·证书与指纹核验

- SHA-256 证书指纹
- 签名证书信息
- APK 签名验证
- 签名身份识别

★·★·☪4·APK 安装与交付

- 本地 APK 文件选择
- 签名文件导出
- Android 原生安装器调用
- 签名后安装流程

注：以上为项目功能范围。具体功能的完成状态及各签名方案的兼容性，应以当前发布版本和实际测试结果为准。

---

★·☪Ⅲ·Architecture

★·★·☪1·技术基础

技术| 项目采用
Platform| Android
Language| Kotlin
UI| Jetpack Compose
Build System| Gradle
APK Signing| Android apksig
Cryptography| Bouncy Castle
Local Database| Room
Local Preferences| DataStore
Minimum SDK| API 24
Target SDK| API 37

★·★·☪2·本地优先架构

           LIGHT SIGN
                |
       Android Native App
                |
       +--------+--------+
       |                 |
   APK Manager       Key Manager
       |                 |
       |             Keystore
       |                 |
       +--------+--------+
                |
          Signing Engine
                |
       +--------+--------+
       |                 |
    APK Sign         Verify
       |                 |
       +--------+--------+
                |
        SHA-256 / Result
                |
        Native Installer

★·★·☪3·隐私与权限原则

项目 AndroidManifest 明确移除 INTERNET 权限。

当前声明的安装相关权限：

"REQUEST_INSTALL_PACKAGES"

设计原则：

- 不上传用户 APK。
- 不通过远程服务完成核心签名。
- 不要求用户注册账号。
- 不主动申请与核心功能无关的权限。

---

★·☪Ⅳ·Development Journey

★·★·☪1·项目起点

LIGHT SIGN 并非从一个单纯的界面设计开始。

它来自实际 Android 应用开发过程中遇到的签名与交付问题。

项目希望解决的不是某一个按钮，而是将 APK 签名从依赖桌面环境的操作，转变为可以在手机上完成的独立工作流程。

★·★·☪2·需求定义

首先明确项目边界：

- 独立 Android 应用。
- 本地处理优先。
- 不依赖云端签名。
- 用户自主管理密钥。
- 签名与验证必须区分。
- 不以界面展示代替实际功能。

★·★·☪3·AI 辅助工程施工

项目采用 AI 辅助开发方式。

开发过程并不是简单地要求 AI 生成一个 APK，而是围绕实际产品需求进行：

1. 产品功能定义。
2. 工程架构设计。
3. Android 原生实现。
4. 依赖与权限约束。
5. 构建问题处理。
6. 功能迭代与修正。
7. APK 交付与验证。

AI 是开发过程中的工程协作工具。

产品方向、功能边界、施工要求和验收标准由项目本身确定。

★·★·☪4·独立发布

项目最终以独立 GitHub 仓库形式公开。

公开仓库的目的不仅是展示应用，也希望让其他 Android 开发者能够了解这种手机端 APK 签名工具的实现方向。

---

★·☪Ⅴ·Getting Started

★·★·☪1·Download

当前仓库提供 Debug APK：

"Download LIGHT SIGN Debug APK" (LightSign-debug.apk)

★·★·☪2·Build from Source

Requirements:

- Android Studio
- Android SDK
- JDK compatible with the Gradle build
- Gradle Wrapper included in this repository

Clone:

git clone https://github.com/light-matrix-dev/apk-signer-android.git

cd apk-signer-android

./gradlew assembleDebug

Generated APK:

app/build/outputs/apk/debug/app-debug.apk

---

★·☪Ⅵ·Security Notes

Signing keys are critical application assets.

Users should:

- Keep secure backups of their Keystore files.
- Protect private key passwords.
- Never publish private signing credentials.
- Verify certificate fingerprints before distributing updates.
- Keep the original signing identity for future application updates.

A different signing identity may prevent Android from accepting an APK as an update to an existing installation.

---

★·☪Ⅶ·Project Status

Project: LIGHT SIGN
Product Type: Android Developer Utility
Repository: apk-signer-android
Development Model: Independent Development + AI-Assisted Engineering
Architecture Direction: Local-First / Offline-Oriented
Platform: Android

The project is under independent development.

Build availability, implemented functionality, and physical-device verification are separate acceptance criteria. Features should only be considered fully verified when supported by reproducible test results.

---

★·☪Ⅷ·Project Philosophy

Your device. Your keys. Your signing workflow.

LIGHT SIGN explores a more independent way to manage Android application signing.

The objective is straightforward:

Make essential Android application delivery tools accessible directly from Android devices.

Built independently. Developed iteratively. Designed around local control.

---

LIGHT MATRIX DEV

Independent Android Engineering

© 2026 LIGHT SIGN
