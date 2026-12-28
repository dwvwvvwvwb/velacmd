# VelaCmd（手环 9 命令工具）

在小米手环 9 上输入命令，由手机上的 **VelaCmd 独立 App** 通过**小米运动健康官方互联通道**执行，结果回显到手环。

- 包名：`io.github.dwvwvvwvwb.velacmd`
- 许可证：[GNU Affero General Public License v3.0（AGPL-3.0-only）](LICENSE)
- 仓库：<https://github.com/dwvwvvwvwb/velacmd>

```
手环 VelaCmd 快应用 (@system.interconnect)
        ↕ BLE
小米运动健康 com.mi.health（XMS_WEARABLE_SERVICE，中继 + 签名校验）
        ↕ AIDL
VelaCmd 手机 App（xms-wearable-lib 1.4，前台常驻）
        ├─ /system/bin/sh        内置命令（默认，App 自身 uid）
        ├─ Shizuku UserService   ADB shell(uid 2000)/root 权限（ri: 前缀）
        ├─ Termux RUN_COMMAND    完整 Linux 环境（tx: 前缀）
        ├─ su                    root（su: 前缀）
        └─ 广播 Intent            MacroDroid / Tasker（md: 前缀）
```

**不需要 AstroBox 插件和 Termux 轮询脚本。** AstroBox 只在首次侧载手环 RPK 时用一次；日常运行只要手机装好 VelaCmd App，并让小米运动健康保持与手环的连接。

> **前提**：这是官方 `system.interconnect` 的两端架构（手环快应用 + 手机 App）。手环必须已和小米运动健康配对并保持连接，运动健康或蓝牙断开会整条链路失效。App 与 RPK **同包名 + 同签名证书**（均为 `io.github.dwvwvvwvwb.velacmd`，证书由 `tools/gen-signing.sh` 自行生成、不入库），否则小米穿戴服务会静默丢弃消息。手环 RPK 与手机 App 的包名不是 `io.github.dwvwvvwvwb.velacmd` 时必然连不上。

## 交付文件

- `dist/VelaCmd.apk` — 手机端 v2.1.0（versionCode 7，Android 8+ / minSdk 26 / targetSdk 34），内置 Shizuku API 13.1.5；新增「快捷命令库」管理界面
- `dist/io.github.dwvwvvwvwb.velacmd.release.2.1.5.rpk` — 手环端 v2.1.5（versionCode 19；密码页右滑直接退出应用，不再卡在锁屏页）
- `android/` — 手机端源码与 `build.sh`
- `rpk/` — 手环端源码
- `tools/fetch-xms-sdk.sh` — 下载并校验小米穿戴 SDK（不入库）
- `tools/gen-signing.sh` — 首次构建前生成 APK/RPK 共用的自签名证书（不入库）
- `LICENSE`、`THIRD_PARTY_NOTICES.md`、`.gitignore`

SHA-256：

```
33fe00e62bf4534be0cd6fb5d45f284f0d5f17a6e43ea75a7810d96506da9056  VelaCmd.apk
942eb86f5a3cb23cab37bb47df16e5df1ac5acc533ccc1ea0dee734f134d9316  io.github.dwvwvvwvwb.velacmd.release.2.1.5.rpk
```

## 安装

> **2.0.x 是破坏性变更**：包名由 `com.example.bandcmd` 改为 `io.github.dwvwvvwvwb.velacmd`，与 1.x 互不覆盖。装过 1.x（含旧 APK / 旧 RPK）的请先：① 手机卸载旧 BandCmd（`com.example.bandcmd`）；② 手环卸载旧 BandCmd 快应用；③ 按下面步骤重新安装 APK 和 RPK（本地设置会重置）。

### 1. 手机

