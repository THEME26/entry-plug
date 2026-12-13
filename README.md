# ENTRY PLUG · 局域网文件互传（Android）

两台 Android 设备连接**同一个 WiFi** 时，无需互联网、无需服务器，直接发现彼此并互传文件。
应用名 **ENTRY PLUG**，界面为 TV 版《新世纪福音战士》Entry Plug / MAGI 的视觉语言。

安装包见 [Releases](https://github.com/THEME26/entry-plug/releases)（release 签名，直接安装即可；minSdk 29 / Android 10+）。

## 功能

- 基于 **NSD / mDNS**（`_wifitransfer._tcp`）自动发现同一局域网内的设备
- 前台服务常驻监听，App 切后台也能接收文件，通知栏实时显示进度
- 通过系统文件选择器（SAF）选文件，不走存储权限
- **可指定接收目录**：点「选择目录」用 SAF 选任意位置（内部存储 / SD 卡），URI 权限持久化，重启后仍生效；「重置默认」恢复 `Download/WiFiTransfer/`
- **多语言**：English / 简体中文 / 日本語，跟随系统语言自动切换；Android 13+ 可在「设置 → 应用 → ENTRY PLUG → 语言」中单独指定，无需重启
- **EVA TV 版视觉语言**：纯黑底 + 橙/绿/紫三语义色（橙=可操作、绿=在线、紫=身份），11sp 微标签 ↔ 26–28sp 大数值的剧烈字号跳跃，左上 14px 单一斜切，单层容器无嵌套框，极淡扫描线（3dp / 4% 不透明度）
- 接收文件默认落入 `Download/WiFiTransfer/`（MediaStore）；自定义目录用 DocumentsContract 写入
- 单连接单文件、带魔数校验的自定义二进制协议，64 KiB 缓冲流式传输

## 语言

界面文案全部走资源文件，**单语言显示、不中英混排**（品牌词 `MAGI SYSTEM` / `ENTRY PLUG` / `UNIT ID` 保留英文）。

| 语言 | 资源目录 | 说明 |
|---|---|---|
| English（默认/兜底） | `values/` | 其他未覆盖语言回落到英文 |
| 简体中文 | `values-zh/` | 含港澳台（`zh-rHK` / `zh-rTW` 沿用简体资源） |
| 日本語 | `values-ja/` | |

- 默认**跟随系统语言**
- Android 13+ 额外支持**按应用设置语言**（`android:localeConfig`，声明于 `res/xml/locales_config.xml`），在系统设置里改完立即生效
- 中文字形随包内置（Noto Sans SC Medium 子集，覆盖 GB2312 与假名）；`CockpitUI.kt` 的 `hasCjk()` 检测到中日文时切到该字体族，避免 Chakra Petch 缺字形出现豆腐块
- 三个字体族（Chakra Petch / Share Tech Mono / Noto Sans SC）均自带 Normal/Medium/Bold 三档字重，不引用系统字体，避免部分 ROM 回退成衬线体

## 快速使用

1. 两台手机连接到**同一个 WiFi**（注意：部分路由器开启了「AP 隔离 / 访客网络隔离」，会阻断设备间互访，需关闭该功能）
2. 两台手机都安装并打开本 App（首次会请求通知权限，请允许）
3. 在**发送方**点击「扫描同一 WiFi 下的设备」
4. 点击「选择要发送的文件」，选中一个文件
5. 在设备列表中点击目标设备的「发送」
6. 接收方通知栏/界面显示进度，完成后到 `Download/WiFiTransfer/` 查看

Release 安装包：`app/build/outputs/apk/release/app-release.apk`

## 构建

环境：JDK 17+、Android SDK Platform 35、Gradle 8.7（已附带 Wrapper）。

```bash
./gradlew assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

Windows 下用 `gradlew.bat assembleRelease`，或直接用 Android Studio 打开本目录同步后运行。

### 签名

release 签名信息从仓库根目录的 `keystore.properties` 读取，**该文件与 `.jks` 都不入库**（见 `.gitignore`）。文件格式：

```properties
storeFile=../entry-plug-release.jks
storePassword=******
keyAlias=entry-plug
keyPassword=******
```

`storeFile` 支持相对路径（相对仓库根目录）或绝对路径。缺这个文件时 `assembleRelease` 仍可编译，但产物未签名、无法直接安装——这样别人 clone 下来也能构建，只是不能发布。

签名证书（自签，RSA 4096，有效期 10000 天）：

```
Subject: CN=THEME26, OU=ENTRY PLUG, O=THEME26, C=CN
SHA-256: 5C:AA:CB:9A:7C:E8:FF:27:50:51:5B:45:39:A7:56:68:40:8A:3A:44:0B:32:BB:FC:D8:83:A4:AD:C5:02:9A:E9
```

核对下载到的 APK 是否出自同一密钥：

```bash
apksigner verify --print-certs app-release.apk | grep "SHA-256 digest"
```

APK 同时带 v2 与 v3 签名。`apksigner verify` 默认按 manifest 的 `minSdk 29` 只校验 v3，会显示 `v2 scheme: false`——这是校验范围，不是缺签名；想看 v2 通过就加 `--min-sdk-version 24`。

实际验证记录（本工程内执行）：
- `./gradlew assembleDebug` → BUILD SUCCESSFUL
- `./gradlew lintDebug` → BUILD SUCCESSFUL（仅常规警告，无 error）

主要版本：AGP 8.6.1 / Kotlin 2.0.21 / Compose BOM 2024.10.01 / compileSdk 35 / minSdk 29。

## 技术实现

| 层次 | 实现 |
|------|------|
| 设备发现 | `NsdManager` 注册服务 + 发现/解析服务，按服务名过滤自身 |
| 传输通道 | 接收端 `ServerSocket(0)` 随机端口；发送端 `Socket` 直连对端 IP:Port |
| 协议 | `"WTFR"` 魔数 → 版本(1B) → 文件名长度(2B, 大端) → 文件名(UTF-8) → 文件大小(8B, 大端) → 原始字节流 |
| 状态流 | 单例 `TransferRepository` 用 `StateFlow` 暴露设备列表/传输进度，`SharedFlow` 暴露一次性提示 |
| 保活 | `TransferService` 前台服务 + `dataSync` 类型 + 低重要性通知通道 |
| 落盘 | `MediaStore.Downloads` + `IS_PENDING`，写完后置 0 使文件可见 |

关键文件：

```
app/src/main/java/com/example/wifitransfer/
├── MainActivity.kt           # Compose 界面 + 通知权限申请
├── TransferViewModel.kt      # 界面与仓库之间的薄封装
├── TransferRepository.kt     # NSD 发现/广播、Socket 收发、进度状态
├── TransferService.kt        # 前台服务、监听端口、通知进度
├── FileProtocol.kt           # 自定义头部协议编解码
├── FileHelper.kt             # SAF 读取、MediaStore 写入、大小格式化
└── Models.kt                 # 设备/传输状态/UI 事件模型
```

## 权限

| 权限 | 用途 |
|------|------|
| `INTERNET` | 局域网 Socket 通信 + NSD/mDNS 注册与发现 |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | 前台接收服务（Android 14+ 需具体类型） |
| `POST_NOTIFICATIONS` | Android 13+ 进度通知 |
| `WAKE_LOCK` | 仅传输期间持 `PARTIAL_WAKE_LOCK`，防止息屏/doze 打断长传；结束即释放 |

读取文件使用 `ACTION_OPEN_DOCUMENT`，**不需要** `READ_EXTERNAL_STORAGE`。

不申请 `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE`：代码里没有 `ConnectivityManager` / `WifiManager` 调用，NSD 由系统 mdnsd 代发组播，IP 从 `resolveService` 结果取 `host`，因此这两条不必要，也**不需要定位权限**（那套是给 `WifiManager` 读 SSID 用的）。

## 安全说明（重要）

- 当前 v1 为**明文传输 + 无身份认证**协议：同一 WiFi 内的任何设备都可以按此协议连接，或嗅探局域网流量。
- 请**不要**用它传输密码、证件、私钥等敏感文件。
- 设计定位是可信局域网内的便捷工具（如家里、实验室自己的两台设备），不是安全信道。
- 如需安全版，可在此基础上增加：首次配对 PIN + PBKDF2 派生密钥 + AES-GCM 加密头部与流，并对端身份做指纹确认。
- 已知弃用告警：`NsdManager.resolveService` 在 Android 14 起被标记 deprecated，但 API 29–35 仍可正常工作，后续可迁移到 `NsdManager.newInstance(context, executor)`。

## 已知限制

- 一次只处理一个文件、同一时刻只允许一个传输任务（进度状态是全局单例）
- 需要两台设备都打开 App：接收端在前台服务中广播，发送端才能发现
- 依赖 mDNS 组播，部分公司/校园网络或「AP 隔离」会阻断发现
- 不支持断点续传、批量队列、文件校验和
- 未做接收端来源身份显示（界面固定显示「发送方」）

## 致谢

- **WorkBuddy** — 开发环境、代码实现与验证
- **DeepSeek** — 代码与文案辅助
- **hy4-flash** — 代码与文案辅助
- **minimax-m4** — 代码与文案辅助

## 可扩展方向

批量文件与目录、断点续传与 SHA-256 校验、PIN 配对 + AES-GCM 端到端加密、二维码快速配对、传输历史、WiFi Direct 直连（无路由器场景）。
