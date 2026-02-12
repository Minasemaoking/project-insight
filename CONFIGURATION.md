# Story Trace Configuration

本文件提供 `story-trace` 設定的精簡參考。完整啟用方式請先看 `README.md`。

## 1. Minimal

```yaml
story-trace:
  enabled: true
```

## 2. Recommended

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
    # project-path: /absolute/project/path

  package-include:
    - com.yourcompany

  allowed-environments:
    - dev
    - staging
    - local

  limits:
    max-events-per-trace: 2000
    max-string-len: 500
    max-collection-items: 20
    max-json-depth: 5
    max-sql-params: 50
    slow-event-threshold-ms: 1000

  mask:
    keys:
      - password
      - token
      - authorization
      - secret
      - apiKey
    regex:
      - ".*(pass|pwd|token|auth|secret|card|ssn).*"
    mask-char: "***"
    mask-request-body: false
    mask-response-body: false
```

## 3. Key Defaults

- `trigger.always-on`: `true`
- `trigger.path-include`: `[/**]`
- `trigger.path-exclude`: `[/actuator/**, /health, /metrics]`
- `output.dir`: `build/story-trace`
- `output.max-traces`: `100`
- `limits.max-events-per-trace`: `2000`
- `package-include`: `[]`（空代表不限制包）

## 4. Output Files

- `build/story-trace/index.html`
- `build/story-trace/trace-{uuid}.html`

## 5. Troubleshooting

### No HTML generated

- Confirm `story-trace.enabled: true`.
- Confirm active profile is in `allowed-environments`.
- Confirm request path is not excluded by `trigger.path-exclude`.
- Confirm startup log has `Story Trace enabled`.

### Missing specific events (SQL/Mongo/Redis)

- Confirm corresponding auto configuration bean is registered in startup log.
- Confirm actual call path goes through supported entry points.
- If using local SNAPSHOT, refresh dependency and restart app.

### IDE location mismatch

- Set `story-trace.output.project-path` explicitly.