1. 安装 `VelaCmd.apk`，打开后允许通知权限；App 会自动启动“VelaCmd 桥接”前台服务。
2. 点 **电池优化白名单**，把 App 设为“无限制”（HyperOS 后台策略很严，不设会杀服务）。
3. 确认手机已安装并登录 **小米运动健康**，手环已在其设备列表里连接。
4. 若之前装过旧的 AstroBox 插件 / Termux 脚本，现在可以停掉 Termux 轮询脚本（`pkill -f bandcmd` 或直接不用）；旧插件不装也不影响。若 AstroBox 正连着，请先从 AstroBox 断开设备，让小米运动健康重新连上手环。
5. 回到 VelaCmd App，状态区应显示：
   - 顶部 `VelaCmd v2.1.0(7)`
   - 服务状态：运行中
   - 手环节点：`xxx / <nodeId>`
   - 设备管理权限：已授予
   - 消息监听：是

### 2. 手环

1. 用 AstroBox 或表盘自定义工具把 `io.github.dwvwvvwvwb.velacmd.release.2.1.5.rpk` 侧载进手环。
2. **装完后关闭/划掉 AstroBox**，确认手环重新连回小米运动健康（侧载时 AstroBox 占用的 BLE 通道要释放）。
3. 手环打开 VelaCmd → 输入 PIN（旧版已有 PIN 会保留；重装则重新设置）→ 显示“正在连接手机…”→ 手机 App 回复后自动进入命令页。不再有配对码页面，也不需要 `trust`。

### 3. 手机端权限说明

- **通知权限**：前台服务通知（Android 13+ 会弹窗）。
- **设备管理权限（DEVICE_MANAGER）**：首次连接时 App 会通过小米运动健康申请，运动健康里同意即可；App 状态区 `设备管理权限：已授予` 才能收发消息。若一直未授予，点 App 里的 **申请设备权限**，或重开小米运动健康/手环。
- **所有文件访问权限**：只在用 `tx:` 调 Termux 时需要；不开也能正常用普通命令。
- **Shizuku 授权**（仅用 `ri:` 时需要，可选）：见下方 Shizuku 一节，不影响普通命令、`md:`、`tx:`、`su:`。

## 命令怎么写

手环上的命令框没有任何额外模式按钮，直接输入命令即可，由手机 App 按前缀分发：

| 输入 | 手机端行为 |
|---|---|
| `ls /sdcard`、`pm list packages`、`getprop ro.product.model` 等 | 用 App 内的 `/system/bin/sh` 执行（Android 自带 toybox 命令；不能访问其他 App 私有数据，权限等同普通 App） |
| `md:打开卧室灯` 或 `md:某内容` | 不发 shell，直接发广播 Intent：`io.github.dwvwvvwvwb.velacmd.ACTION_COMMAND`，额外参数 `cmd`（也复制一份 `command`）和 `id` |
| `tx:ls ~`、`tx:python script.py` 等 | 交给 Termux 的 `RUN_COMMAND` 用完整 Linux 环境（Termux 用户自己的 uid、已安装的包）执行，结果通过 `/sdcard/Download/VelaCmd/tx-*.out` 回读 |
| `ri:pm list packages -3`、`ri:settings put global adb_enabled 1` 等 | 通过 Shizuku 的 UserService 以 ADB shell（uid 2000，Shizuku 用 root 启动时为 uid 0）身份执行 `/system/bin/sh -c`，需 Shizuku 正在运行并在 App 里授权 |
| `su:id`、`su:cat /data/...` 等 | 尝试用 root 的 `su -c` 执行 |

- 普通 App 的 `/system/bin/sh` 能力有限（没有 apt/pip/git，`pm`/`dumpsys` 等只能做普通 App 能做的事）；需要完整 shell 或 Termux 里装的工具就用 `tx:`，需要 root 就用 `su:`。
- 结果区是“相册看大图”式的文本画布（1.4.2 起）：手机回的 `out` 按 `\n` 逐行渲染，不自动折行；画布给明确宽高并禁止行压缩（1.4.1 的一堆点就是 scroll 把多行压成 1–2px 高导致的）。默认 100%（22px 字号），在结果窗口里上下左右拖动平移；底部 **缩小 / 适应 / 放大** 调整缩放，右上角百分比按钮点一下回到 100%。「适应」会把整块结果尽量缩到窗口内（最小 40%），看不到全部时仍可拖动。设置页已去掉「结果换行」开关。
- 手环端 30 秒超时，手机端执行超时 20 秒；输出最多回传 2 KB（超出截断），命令最长 512 字符。

