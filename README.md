# DaggerLinker

> 极简、零后台常驻、零第三方 SDK 的 Android 短信转邮箱工具（专治重型转发 App 后台耗电霸榜）。

## 为什么重写它（vs 传统大杂烩转发器）

- **安装包体积极致轻量**：纯 Android SDK + Java 11 零依赖手搓，签名 APK 仅 **~41 KB**（无 WorkManager、无 Room、无 RxJava、无友盟 SDK、无 Jakarta Mail、无 FRPC/HTTP Server）。
- **真正 0% 待机耗电**：
  - ❌ **无常驻 `ForegroundService`**（平时进程允许被 MIUI / HyperOS 自由墓碑冷冻）；
  - ❌ **无任何动态高频广播**（彻底砍掉电量/电压/温度、锁屏、蓝牙、网络变化、SIM 状态空转监听）；
  - ❌ **无 `ipify.org` 公网探针、无 Cactus 1 秒写盘循环、无静音音频保活**；
  - ✅ **仅监听静态 `SMS_RECEIVED` 广播**：收到短信瞬间由系统拉起进程 → 原子落盘 `pending_queue.json` → 直连 SMTPS/STARTTLS 发送（持 30 秒封顶短 `PARTIAL_WAKE_LOCK`，`finally` 必释放）→ 发完立即释放，系统随时回收。
  - ✅ **离线零耗电自动重传**：若发件时断网/超时，交由系统原生 `JobScheduler`（`NETWORK_TYPE_ANY` + 指数退避）托管，断网期间 0% CPU，网络一恢复系统自动唤醒补发并注销任务。

## 手机端安装与配置（小米 / 红米 HyperOS & MIUI 必看）

1. 安装打包好的 APK：`out/DaggerLinker-v1.0.1-signed.apk`（首次安装直接覆盖或信任来源即可）。
2. 打开 **DaggerLinker**：
   - 点 **「导入 JSON 文件」** 选择对应设备的配置文件（`DaggerLinker_LividDagger.json` 或 `DaggerLinker_CropperDagger.json`），或者复制 JSON 文本后点 **「粘贴剪贴板 JSON」** 一键导入。
   - 点 **「申请短信权限」** 授予 `RECEIVE_SMS` / `READ_SMS` / `READ_PHONE_STATE`（双卡槽识别）。
   - 点 **「打开应用详情」**：
     - 权限管理 → 务必打开 **【通知类短信】**（小米/红米默认拦截第三方 App 读取验证码类短信）；
     - 打开 **【自启动】**（确保冷启动能收到静态 `SMS_RECEIVED` 广播）；
     - 省电策略保持默认或智能即可，**不需要**锁后台或常驻通知！
   - 点 **「发送测试邮件」** 验证 QQ 邮箱 SMTP 通道立即收信。

## 本地一键打包（Windows + Android SDK 34）

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\build-apk.ps1
```

产物输出至 `out\DaggerLinker-v1.0.1-signed.apk`（本地签名密钥 `daggerlinker-local.jks` 与 `configs/` 均已在 `.gitignore` 中忽略，不会上传仓库）。

## 配置模板变量

- `{{DEVICE_NAME}}`：设备名称（如 `LividDagger` / `CropperDagger`）
- `{{FROM}}`：发信号码
- `{{SMS}}`：短信正文
- `{{SIM_SLOT}}`：`SIM1` / `SIM2` / `UNKNOWN`
- `{{SIM_INFO}}`：`SIM1 (主卡)` / `SIM2 (副卡)`
- `{{TIME}}`：接收时间（`yyyy-MM-dd HH:mm:ss`）
- `{{SUB_ID}}`：系统 Subscription ID
