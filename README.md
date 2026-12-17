# DayByDay · 成长档案

基于原生 Android（Kotlin + Jetpack Compose + Room）的个人长期成长记录应用，支持本地离线使用。

## 技术栈

- **语言与 UI**：Kotlin、Jetpack Compose、Material 3
- **本地存储**：Room（SQLite，Schema 版本见 `app/schemas/`）、DataStore
- **媒体与识别**：Coil、Google ML Kit 中文文字识别（`text-recognition-chinese`）
- **SDK 要求**：`minSdk 26`、`targetSdk 35`、`compileSdk 35`、Java 17

## 从源码构建与测试

需要 JDK 17、Android SDK Platform 35，并通过 Android Studio 或 `local.properties` 配置 `sdk.dir`。

```powershell
# 运行本地单元测试
.\gradlew.bat :app:testDebugUnitTest

# 构建 Debug APK
.\gradlew.bat :app:assembleDebug

# 构建 Release APK（如需正式签名，参考 keystore.properties.example 创建 keystore.properties）
.\gradlew.bat :app:assembleRelease
```

## AI 接口说明

应用内的 AI 辅助记录功能为可选配置：API Key 仅由用户在本地设置页输入并加密保存于设备本地（`SecureAiKeyStore`），源码仓库不包含任何密钥。