### 快捷命令库（命令页右滑第二页）

长命令不适合在手环键盘上打，所以命令库只在**手机 App** 持久化，手环每次进入第二页时通过官方通道拉取（手环不保存）：

- **手机端**：VelaCmd App 里「快捷命令库」→「添加命令」，填写名称（手环列表显示，≤16 字）和完整命令（≤512 字）；点条目编辑，点「删」删除。最多 20 条、整库约 6KB。
- **手环端**：命令页（输入页）向右滑进入「快捷命令 N」页：
  - 点命令**名称** → 把命令填入输入框，回到第一页并弹出键盘，方便改参数后再执行；
  - **长按**名称 → 该行展开「改 / 删」两个按钮（再长按一次收起）；长按松手不会触发「点名称填入」，松手后可直接点改/删；
  - **改** → 进入编辑页：顶栏左侧「取消」、右侧「设置」变为「保存」，点「名称 / 命令」字段切换后用键盘编辑（手环键盘只能输入英文/数字/符号；中文名称请到手机上改）；
  - **删** → 底部出现确认条，再点「删除」；
  - 右上 **＋当前** → 把第一页当前输入框里的命令收藏为快捷命令，只需再输入一个短名称；
  - 每次滑入本页、或从设置页返回时都会重新向手机拉取，手机上的增删改立即生效；手环上的增删改由手机 App 落库并同步回手机界面。
- 所有快捷命令仍按前缀（`ri:` / `tx:` / `md:` / `su:` / 直接命令）分发，和手打命令完全一致。
- 左滑回第一页；在快捷页按返回会先回第一页，不会直接退出快应用。
- 键盘弹出时，只有在按键上按下的那一行此刻已经滚到最右端，左滑才会翻到快捷库；没到底时这一整次滑动只滚键盘，中途滚到底也不算（下次按下才算）。命令框/按钮/历史区域左滑不受此限制。

### Termux 模式（`tx:`）一次性设置

1. 安装 Termux，执行一次 `termux-setup-storage` 并允许存储权限。
2. Termux 里把 `~/.termux/termux.properties` 的 `allow-external-apps` 设为 `true`（没有这一项就加一行 `allow-external-apps=true`），然后 `termux-reload-settings`。
3. 在 VelaCmd App 里点 **所有文件访问权限** 并授予（Android 11+ 跳系统设置）。
4. 若首次 `tx:` 报权限被拒（Termux 会校验 `com.termux.permission.RUN_COMMAND`），在电脑/其他终端执行一次：`adb shell pm grant io.github.dwvwvvwvwb.velacmd com.termux.permission.RUN_COMMAND`（或用手环/系统设置里给 VelaCmd 授予该权限；部分系统安装时已自动授予）。
5. 手环输入 `tx:ls ~` 测试；结果文件在手机 `Download/VelaCmd/` 下。

> `tx:` 会把命令通过 Termux 的 `bash -c` 执行，属于 Termux 用户权限；如果 Termux 自身被系统冻结，命令会超时，把 Termux 也加入电池白名单。

### Shizuku 模式（`ri:`）一次性设置

