# NFC 读写器（NFC Writer）

> 把你的安卓手机变成一台 NFC 读写器：读卡、写贴片、复制 Mifare Classic 卡，还能把手机模拟成卡片给别的手机（包括 iPhone）读取。

纯 Java 开发、**零第三方依赖**、只申请 NFC 一个权限、完全离线运行。安装包仅 ~26 KB。

![Platform](https://img.shields.io/badge/platform-Android%207.0%2B-blue)
![Language](https://img.shields.io/badge/language-Java-orange)
![Dependencies](https://img.shields.io/badge/dependencies-none-brightgreen)

---

## 功能一览

| 模式 | 说明 |
|------|------|
| 🔍 **读卡** | 贴近卡片自动识别类型：<br>· NDEF 卡/贴片：解析全部记录（文本 / URI / MIME 自动解码，HEX 兜底）<br>· Mifare Classic 卡：内置常见密钥字典逐扇区认证，读出全部块数据<br>· 也能读取处于「模拟卡片」模式的另一部手机 |
| ✏️ **写入 NDEF 卡** | 把缓冲区数据写入 NTAG 贴片/空白 NDEF 卡；未格式化的卡自动先格式化再写入；遇到 Mifare Classic 卡有防误清空保护 |
| 💾 **复制 MFC 卡** | 把 Mifare Classic 数据（含 0 块 UID 和密钥块）写入 CUID 等 UID 可写复制卡，实现整卡复制 |
| 📡 **模拟卡片（HCE）** | 本机模拟成一张 NFC Forum Type 4 标准 NDEF 标签——另一部手机（安卓 / iPhone）或任意 NFC 读卡器贴上来就能读到数据，**对方无需安装本 App** |

附加能力：手动输入文本直接写入/模拟；手动添加自定义 Mifare Classic 密钥。

---

## 快速上手

### 复制一张 Mifare Classic 卡到贴片

```
读卡（贴源卡） → 查看扇区认证结果 → 复制MFC卡（贴 CUID 空白贴片） → 完成
```

- 16/16 扇区认证成功才能完整复制
- ⚠️ 请只复制**自己的**卡片；复制他人门禁卡可能违反管理规定

### 给 NTAG 贴片写入文本/网址

```
读一张 NDEF 卡（或手动输入文本） → 写入NDEF卡（贴贴片） → 完成
```

写入网址的贴片贴在桌上，任何手机碰一下即弹出——包括 iPhone（iPhone 7+ 支持后台读 NDEF 标签）。

### 把内容传给另一部手机

```
（发送方）模拟卡片模式，屏幕保持常亮
（接收方）任意 NFC 读取方式贴近发送方背面
```

---

## 兼容性

| 卡片类型 | 读取 | 写入/复制 |
|---------|------|----------|
| NTAG213/215/216 贴片 | ✅ | ✅ |
| 标准 NDEF 卡（Type 1/2/4） | ✅ | ✅（未锁定） |
| Mifare Classic（默认密钥） | ✅ 全扇区 | ✅ 可复制到 CUID 卡 |
| Mifare Classic（自定义密钥） | ⚠️ 需手动添加密钥 | ⚠️ 同上 |
| Mifare Classic（强加密） | ❌ 手机端无解（需 Proxmark3 等专业设备） | ❌ |
| CPU 卡（银行卡/公交卡） | ❌ 安全芯片保护 | ❌ |
| 125KHz ID 卡 | ❌ 频段不支持（手机仅 13.56MHz） | ❌ |
| iPhone（作为被写入方） | — | ❌ iOS 系统级限制，只能由 iPhone 主动读取 |

内置 Mifare Classic 密钥字典：`FFFFFFFFFFFF`、`A0A1A2A3A4A5`、`D3F7D3F7D3F7` 等 12 组常见密钥，可在 App 内补充自定义密钥。

---

## 技术实现

```
app/src/main/java/com/example/nfctool/
├── MainActivity.java          # 主界面 + 读卡/写卡/复制调度（NFC ReaderMode）
├── NdefType4HceService.java   # HCE 服务：模拟 NFC Forum Type 4 NDEF 标签
├── Type4Reader.java           # ISO-DEP APDU 手动读取 Type 4 标签（读对方手机）
├── MfcHelper.java             # Mifare Classic 扇区级读写（密钥字典、dump、复制）
├── MfcDump.java               # MFC 数据镜像模型 + JSON 持久化
└── CardDataStore.java         # NDEF 缓冲区（SharedPreferences）
```

**几个关键设计：**

- **HCE 模拟走 NFC Forum Type 4 Tag 标准协议**（AID `D2760000850101` + ISO 7816-4 SELECT/READ BINARY），所以接收方是系统级识别，安卓、iPhone、专业读卡器通吃，不依赖已废弃的 Android Beam
- **Mifare Classic 读取**基于 `android.nfc.tech.MifareClassic` API，逐扇区尝试 KeyA/KeyB 认证，带断线重连与重新认证逻辑
- **复制功能**会写入包括 0 块（UID）和密钥块在内的全部数据，因此目标卡必须是 CUID 等 UID 可写复制卡；普通卡的 0 块写入会失败并明确提示
- **NDEF 写入保护**：检测到 Mifare Classic 技术时拒绝格式化，防止误清空在用卡片

---

## 编译构建

环境：JDK 17、Android SDK（platform-34 + build-tools 34.0.0）、Gradle 8.7（已附带 Wrapper）

```bash
# 方式一：Android Studio 打开本目录，直接 Run

# 方式二：命令行
echo "sdk.dir=/你的/Android/Sdk路径" > local.properties
./gradlew assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

发布签名密钥随仓库附带（`app/nfctool.keystore`，密码均为 `nfctool123`），仅供个人测试。如需对外分发，请更换为自己的密钥。

---

## 系统要求

- Android 7.0（API 24）及以上
- 手机需具备 NFC 功能
- Mifare Classic 支持依赖 NXP 方案 NFC 芯片（绝大多数支持 `MifareClassic` 技术的机型即可）
- 模拟卡片模式需屏幕保持点亮（安卓系统对 HCE 的硬性要求）

## 免责声明

本工具仅供学习研究及处理**本人合法持有**的 NFC 卡片。请勿用于复制他人门禁卡、盗刷、绕过授权等用途，由此产生的任何后果由使用者自行承担。

## License

MIT
