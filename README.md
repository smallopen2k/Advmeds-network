# Advmeds-network

公司共用的網路偵測 Library，給照護站（mPHR_HealthStation_V2）、mWall_Launcher 等 App 引用。

> 目前狀態：**專案骨架**，尚未有判斷邏輯。規劃與決策見 [`docs/plans/2026-12-03_公司共用網路偵測Library規劃.md`](docs/plans/2026-12-03_公司共用網路偵測Library規劃.md)。

## 判斷原則

- 連得到公司主機就正常，連不到就異常；不分醫院類型與原因，一律需要報修處理。
- 外網探測只當附帶資訊，不影響判斷。
- 可設定的清單（白名單 IP、公司主機、外網探測網址、讀時間網址）：不給參數用預設；給參數時可選「預設＋自訂」或「只用自訂」。

## 階段

| 階段 | 內容 | 狀態 |
|---|---|---|
| 1 | 純 Kotlin 判斷核心（不依賴 Android） | 進行中 |
| 2 | Android 層：網路監看、主動探測、OkHttp 攔截器 | 未開始 |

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
2. 在 `app/build.gradle` 加入：

```groovy
implementation files('libs/advmeds-network-0.1.0-release.aar')
```

## 結構

```
Advmeds-network/
├── network/                 Library 模組
│   └── src/main/java/com/advmeds/network/
├── docs/plans/              計畫書
└── export-aar.sh            匯出 AAR
```