1. 手机安装 [Shizuku](https://shizuku.rikka.app/zh-hans/download/)（包名 `moe.shizuku.privileged.api`）并启动它：已 root 直接点启动；未 root 用 Android 11+ 的无线调试配对启动，或按 Shizuku 提示用 adb 启动。重启手机后需重新启动 Shizuku（root 方式可配自启）。
2. 打开 Shizuku → 已授权应用 → 允许 **VelaCmd**；或直接在 VelaCmd App 点 **Shizuku 授权 / 连接用户服务**，在 Shizuku 弹窗里允许。
3. 授权后按钮会做一次自检（`id`），App 状态区显示 `Shizuku：已授权，uid 2000，用户服务已连接`（root 启动的 Shizuku 为 `uid 0`）。
4. 手环输入 `ri:id`、`ri:pm list packages -3` 测试。返回内容与通知栏里 `adb shell` 的结果一致。

- Shizuku 的权限上限就是 ADB（shell uid 2000）：能改大多数系统设置、装/卸应用、`appops`、`cmd`、`dumpsys`、`input` 等，但不能读写其他 App 的私有目录 `/data/user/0/<包名>`，也不能 `su`（除非 Shizuku 本身由 root 启动）。
- Shizuku 停掉/重启后，App 的 `ri:` 会提示“Shizuku 未运行”或“用户服务未连接”，重新启动 Shizuku 并保持后台即可，无需重装。
- 若 `ri:` 一直报未授权，进 Shizuku 的授权管理手动关掉 VelaCmd 的授权再重新点 App 按钮授权一次。
- 这是可选能力：没装 Shizuku 不影响任何其他前缀。

### MacroDroid / Tasker（`md:`）

- **MacroDroid**：新建宏 → 触发器 **Intent Received（收到 Intent）** → Action 填 `io.github.dwvwvvwvwb.velacmd.ACTION_COMMAND`（大小写必须一致）；不要在触发器里加 Data URI 过滤。宏里需要用内容时，额外参数名填 `cmd`（或 `command`），值填 `*` 并保存到变量；只按 Action 触发则不用配 extras。
- **Tasker**：配置文件 → 事件 → 系统 → Intent Received → Action 填 `io.github.dwvwvvwvwb.velacmd.ACTION_COMMAND`；变量 `%cmd` 取命令内容。
- 广播 Intent 只带 action 与 extras（`cmd`、`command`、`id`），**不带 data URI**：1.1.0 之前版本带了 `bandcmd://run?...` 的 data，MacroDroid 的接收器只注册了 action 过滤，会因 scheme 不匹配而收不到；1.1.1 已去掉。现在只向已安装的目标包各发一条包定向广播，不会重复触发。
- **重复执行修复（1.1.2）**：服务重连时原先只清空监听状态而未摘掉旧监听，导致同一条 `run` 被回调多次、同一宏执行多次。1.1.2 在重连时先 `removeListener` 再重新注册，并禁止并发重复 `addListener`；另外 App 对 `run` 按 id 做幂等去重（执行中的重复投递直接忽略，已完成的同 id 只重发缓存结果，不再执行）。日志出现 `重复 run id=…` 即说明拦下了一次重复投递；不需要在宏里再做去重。
- 触发排查：确认宏已启用、MacroDroid 未被系统杀后台；可用电脑/adb 单独验证接收器：
  ```bash
  adb shell am broadcast -a io.github.dwvwvvwvwb.velacmd.ACTION_COMMAND -p com.arlosoft.macrodroid --es cmd test --es command test --es id 1
  ```
  若这条能触发而手环 `md:` 不触发，看 VelaCmd App 日志里 `md:` 返回值；若这条也不触发，检查宏的 Action 拼写和 extras 配置。
- `md:` 只发广播，不执行 shell；返回手环的是“已发送给 MacroDroid/Tasker: …”。

## 协议（手环 ↔ App）

手环发出的 JSON 与旧版相同，但去掉了 `installId` 信任与配对：

- `{v:1,type:"status",id}` → App 回 `{v:1,type:"status",id,ok:true,trusted:true,app:"velacmd-android"}`
- `{v:1,type:"bind",id}` → 回 `{v:1,type:"bind",id,ok:true,trusted:true}`（旧页面兼容）
- `{v:1,type:"run",id,cmd}` → 回 `{v:1,type:"run",id,ok,exit,out}`，出错时有 `error`
- 鉴权由官方 interconnect 的“包名 + 签名证书一致”完成；手环端不再显示配对码，手机端也没有 token/信任表。

## 构建

仓库**不包含**任何密钥与第三方闭源 SDK，首次构建前先跑对应脚本。

### 一次性准备

```bash
# 1) 生成自己的签名证书（写入 rpk/sign/debug 与 rpk/sign/release，已被 .gitignore 忽略）
bash tools/gen-signing.sh

# 2) 下载并校验小米穿戴 SDK（官方示例包 -> 校验 SHA-256 -> 提取 classes.jar 到 android/libs/）
bash tools/fetch-xms-sdk.sh
```

> 证书与 SDK 都不要提交：`.gitignore` 已忽略 `rpk/sign/`、`*.pem`、`*.p12`、`*.jks`、`*.keystore`、`android/libs/xms-wearable-lib*`、`*.aar`。请不要使用网上公开的示例 keystore（`xmswearable` 等），那等于把改名/伪造安装包的能力公开。生成后请离线备份 `rpk/sign/`：丢失私钥后已安装用户无法覆盖升级，只能卸载重装。
>
> 本仓库当前 `dist/` 中的 APK 与 RPK 使用同一套自签证书：
> SHA-256 指纹 `87:E1:16:0F:30:CD:16:DF:C2:FD:91:BC:60:3B:B2:94:34:59:53:E5:26:C2:45:A0:1C:62:CE:09:67:58:2D:80`。
> 自行重新生成证书后，两端需同时重新构建并重新发布。

### 手环 RPK

```bash
cd rpk
npm install --registry=https://registry.npmjs.org
npx aiot release        # 产出 rpk/dist/*.rpk，使用 rpk/sign/release 证书
```

或直接用 AIoT-IDE 打开 `rpk/` 构建。版本号在 `rpk/src/manifest.json`。注意：**不要随意更换包名或签名证书**，否则手机 App 与 RPK 不再匹配；要换就两端一起换，并重新生成 APK。

### CI 自动构建（GitHub Actions，RPK + APK）

仓库自带 `.github/workflows/build.yml`：每次 push（任意分支、tag）或手动 `workflow_dispatch` 触发，并行两个 job：

- **RPK（Vela）**：`npm ci` → `./node_modules/.bin/aiot release`，校验包内 `manifest.json` 与源码一致，产出 `io.github.dwvwvvwvwb.velacmd.release.<version>.rpk`。
- **APK（Android）**：`tools/fetch-xms-sdk.sh` 下载并校验小米穿戴 SDK → `android/build.sh`（aapt2 / aidl / javac / d8 / zipalign / apksigner），并核对 APK 签名证书指纹与 `rpk/sign/release/certificate.pem` 一致。runner 缺少 `platforms;android-34` / `build-tools;34.0.0` 时会用 sdkmanager 自动安装。

两个 job 都会上传 artifact（含各自的 `SHA256SUMS.txt`，保留 30 天，在 Actions 运行页下载）。推送 `vX.Y.Z` tag 且与 `rpk/src/manifest.json` 的 `versionName` 一致时，会创建/更新 GitHub Release 并同时附上 RPK、APK 与两份校验文件（APK 版本号见 `android/build.sh`，目前为 2.1.0）。

> **依赖安装说明**：`rpk/package-lock.json` 里的 `resolved` 已全部指向 `https://registry.npmjs.org/`（不要改回国内镜像地址，否则新版 npm 会以 `EALLOWREMOTE` 拒绝安装）；`npm ci` 使用官方源并严格按 lockfile 安装。`aiot-toolkit` 固定在 `package-lock.json` 的版本上。

签名证书不入库，需在仓库 **Settings → Secrets and variables → Actions** 一次性配置（值必须是**单行 Base64**，不要把 PEM 原文直接粘进去）：

| 类型 | 名称 | 值（本机执行） |
|---|---|---|
| Secret | `RPK_SIGN_RELEASE_PRIVATE_B64` | `base64 < rpk/sign/release/private.pem \| tr -d '\n'` |
| Secret | `RPK_SIGN_RELEASE_CERTIFICATE_B64` | `base64 < rpk/sign/release/certificate.pem \| tr -d '\n'` |
| Variable（可选） | `RPK_CERT_SHA256` | 当前证书指纹 `87:E1:16:0F:30:CD:16:DF:C2:FD:91:BC:60:3B:B2:94:34:59:53:E5:26:C2:45:A0:1C:62:CE:09:67:58:2D:80` |

- 两个 job 共用同一对签名文件：工作流会检查私钥与证书是否成对，并在设置了 Variable `RPK_CERT_SHA256` 时核对证书指纹；APK 构建后还会用 `apksigner` 核对实际签名指纹，保证 APK 与 RPK 签名一致、且与已发布版本相同。
- 用 `tools/gen-signing.sh` 重新生成证书后，两个 Secret 和 `RPK_CERT_SHA256` 要一起更新，并重新发布两端。
- 恢复出的 `rpk/sign/release/` 只存在于本次 runner 的临时目录，构建结束即销毁；fork 仓库不会继承 Secrets，需要自己配置同一套证书（或同时更换两端的证书）。
- 小米穿戴 SDK 仍不入库，由工作流里的 `tools/fetch-xms-sdk.sh` 现场下载并按 SHA-256 校验；官方链接失效时可在 Secret/Variable 之外改用 `XMS_DEMO_ZIP`，或在本地下载后自行构建。

### 手机 APK

`android/build.sh` 使用 Android SDK 命令行工具（aapt2 / javac / d8 / zipalign / apksigner），不依赖 Gradle 或 AndroidX：

```bash
export ANDROID_HOME=/opt/android-sdk
cd android
./build.sh              # 产出 dist/VelaCmd.apk
```

- 需要 `platforms;android-34`、`build-tools;34.0.0`。
- 签名 keystore 由 `rpk/sign/release/private.pem` + `certificate.pem` 在构建时转成临时 PKCS12，再给 APK 签名；所以 APK 与 RPK 证书天然一致（当前证书 SHA-256 见上）。替换 `rpk/sign/` 后两端需同时重新构建。
- 小米穿戴 SDK 位于 `android/libs/xms-wearable-lib_1.4_release.jar`，由 `tools/fetch-xms-sdk.sh` 从官方示例包提取；仓库不分发（权利与限制见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)）。
- Shizuku 依赖从 Maven Central 取 `dev.rikka.shizuku:api / provider / aidl / shared:13.1.5` 与 `androidx.annotation:annotation:1.3.0`，对应 `android/libs/shizuku-*.jar`、`annotation-1.3.0.jar`；UserService 的 AIDL 在 `android/aidl/io/github/dwvwvvwvwb/velacmd/IShizukuShell.aidl`，由 `build-tools/34.0.0/aidl` 生成 Java 后与源码一起编译。

