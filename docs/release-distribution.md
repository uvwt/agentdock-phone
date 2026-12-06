# Android Release 与更新分发

AgentDock Android 使用独立于桌面 AgentDock 的版本节奏，但复用同一套 Cloudflare R2 下载基础设施。

## 发布入口

正式发布由 .github/workflows/release.yml 在推送 v* tag 时触发。发布前必须先更新 app/build.gradle.kts 中的 versionCode 和 versionName，并保证 tag 等于 v<versionName>。

Release 构建默认连接官方 https://mcp.nexusdock.co，并允许用户在配对页按需配置自定义 `https://` 自托管 NexusDock Origin。Debug 构建不会访问正式更新元数据。

## R2 对象布局

Android 使用独立 channel，不修改桌面现有根 latest.json：

    android/
    ├── latest.json
    └── releases/
        └── vX.Y.Z/
            ├── AgentDock-android.apk
            └── AgentDock-android.apk.sha256

发布顺序固定为：

1. 运行 Android 单测、Lint，并构建正式签名 APK。
2. 校验包名、versionCode、versionName、APK Signature 与 tag。
3. 发布 GitHub Release，作为版本历史发布记录。
4. 上传 android/releases/<tag>/ 不可变对象并验证 R2 与公网 URL。
5. 最后更新 android/latest.json。
6. latest.json 验证成功后再清理旧 Android R2 对象，只保留当前版本与上一版，绝不删除正在发布的版本。

任何步骤在第 5 步前失败时，客户端仍会读取旧版 android/latest.json，不会看到半发布版本。

## 更新检查

Release App 每天最多静默检查一次：https://download.nexusdock.co/android/latest.json

版本判断只比较 versionCode，versionName 仅用于展示。发现新版本后，App 打开 https://www.nexusdock.co/download/#android。

Debug/dev 包明确关闭生产更新检查。

## GitHub Actions 配置

Repository Variables：R2_ACCOUNT_ID、R2_BUCKET、R2_PUBLIC_BASE_URL。

Repository Secrets：R2_ACCESS_KEY_ID、R2_SECRET_ACCESS_KEY、ANDROID_RELEASE_KEYSTORE_BASE64、ANDROID_RELEASE_KEYSTORE_PASSWORD、ANDROID_RELEASE_KEY_ALIAS。

Android release keystore 使用 PKCS12 单密码模型，`keyPassword` 与 `storePassword` 相同，避免维护一个实际上不会独立生效的第二套密码。

Android release signing key 是长期更新身份。不能使用临时 key，也不能只保存在 GitHub Secret 中而没有独立安全备份；后续所有对同一 com.uvwt.agentdock 应用的 APK 更新都必须由同一 signing key 签名。
