# Story Trace Spring Boot Starter

Story Trace 是一個 Spring Boot Starter，用來將單次 HTTP 請求的執行流程輸出為本地 HTML Trace（時間軸 + 事件明細），方便在開發與測試環境排查效能與錯誤。

## 文件導覽

- `README.md`：快速上手、核心能力、常見問題
- `CONFIGURATION.md`：完整設定鍵與預設值
- `CONTRIBUTING.md`：開發與 PR 規範

## 1. 功能摘要

- 零侵入：不需修改業務程式即可啟用追蹤。
- 本地輸出：每次請求可生成 `build/story-trace/trace-*.html`。
- 可視化：包含 HTTP、Service、SQL、Mongo、外部 HTTP 呼叫等事件。
- 源碼定位：事件可對應 class/method/line（依實際可解析資訊）。
- 敏感資料遮罩：內建常見敏感欄位遮罩。

## 2. 環境需求

- Java 17+
- Spring Boot 3.0+
- Gradle 或 Maven

## 3. 安裝

### Gradle (Kotlin DSL)

```kotlin
repositories {
    mavenLocal() // 使用本機 SNAPSHOT 時必須
    mavenCentral()
}

dependencies {
    implementation("com.insight:story-trace-spring-boot-starter:1.0.0-SNAPSHOT")
}
```

### Gradle (Groovy)

```gradle
repositories {
    mavenLocal() // 使用本機 SNAPSHOT 時必須
    mavenCentral()
}

dependencies {
    implementation 'com.insight:story-trace-spring-boot-starter:1.0.0-SNAPSHOT'
}
```

### Maven

```xml
<dependency>
  <groupId>com.insight</groupId>
  <artifactId>story-trace-spring-boot-starter</artifactId>
  <version>1.0.0-SNAPSHOT</version>
</dependency>
```

## 4. 最小啟用配置

`application-dev.yml`：

```yaml
story-trace:
  enabled: true
```

啟用後，請求完成會輸出：

- `build/story-trace/trace-{uuid}.html`
- `build/story-trace/index.html`

## 5. 建議配置

```yaml
story-trace:
  enabled: true

  trigger:
    always-on: true
    header-name: X-Story-Trace
    header-value: on
    path-include:
      - /**
    path-exclude:
      - /actuator/**
      - /health
      - /metrics

  output:
    dir: build/story-trace
    max-traces: 100
    auto-open: false
    # project-path: /path/to/your/project

  package-include:
    - com.yourcompany

  allowed-environments:
    - dev
    - staging
    - local
```

說明：

- 建議設定 `package-include`，可降低追蹤開銷與雜訊。
- 生產環境建議 `always-on: false`，改用 header 按需追蹤。

## 6. 支援的追蹤類型

- HTTP：進入/回應
- Chapter：Controller/Service 方法章節
- SQL：查詢/更新（MyBatis、JPA/Hibernate）
- MongoDB：查詢/更新（Repository、Template、Command）
- Redis：查詢/更新（連線代理 + 命令資訊）
- 外部 HTTP：RestTemplate、RestClient、Feign、WebClient

## 7. 常見問題

### Q1: 沒有產生 HTML

檢查：

- `story-trace.enabled: true`
- 目前 profile 在 `allowed-environments` 內
- 請求路徑未被 `path-exclude` 排除
- 日誌有 `Story Trace enabled`

### Q2: 有 trace 檔案但沒有某類事件（例如 Mongo/Redis）

先確認：

- 對應 AutoConfiguration 有註冊成功（看啟動日誌）
- 實際呼叫路徑有走到可攔截入口（Repository/Template/Client）
- 若使用本機 SNAPSHOT，應用端有 `--refresh-dependencies` 或重啟後成功載入新版本

### Q3: IDE 跳轉不準

- 檢查 `output.project-path` 是否正確。
- 若未設置，預設使用 `user.dir`。

## 8. 本機開發與發佈

在本專案：

```bash
./gradlew clean build -x test
./gradlew publishToMavenLocal
```

在使用端專案：

```bash
./gradlew --refresh-dependencies bootRun
```

## 9. 設計原則

- 預設只服務開發/測試排查，不取代正式 APM 平台。
- 追蹤資料以可讀、可定位、可快速對照程式碼為優先。