## 开源与许可

- 本项目自有代码与文档以 **GNU Affero General Public License v3.0（AGPL-3.0-only）** 发布，全文见 [`LICENSE`](LICENSE)，版权行 `Copyright (C) 2026 dwvwvvwvwb`。分发修改版、衍生作品，或把修改版作为网络服务提供时，都需以同一许可证开源（copyleft）。不认可该许可请不要使用本仓库代码。
- 第三方组件与权利归属见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。要点：
  - **小米穿戴 SDK（`xms-wearable-lib 1.4`）权利归小米所有**，不随本项目许可证重新授权，不得单独抽取、转售或用于商业分发。
  - 本项目未对 SDK 使用逆向工程或反编译手段（未修改二进制、未使用反编译源码或私有协议），仅从官方示例包原样提取；官方示例 ZIP 内没有 LICENSE 文件，因此**不宣称已获得明确的再分发许可**。
  - 官方入口：<https://iot.mi.com/vela/quickapp/zh/features/network/interconnect.html>；示例包 AAR 的 SHA-256 等校验信息见 `THIRD_PARTY_NOTICES.md` 与 `tools/fetch-xms-sdk.sh`。
- 以下内容不入库（见 `.gitignore`）：`rpk/sign/` 等密钥文件、小米 SDK 与 `*.aar`、`dist/` 构建产物、`android/build/`、`*.apk`/`*.rpk`/`*.idsig`、`node_modules/`，以及已废弃的旧方案 `plugin_py/`、`termux/`。

