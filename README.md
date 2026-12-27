# LINE Pay 通知記帳 Android 原生模板

這是一個**零外部 Runtime 依賴、完全離線（不申請 `INTERNET` 權限）**的純原生 Kotlin / Android 模板專案，透過系統 `NotificationListenerService` 監聽 **LINE Pay 付款與取消／退款通知**，並在本機以 JSONL 格式儲存、去重、統計淨支出、搜尋與匯出。

本專案已完全去識別化：不含任何個人資料、不含圖示（`mipmap-*`）、不含簽章金鑰、且所有 App 名稱／套件名稱／版本號皆已改為標準佔位值，可直接作為 GitHub 開源起始模板。

---

## App 展示

> 以下為填入自訂名稱與示範資料後的實際介面示意。

<table>
  <tr>
    <td align="center"><strong>紀錄清單與月份篩選</strong></td>
    <td align="center"><strong>分享與匯出抽屜</strong></td>
    <td align="center"><strong>設定與備份還原</strong></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/records.png" alt="紀錄清單與月份篩選" width="260" /></td>
    <td><img src="docs/screenshots/share.png" alt="分享與匯出抽屜" width="260" /></td>
    <td><img src="docs/screenshots/settings.png" alt="設定與備份還原" width="260" /></td>
  </tr>
</table>

---

## 1. 功能特色

- **純離線隱私設計**：`AndroidManifest.xml` 刻意不申請網路權限，所有紀錄只保存在 App 內部空間（`captures.jsonl`）。
- **付款／退款／收款分類解析**：內建 `LinePayParser.kt`，支援 LINE 內建錢包（`jp.naver.line.android`）與台灣獨立版 LINE Pay（`com.linepaytw.upay`、`com.linecorp.linepay`），自動區分付款、取消／退款、收款、轉帳，並計算月度淨支出與 `LINE POINTS` 點數折抵。
- **背景執行緒與原子寫入**：通知解析與檔案寫入於背景執行緒完成，避免阻塞主執行緒；修改／刪除紀錄採暫存檔 + `renameTo` 原子寫入。
- **智慧去重與備份還原**：以「金額 + 交易類型 + 時間窗（120 秒）+ 商店名稱（或原始文字）」去重，不會誤刪同對話串的其他付款通知。
- **完整匯出與管理**：支援月份切換、即時搜尋、單筆編輯／刪除、手動補登、JSONL 備份匯入，以及匯出 **JSONL / CSV（含 UTF-8 BOM）/ 純文字摘要**。

---

## 2. 使用前必須補齊／替換的項目

在正式建置或發布之前，請依序補齊以下佔位項目：

| 項目 | 檔案位置 | 目前佔位值 | 你需要做的事 |
| :--- | :--- | :--- | :--- |
| 1. 套件名稱 | `app/build.gradle.kts` | `com.example.paymentcapture` | 修改 `namespace` 與 `applicationId` 為你的反向網域 ID |
| 2. Kotlin package 與目錄 | `app/src/main/java/com/example/paymentcapture/`、`app/src/test/java/com/example/paymentcapture/` | `package com.example.paymentcapture` | 將資料夾路徑與所有 `.kt` 檔首行 `package` 同步改為你的套件名稱 |
| 3. App 顯示名稱 | `app/src/main/res/values/strings.xml` | `YOUR_APP_NAME` | 修改 `<string name="app_name">`（`AndroidManifest.xml` 與主畫面皆會自動讀取） |
| 4. 專案名稱 | `settings.gradle.kts` | `PaymentCaptureTemplate` | 依需要修改 `rootProject.name` |
| 5. 版本號 | `app/build.gradle.kts` | `versionCode = 1`、`versionName = "1.0.0"` | 依你的發行計畫設定初始版號與後續遞增 |
| 6. App 圖示 | `app/src/main/res/mipmap-*` 與 `app/src/main/AndroidManifest.xml` | **已全部移除（無圖示）** | 自行準備 `ic_launcher.png` / `ic_launcher_round.png`（或 Adaptive Icon）放入 `res/mipmap-*`，並在 `AndroidManifest.xml` 的 `<application>` 補回 `android:icon="@mipmap/ic_launcher"` 與 `android:roundIcon="@mipmap/ic_launcher_round"` |
| 7. Release 簽章憑證 | `local.properties`（參考 `local.properties.example`） | 未配置（自動回退 debug 簽章） | 複製 `local.properties.example` 為 `local.properties` 並填入你的 keystore 路徑、別名與密碼 |
| 8. 授權著作權人 | `LICENSE` | `YOUR_NAME` | 替換為你的名稱或組織 |

