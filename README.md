# 轻柚 (QingYou)

面向**西南石油大学（成都校区 / 南充校区）**本科教学服务平台（`https://deanservices.swpu.edu.cn`）的轻量原生 Android 客户端，基于 [HZzzHe/GzmtuView](https://github.com/HZzzHe/GzmtuView)（Apache License 2.0）二次开发。

> **免责声明**：本项目为个人开源学习与研究项目，与西南石油大学官方无关。使用时请遵守学校教务系统使用规范，不得用于高频抓取或自动化选退课。

## 核心功能

- **课表周视图 & 节假日调休**：原生液态玻璃课表、长按底栏周次快调条、长按空白格拖动框选手动添加自定义课程（实验课等）、国务院法定节假日与补班调休自动重排、单双周识别、WakeUp CSV 导出与桌面今日课程小组件。
- **实时课况**：在「设置 → 实时课况」开启本地提醒，可提前 10～60 分钟提醒（默认 15 分钟）。通知显示上下课和短课间倒计时，支持的 Android 16 及以上设备可选择实时更新。系统省电策略可能影响提醒时间。
- **工具箱倒计时**：默认显示最近的考试，也可以选定其他日程或自定义日期。翻看其他周的课表时可一键回到本周。
- **个性化定制**：自定义壁纸裁切/压暗/模糊、跟随壁纸深浅主题，以及应用内自由切换桌面图标（「经典轻柚」与「小挽昼」）。
- **月视图小日历**：整合官方节假日/调休安排、本机课表（自动按调休规则重排）与考试日期，点选任意日期即可查看当日日程。
- **考试与成绩**：展示考试时间、倒计时、成都/南充校区考场与座位号；支持成绩明细与学分绩点统计。
- **教务处新闻与通知**：免登录查看西南石油大学教务处官网「通知公告」与「新闻报道」，支持正文阅读与附件跳转下载。
- **宿舍电费**：在工具箱中查询成都、南充校区宿舍的剩余电量。选择楼栋、输入房间号，按中国农业银行缴费中心提示手动完成滑块验证。充值可用微信扫码，也可先保存缴费二维码，再通过微信扫一扫从相册选取。

## 隐私与本地存储边界

轻柚不自建数据服务器。教务数据来自学校，电费查询连接中国农业银行，版本检查优先连接 GitHub，失败时通过 JSDMirror 查询公开版本号。用户主动下载时，官方通道失败后可通过 ghproxy.net 获取安装包。更新请求不携带教务登录信息。课程提醒与倒计时均在本机计算。

1. **仅存本机**：
   - 教务登录会话 Cookie：优先加密保存在 `EncryptedSharedPreferences`（AES256-GCM），设备密钥服务不可用时回退到应用私有存储。应用不保存明文密码。
   - 个人课表、考试安排、成绩与偏好设置：仅保存在应用私有目录，`AndroidManifest.xml` 已显式配置 `android:allowBackup="false"` 禁止云备份、`android:usesCleartextTraffic="false"` 强制 HTTPS。
   - 崩溃日志：`CrashGuard` 写入前会自动脱敏 Cookie、`JSESSIONID`、`_WEU` 等字段。
2. **公共缓存（与个人数据隔离，可随时清空）**：
   - 教务处公开通知与新闻列表仅缓存于 `cacheDir/dean_news_cache.json`，请求不携带教务 Cookie，可在设置页一键清除。
3. **电费查询**：
   - 查询宿舍电费时，校区、楼栋和房间号通过加密请求提交给中国农业银行缴费中心。应用只在本地缓存楼栋字典与缴费提示，退出登录时会清除这份缓存。充值在微信中的官方缴费页完成。

## 下载安装（含国内高速下载）

前往 [GitHub Releases](https://github.com/Ptfoxa/QingYou/releases/latest) 获取最新正式安装包（仅支持 `arm64-v8a` 架构 Android 8.0+ 设备）：

- **GitHub 官方直链**：  
  `https://github.com/Ptfoxa/QingYou/releases/download/v0.4.3/QingYou-v0.4.3-arm64-v8a.apk`
- **国内高速镜像加速（无需科学上网，推荐直接点击下载）**：
  - 加速通道 1（ghfast）：[点击下载 QingYou-v0.4.3-arm64-v8a.apk](https://ghfast.top/https://github.com/Ptfoxa/QingYou/releases/download/v0.4.3/QingYou-v0.4.3-arm64-v8a.apk)
  - 加速通道 2（gh-proxy）：[点击下载 QingYou-v0.4.3-arm64-v8a.apk](https://gh-proxy.com/https://github.com/Ptfoxa/QingYou/releases/download/v0.4.3/QingYou-v0.4.3-arm64-v8a.apk)

> **提示**：如遇系统提示「未知来源应用」属于个人开发包正常提示；请在 Release 页面核对 `SHA-256` 校验值。从 `v0.2.0` 起已启用正式发布签名，若从早期的 `v0.1.0` 升级请先卸载旧版再安装；后续所有 `v0.2.x+` 正式版均可直接覆盖更新。自动检查仅在前台运行，正常间隔为 12 小时。也可在「设置 → 关于 → 检查更新」手动检查。

## 构建说明

- **环境要求**：JDK 17+（CI 使用 Temurin 21）、Android SDK（`compileSdk` 为 `android-37.2`，`minSdk 26`，默认仅构建 `arm64-v8a`）。
- **在 GitHub Actions 自动构建**：仓库已配置 `.github/workflows/android.yml`，推送到 `main` 后可自动运行 `./gradlew --no-daemon assembleRelease` 并产出试装 APK。
- **本地构建**：使用 Android Studio 打开本目录，或在已配置 Android SDK 的终端运行 `./gradlew assembleRelease`。
- **更新检查配置（可选）**：发布前可在 `app/src/main/java/com/qingyou/swpu/data/net/ProjectRepo.kt` 填入自己的 `<owner>/<repo>`；留空时不会请求任何外部仓库接口。

## 开源许可与致谢

本项目遵循 **Apache License 2.0**，完整协议文本见 [LICENSE](LICENSE)，衍生声明与上游致谢见 [NOTICE](NOTICE) 及 `third_party/` 目录。

- 上游项目：[HZzzHe/GzmtuView](https://github.com/HZzzHe/GzmtuView)（Copyright 2026 HZzzHe）
- 图标设计贡献：[@Master-in](https://github.com/Master-in)（PR #1「小挽昼」可选桌面图标）
- 液态玻璃与 UI 组件：`AndroidLiquidGlass`、`io.github.kyant0:shapes`、`NexioUI`、`Miuix`
