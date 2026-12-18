# NFC 读写器（NfcTool）

一个纯 Java、零第三方依赖的安卓 App：读取 NFC 卡数据后，可以
**写入 NFC 贴片/卡片**、**模拟成卡片让另一部手机读取**，以及**复制 Mifare Classic 卡**。

## 功能

| 模式 | 说明 |
|------|------|
| 🔍 读卡 | 贴近卡片自动识别：NDEF 卡直接解析记录（文本/URI/MIME）；Mifare Classic 卡自动用内置密钥字典 + 自定义密钥逐扇区认证并读出全部块数据（HEX）；也能读取处于「模拟模式」的另一部手机 |
| ✏️ 写入NDEF卡 | 把 NDEF 缓冲区数据写入 NTAG 贴片/空白 NDEF 卡；未格式化的卡自动先格式化再写入。对 Mifare Classic 卡有安全保护（禁止误格式化） |
| 💾 复制MFC卡 | 把 Mifare Classic dump（含 0 块 UID 和密钥块）写入 CUID 等 UID 可写复制卡，实现整卡复制 |
| 📡 模拟卡片（HCE） | 本机通过 HCE 模拟成一张 NFC Forum Type 4 标准 NDEF 标签，另一部手机（安卓/iPhone）或任意 NFC 读卡器贴上来即可读到数据 |

另外支持手动输入文本存入 NDEF 缓冲区、手动添加自定义 Mifare Classic 密钥（12 位十六进制）。

## 使用流程

**复制 Mifare Classic 卡到贴片（需 CUID 复制贴片）：**
1. 「读卡」→ 贴近源卡 → 查看各扇区认证结果（全认证成功才能完整复制）
2. 「复制MFC卡」→ 贴近 CUID 空白贴片 → 查看写入结果
3. ⚠ 只复制自己的卡；加密扇区（密钥不在字典中）手机端无法读取

**写入 NTAG 贴片：**
1. 「读卡」读一张 NDEF 卡，或输入文本点「存入 NDEF 缓冲区」
2. 「写入NDEF卡」→ 贴近贴片 → 完成

**传给另一部手机：**
切到「模拟卡片」→ 保持屏幕常亮 → 两部手机背面相贴，对方（安卓/iPhone）即可读到 NDEF 缓冲区数据

## 技术要点与限制

- **HCE 模拟采用 NFC Forum Type 4 Tag 标准协议**（AID `D2760000850101` + ISO 7816-4 APDU），
  因此对方无需安装本 App，系统级 NFC 读取即可识别
- 模拟模式要求**屏幕点亮**（`requireDeviceScreenOn=true`），锁屏不影响
- Android Beam 已从 Android 10 起移除，本 App 不依赖它
- **无法复制加密卡**：Mifare Classic 加密扇区、CPU 卡（银行卡/公交卡）的数据读不出来，
  也就无法模拟；本 App 面向普通 NDEF 标签/卡
- 手机 NFC 只支持 13.56MHz，无法读写 125KHz ID 卡

## 编译

环境：JDK 17、Android SDK（platform-34 + build-tools 34.0.0）、Gradle 8.7（已带 Wrapper）

```bash
# 方式一：Android Studio 直接打开本目录，Run 即可

# 方式二：命令行
echo "sdk.dir=/你的/Android/Sdk路径" > local.properties
./gradlew assembleRelease   # 产物：app/build/outputs/apk/release/app-release.apk
```

发布签名密钥已随源码附带（`app/nfctool.keystore`，store/key 密码均为 `nfctool123`，
仅供个人测试，正式发布请更换为自己的密钥）。

## 权限

仅申请 `android.permission.NFC` 一个权限，无网络、无存储权限，完全离线运行。

## 项目结构

```
app/src/main/java/com/example/nfctool/
├── MainActivity.java          # 主界面 + 读卡/写卡/复制逻辑（ReaderMode）
├── NdefType4HceService.java   # HCE 服务：模拟 Type 4 NDEF 标签
├── Type4Reader.java           # 手动 APDU 读取 Type 4 标签（读对方手机）
├── MfcHelper.java             # Mifare Classic 扇区级读写（密钥字典、dump、复制）
├── MfcDump.java               # MFC 数据镜像模型 + JSON 持久化
└── CardDataStore.java         # NDEF 缓冲区：SharedPreferences 存 NDEF 消息
app/src/main/res/xml/apduservice.xml  # HCE AID 注册
```
