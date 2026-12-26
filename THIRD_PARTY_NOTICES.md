# 第三方组件与权利声明

本项目的自有代码与文档以 **GNU Affero General Public License v3.0（AGPL-3.0-only）** 发布，全文见 [`LICENSE`](LICENSE)。
以下第三方组件不属于本项目，其著作权归各自权利人，**不随本项目的 AGPL-3.0 许可证重新授权**。

## 1. 小米穿戴 SDK（xms-wearable-lib 1.4，闭源）

- 组件：`xms-wearable-lib_1.4_release`（AAR 内 `classes.jar`）
- 权利人：**小米科技（Xiaomi）**，著作权及其他权利归小米所有
- 官方入口：<https://iot.mi.com/vela/quickapp/zh/features/network/interconnect.html>
- 官方示例包（开发测试示例）：<https://cdn.cnbj3-fusion.fds.api.mi-img.com/quickapp-vela/interconnect_dev_test_demo.zip>
  - 示例包内路径：`interconnect_dev_test_demo/libs/xms-wearable-lib_1.4_release.aar`
- 版本：1.4
- SHA-256：
  - `xms-wearable-lib_1.4_release.aar`：`9c40fd1c5409bb948523d503af71e2978ae522c35636afe7d64f474c0f6bc195`
  - 从 AAR 原样提取的 `classes.jar`：`0fda1b23e2d87f02041e1d19f7ee8f872c762a4b4eff0dc613fd9c1358526d22`
- 仓库处理方式：**本仓库不包含、不分发该 SDK 的二进制文件**（已由 `.gitignore` 忽略 `android/libs/xms-wearable-lib*` 与 `*.aar`）。本地构建前请运行 `tools/fetch-xms-sdk.sh`，脚本会从上述官方示例包下载、校验 SHA-256，并原样提取 `classes.jar` 到 `android/libs/xms-wearable-lib_1.4_release.jar`。
- 权利声明：**不得单独抽取、转售或用于商业分发**；本 SDK **不随本项目许可证重新授权**。
- 官方示例 ZIP 内**没有 LICENSE 文件**（已用 `unzip -l` 核实，无任何 license/许可文件），因此本项目**不宣称已获得明确的再分发许可**，仅记录来源、版本与哈希。若权利人提出异议，将立即移除相关引用与获取脚本。
- 本项目**未使用逆向工程或反编译手段**处理该 SDK：未修改其二进制文件，未使用反编译得到的源码或私有协议；调用方式仅依据官方文档与示例包/公开 API 签名。本项目未使用第三方重打包或逆向的蓝牙协议。

## 2. Shizuku API

- 组件：`dev.rikka.shizuku:api`、`aidl`、`shared`、`provider` 13.1.5（`android/libs/shizuku-*-13.1.5.jar`）
- 项目：<https://github.com/RikkaApps/Shizuku-API>
- 许可证：Apache License 2.0（<https://www.apache.org/licenses/LICENSE-2.0>）

## 3. AndroidX Annotation

- 组件：`androidx.annotation:annotation:1.3.0`（`android/libs/annotation-1.3.0.jar`）
- 许可证：Apache License 2.0

## 4. 交互设计参考（致谢）

- 手环输入法组件的交互与布局参考社区项目 [NEORUAA/Vela_input_method](https://github.com/NEORUAA/Vela_input_method) 的公开实现与讨论，键盘为适配本应用 192px 设计的独立实现，未直接复用其资源文件。

## 5. 构建与运行环境

- `aiot-toolkit` / `@aiot-toolkit/velasim`（npm，`rpk/package.json`，由 `npm install` 获取，不入库）
- Xiaomi Vela 快应用运行时、小米运动健康、AstroBox 等归小米或相应权利人所有，本仓库不分发。
