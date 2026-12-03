# Advmeds-network 專案說明

## 語言

- 對話、說明、程式註解一律使用繁體中文。

## 專案定位

- 公司共用網路偵測 Library，使用端為照護站（mPHR_HealthStation_V2，大量出貨的照護站，修改要保守）與 mWall_Launcher。
- 規劃與已定案決策見 `docs/plans/2026-12-03_公司共用網路偵測Library規劃.md`，動工前先讀。

## 限制

- minSdk 固定 22，不可提高。
- AGP 8.1.1、Kotlin 1.9.23、Gradle 8.14.5、JDK 17 與使用端對齊，不可自行升級。
- `core/` 不可引用 `android.*` 類別或第三方套件，以便用 JVM 單元測試覆蓋所有組合。
- coroutines 以 1.6.4 編譯、OkHttp 為 compileOnly 4.7.2：取使用端中較舊者，不可提高。
- 錯誤代碼沿用 mWall 已發佈的編號（NET-001…），只新增、不改號。
- 預設值（公司主機、白名單 IP、探測網址）可被使用端覆寫，不可在判斷邏輯中寫死。

## 驗證

- 最小範圍：`./gradlew :network:testDebugUnitTest`
- 匯出：`./export-aar.sh`
- 實機：`./gradlew :demo:installDebug`，`adb logcat -s AdvmedsNetwork`。rk3588 會被照護站搶回前景，點擊前先確認 demo 在前景。

## 計畫文件

- 放在 `docs/plans/`，命名 `YYYY-MM-DD_主題說明.md`。
