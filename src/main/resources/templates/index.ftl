<!DOCTYPE html>
<html lang="zh-TW">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Story Trace - Index</title>
    <style>
        * {
            margin: 0;
            padding: 0;
            box-sizing: border-box;
        }

        body {
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif;
            background: #f5f7fa;
            padding: 20px;
            line-height: 1.6;
        }

        .container {
            max-width: 1200px;
            margin: 0 auto;
        }

        .header {
            background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
            color: white;
            padding: 40px;
            border-radius: 8px;
            margin-bottom: 30px;
            box-shadow: 0 4px 12px rgba(0,0,0,0.15);
        }

        .header h1 {
            font-size: 36px;
            margin-bottom: 10px;
        }

        .header p {
            font-size: 16px;
            opacity: 0.9;
        }

        .stats {
            display: grid;
            grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
            gap: 20px;
            margin-bottom: 30px;
        }

        .stat-card {
            background: white;
            padding: 20px;
            border-radius: 8px;
            box-shadow: 0 2px 8px rgba(0,0,0,0.1);
        }

        .stat-value {
            font-size: 32px;
            font-weight: 700;
            color: #667eea;
            margin-bottom: 5px;
        }

        .stat-label {
            color: #6b7280;
            font-size: 14px;
        }

        .traces {
            background: white;
            border-radius: 8px;
            box-shadow: 0 2px 8px rgba(0,0,0,0.1);
            overflow: hidden;
        }

        .traces-header {
            padding: 20px 30px;
            background: #f9fafb;
            border-bottom: 1px solid #e5e7eb;
            font-weight: 600;
            font-size: 18px;
        }

        .trace-list {
            list-style: none;
        }

        .trace-item {
            border-bottom: 1px solid #e5e7eb;
            transition: background 0.2s;
        }

        .trace-item:last-child {
            border-bottom: none;
        }

        .trace-item:hover {
            background: #f9fafb;
        }

        .trace-link {
            display: block;
            padding: 20px 30px;
            text-decoration: none;
            color: inherit;
        }

        .trace-header {
            display: flex;
            align-items: center;
            justify-content: space-between;
            margin-bottom: 10px;
        }

        .trace-title {
            font-size: 16px;
            font-weight: 600;
            color: #111827;
        }

        .trace-meta {
            display: flex;
            gap: 15px;
            font-size: 13px;
            color: #6b7280;
        }

        .badge {
            padding: 4px 12px;
            border-radius: 12px;
            font-size: 12px;
            font-weight: 600;
        }

        .badge-success { background: #d1fae5; color: #065f46; }
        .badge-error { background: #fee2e2; color: #991b1b; }
        .badge-warning { background: #fef3c7; color: #92400e; }

        .empty-state {
            padding: 60px 30px;
            text-align: center;
            color: #6b7280;
        }

        .empty-state-icon {
            font-size: 64px;
            margin-bottom: 20px;
        }

        .empty-state-title {
            font-size: 20px;
            font-weight: 600;
            margin-bottom: 10px;
        }

        .footer {
            margin-top: 30px;
            text-align: center;
            color: #6b7280;
            font-size: 13px;
        }
    </style>
</head>
<body>
    <div class="container">
        <div class="header">
            <h1>📚 Story Trace Reports</h1>
            <p>Interactive HTTP request flow visualization and debugging</p>
        </div>

        <div class="stats">
            <div class="stat-card">
                <div class="stat-value">${traces?size}</div>
                <div class="stat-label">Total Traces</div>
            </div>
            <div class="stat-card">
                <div class="stat-value">
                    ${traces?filter(t -> !t.failed)?size}
                </div>
                <div class="stat-label">Successful</div>
            </div>
            <div class="stat-card">
                <div class="stat-value">
                    ${traces?filter(t -> t.failed)?size}
                </div>
                <div class="stat-label">Failed</div>
            </div>
        </div>

        <div class="traces">
            <div class="traces-header">
                Recent Traces
            </div>

            <#if traces?has_content>
            <ul class="trace-list">
                <#list traces as trace>
                <li class="trace-item">
                    <a href="${trace.fileName}" class="trace-link">
                        <div class="trace-header">
                            <div class="trace-title">
                                ${trace.method!'-'} ${trace.path!trace.traceId}
                            </div>
                            <div>
                                <#if trace.status??>
                                    <#if (trace.status >= 200 && trace.status < 300)>
                                        <span class="badge badge-success">${trace.status}</span>
                                    <#elseif (trace.status >= 400)>
                                        <span class="badge badge-error">${trace.status}</span>
                                    <#else>
                                        <span class="badge badge-warning">${trace.status}</span>
                                    </#if>
                                </#if>
                                <#if trace.failed>
                                    <span class="badge badge-error">FAILED</span>
                                </#if>
                            </div>
                        </div>
                        <div class="trace-meta">
                            <span>🕒 ${displayFormatter.format(trace.timestamp)}</span>
                            <#if trace.durationMs??>
                                <span>⏱️ ${trace.durationMs}ms</span>
                            </#if>
                            <#if trace.eventCount??>
                                <span>📊 ${trace.eventCount} events</span>
                            </#if>
                            <span>🆔 ${trace.traceId[0..7]}...</span>
                        </div>
                    </a>
                </li>
                </#list>
            </ul>
            <#else>
            <div class="empty-state">
                <div class="empty-state-icon">📭</div>
                <div class="empty-state-title">No traces yet</div>
                <p>Send a request with header <code>X-Story-Trace: on</code> to start tracing</p>
            </div>
            </#if>
        </div>

        <div class="footer">
            Generated by Story Trace at ${displayFormatter.format(generatedAt)}
        </div>
    </div>
</body>
</html>
