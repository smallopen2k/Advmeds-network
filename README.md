# Advmeds-network

公司共用的網路偵測 Library，給照護站（mPHR_HealthStation_V2）、mWall_Launcher 等 App 引用。

> 目前狀態：**第二階段完成**（判斷核心＋Android 層），兩個 App 尚未改用。規劃與決策見 [`docs/plans/2026-12-03_公司共用網路偵測Library規劃.md`](docs/plans/2026-12-03_公司共用網路偵測Library規劃.md)。

## 判斷原則

- 連得到公司主機就正常，連不到就異常；不分醫院類型與原因，一律需要報修處理。
- 外網探測只當附帶資訊，不影響判斷。
- 可設定的清單（白名單 IP、公司主機、外網探測網址、讀時間網址）：不給參數用預設；給參數時可選「預設＋自訂」或「只用自訂」。

## 階段

| 階段 | 內容 | 狀態 |
|---|---|---|
| 1 | 純 Kotlin 判斷核心（不依賴 Android） | 完成 |
| 2 | Android 層：網路監看、主動探測、OkHttp 攔截器 | 完成 |

## 規格

| 項目 | 值 |
|---|---|
| 套件 | `com.advmeds.network` |
| minSdk | 22（照護站） |
| compileSdk | 34 |
| AGP / Kotlin / Gradle | 8.1.1 / 1.9.23 / 8.14.5 |
| JDK | 17 |

版本與兩個使用端對齊，不要自行升級。

## 匯出 AAR

```bash
./export-aar.sh
```

會先跑單元測試，再產出 `release/advmeds-network-<版本>-release.aar`。版本號改 `gradle.properties` 的 `LIBRARY_VERSION_NAME`，並同步 `AdvmedsNetwork.VERSION`（單元測試會檢查兩者一致）。

## 使用端引用

1. 把 AAR 複製到 App 的 `app/libs/`。
2. 在 `app/build.gradle` 加入（AAR 不會帶入相依套件，App 需自備 coroutines 1.6.4 以上與 OkHttp 4.7.2 以上）：

```groovy
implementation files('libs/advmeds-network-0.3.0-release.aar')
```

3. 讀時間網址是 `http://`，App 需允許明文連線（`usesCleartextTraffic` 或 network security config）。
4. 要顯示 Wi-Fi 訊號格數時，App 自行宣告 `ACCESS_WIFI_STATE`；沒宣告時訊號為空。

## 用法

```kotlin
// 整個 App 建立一個
val monitor = NetworkMonitor(context, NetworkConfig(), logger = NetworkLogger { msg, e -> Timber.d(e, msg) })
monitor.start()

// 公司 API 請求結果
val client = OkHttpClient.Builder().addInterceptor(CompanyApiInterceptor(monitor)).build()

// 有常駐連線（例如 SignalR）時回報；沒有可不呼叫
monitor.reportHeartbeat(connected = true)

// 畫面
monitor.snapshot.collect { it.state; it.indicator }

// 公司主機或探測網址要等讀完設定才知道時（例如照護站可自訂伺服器），之後再更換
monitor.updateConfig(NetworkConfig(
    companyHosts = ListSetting.Only(listOf("my-server.example.com")),
    companyProbeUrls = ListSetting.Only(listOf("https://my-server.example.com/")),
))

// 進入「連不到公司」時會自動探測一次；也可手動
val report = monitor.probeNow()
report.companyReachable; report.verdict?.code; report.standardErrorCode
```

設定（每個清單都可：不給＝預設、`DefaultPlus`＝預設＋自訂、`Only`＝只用自訂）：

```kotlin
NetworkConfig(
    companyHosts = ListSetting.Only(listOf("thai-mphr-api.docloop.pro")),
    allowlistIps = ListSetting.DefaultPlus(listOf("1.2.3.4")),
)
```

## 實機測試

```bash
./gradlew :demo:installDebug
adb logcat -s AdvmedsNetwork
```

## 結構

```
Advmeds-network/
├── network/                 Library 模組
│   └── src/main/java/com/advmeds/network/
│       ├── core/            純 Kotlin 判斷核心（不可引用 android.*）
│       ├── monitor/         持續監看、OkHttp 攔截器
│       └── probe/           主動探測
├── demo/                    實機測試 App（不發佈）
├── docs/plans/              計畫書
└── export-aar.sh            匯出 AAR
```