### 產生 Release Keystore 範例指令

```bash
keytool -genkeypair -v -keystore release.keystore -alias my-app-key -keyalg RSA -keysize 2048 -validity 10000
```

> 安全提醒：`local.properties` 與 `*.keystore` / `*.jks` 已列入 `.gitignore`，**切勿將金鑰或密碼提交至 GitHub**。

---

## 3. 如果你想改為擷取其他 App 的通知

本模板雖然預設針對 LINE Pay 付款與退款通知，但所有解析邏輯已獨立抽離至 `LinePayParser.kt`（無 Android 相依性），要支援其他支付 App 或銀行通知只需要改 4 個地方：

1. **目標 App 套件名稱（Package Name）**
   - 在 `LinePayParser.kt` 中修改 `LINE_PACKAGES`（以及若不需額外文字識別即可判斷的 `STANDALONE_LINE_PAY_PACKAGES`）。
   - 不確定目標 App 的套件名稱時，可在 Google Play 商店網址 `?id=<package_name>` 查詢，或使用 `adb shell pm list packages` 在實機確認。
2. **來源識別條件**
   - 修改 `LINE_WALLET_REGEX`（用於共用通訊軟體如 LINE 中過濾特定官方帳號或對話名稱）。若目標是獨立支付 App，可直接使用套件名稱比對。
3. **交易關鍵字與正則表達式**
   - `PAYMENT_KEYWORDS` / `REFUND_KEYWORDS` / `RECEIVE_KEYWORDS` / `TRANSFER_KEYWORDS`：對應目標通知的狀態字詞。
   - `AMOUNT_REGEX` / `AMOUNT_FALLBACK_REGEX`：對應幣別符號與金額格式。
   - `MERCHANT_REGEXES`：對應商店名稱出現的句型。
   - `POINTS_REGEX`：可改為回饋金、點數或其他欄位，不需要時可回傳 `null`。
4. **用實機除錯紀錄驗證並補單元測試**
   - 先安裝 App 並開啟系統「通知存取權限」，收到一筆真實通知後進 App 的「設定 -> 除錯紀錄」查看實際攔截到的 `title` / `text` 格式。
   - 依真實格式（先做去識別化處理）在 `app/src/test/java/.../LinePayParserAndStoreTest.kt` 新增測試案例，確保付款、退款與無金額雜訊皆符合預期。

---

## 4. 建置與測試指令

環境需求：**JDK 17 或 JDK 21**、**Android SDK（`compileSdk 35`）**。

### Windows PowerShell

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-21"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"

.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintVitalRelease assembleRelease
```

### macOS / Linux

```bash
chmod +x gradlew
./gradlew testDebugUnitTest
./gradlew lintVitalRelease assembleRelease
```

產出的 Release APK 預設位於 `app/build/outputs/apk/release/app-release.apk`；建議發布或安裝前重新命名為 `<app-slug>-v<versionName>-b<versionCode>-<buildType>.apk` 以利辨識版本。

---

## 5. 專案結構

```text
.
├── app/
│   ├── build.gradle.kts                  # 套件 ID、版號、簽章讀取設定
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml       # 無 INTERNET 權限、無圖示骨架
│       │   ├── java/com/example/paymentcapture/
│       │   │   ├── CaptureStore.kt       # JSONL 原子寫入、去重、匯入、編刪
│       │   │   ├── LinePayListenerService.kt # 背景執行緒 NotificationListenerService
│       │   │   ├── LinePayParser.kt      # 純 Kotlin 通知解析與 CSV/文字格式化
│       │   │   └── MainActivity.kt       # Mint 風格介面、月份篩選、搜尋、匯出/匯入
│       │   └── res/values/strings.xml    # App 顯示名稱單一設定點
│       └── test/java/com/example/paymentcapture/
│           └── LinePayParserAndStoreTest.kt # 6 項 JVM 單元測試
├── gradle/wrapper/                       # Gradle Wrapper 8.9
├── .gitignore
├── LICENSE
├── local.properties.example
├── README.md
└── settings.gradle.kts
```

---

## 6. 授權

本專案採 MIT License，請先將 `LICENSE` 內的 `YOUR_NAME` 替換為你的名稱。