## 排障

| 现象 | 检查 |
|---|---|
| 手机 App 显示“等待手环连接” | 小米运动健康是否已连上手环；AstroBox 是否还占着 BLE（划掉 AstroBox）；蓝牙开关重开；点 App **启动桥接服务** |
| 显示“设备管理权限：未授予/申请失败” | 小米运动健康是否在前台/未被杀；打开运动健康看是否有权限弹窗；点 **申请设备权限**；仍不行时重启手机后再申请一次 |
| 手环一直“正在连接手机…” | 手机 App 是否在运行且“消息监听：是”；手环 RPK 与 APK **包名/签名**是否一致（2.0.0 起均为 `io.github.dwvwvvwvwb.velacmd`）；在手机 App 日志里看是否收到 `status` |
| 收到消息但回传失败 | 看手机 App 日志里的 `回传失败 ...`；等 4 秒重试/重开 App；手环是否已熄屏或退回 |
| `tx:` 报“需要授予所有文件访问权限” | 在 VelaCmd App 点 **所有文件访问权限**；Termux 执行 `termux-setup-storage` |
| `tx:` 超时 | Termux 是否被电池优化/冻结；`~/.termux/termux.properties` 中 `allow-external-apps=true` 并执行 `termux-reload-settings`；`/sdcard/Download/VelaCmd/` 是否可写 |
| 命令在 `sh` 里找不到工具 | 普通命令只有 Android 自带 toybox；装得多的工具请用 `tx:`（Termux） |
| `ri:` 报“Shizuku 未运行” | 安装并启动 Shizuku（无线调试 / root / 电脑 adb），确认 Shizuku 通知栏常驻、未被系统杀后台 |
| `ri:` 报“Shizuku 未授权” | VelaCmd App 点 **Shizuku 授权 / 连接用户服务**，Shizuku 弹窗允许；或去 Shizuku → 已授权应用里开启 |
| `ri:` 报“用户服务未连接/连接超时” | 多等 1~2 秒重试；确认 Shizuku 在后台存活（电池优化设为无限制）；Shizuku 重启后再点一次 App 按钮 |
| `ri:` 命令返回 Permission denied | 这是 ADB shell 也没有的权限（如访问其他 App 私有目录、改 `/system`）；改用 `su:`（有 root）或在 `tx:` 里用 Termux 用户身份 |
| 升级后消息被静默丢弃 | 小米穿戴服务缓存了旧签名指纹：手环卸载旧 VelaCmd，手机、手环各重启一次，重装本 RPK；确认 APK 与 RPK 都来自同一份 `dist/`、同一套证书 |
| `md:` 不触发 | 见「MacroDroid / Tasker」一节的 adb 测试；确认 Action 是 `io.github.dwvwvvwvwb.velacmd.ACTION_COMMAND`（2.0.0 起已换包名，旧宏要改 Action） |

## 旧方案（AstroBox 插件 + Termux 轮询）

`plugin_py/` 与 `termux/` 是 1.3.x 之前使用的 AstroBox 插件方案源码，**v1.4.0 起已废弃**。为保持开源仓库整洁，这两个目录与旧插件产物（`dist/bandcmd.abp` 等）已列入 `.gitignore`，不随仓库发布。当前 RPK 源码仍响应 `bind` 请求以兼容旧页面，但不再发送 `installId`、不再轮询 18787 端口。
