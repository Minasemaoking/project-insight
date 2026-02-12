<!DOCTYPE html>
<html lang="zh-TW">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Story Trace - ${session.traceId}</title>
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
            max-width: 1400px;
            margin: 0 auto;
            background: white;
            border-radius: 8px;
            box-shadow: 0 2px 8px rgba(0,0,0,0.1);
        }

        .header {
            padding: 30px;
            background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
            color: white;
            border-radius: 8px 8px 0 0;
        }

        .header h1 {
            font-size: 28px;
            margin-bottom: 10px;
        }

        .header-meta {
            display: flex;
            gap: 30px;
            margin-top: 15px;
            font-size: 14px;
        }

        .header-meta-item {
            display: flex;
            align-items: center;
            gap: 8px;
        }

        .badge {
            padding: 4px 12px;
            border-radius: 12px;
            font-size: 12px;
            font-weight: 600;
        }

        .badge-success { background: #10b981; color: white; }
        .badge-error { background: #ef4444; color: white; }
        .badge-warning { background: #f59e0b; color: white; }

        .filters {
            padding: 20px 30px;
            background: #f9fafb;
            border-bottom: 1px solid #e5e7eb;
            display: flex;
            gap: 10px;
            flex-wrap: wrap;
        }

        .filter-btn {
            padding: 8px 16px;
            border: 1px solid #d1d5db;
            background: white;
            border-radius: 6px;
            cursor: pointer;
            font-size: 13px;
            transition: all 0.2s;
        }

        .filter-btn:hover {
            background: #f3f4f6;
        }

        .filter-btn.active {
            background: #667eea;
            color: white;
            border-color: #667eea;
        }

        .timeline {
            padding: 30px;
        }

        .event {
            margin-bottom: 20px;
            border-left: 3px solid #d1d5db;
            padding-left: 20px;
            position: relative;
        }

        .event::before {
            content: '';
            position: absolute;
            left: -7px;
            top: 5px;
            width: 11px;
            height: 11px;
            border-radius: 50%;
            background: #d1d5db;
        }

        .event.http-in::before, .event.http-out::before { background: #3b82f6; }
        .event.chapter::before { background: #8b5cf6; }
        .event.sql-query::before { background: #10b981; }
        .event.sql-update::before { background: #f59e0b; }
        .event.mongo-query::before { background: #06b6d4; }
        .event.mongo-update::before { background: #f97316; }
        .event.redis-query::before { background: #ec4899; }
        .event.redis-update::before { background: #f43f5e; }
        .event.http-call::before { background: #6366f1; }
        .event.error::before { background: #ef4444; }

        .event.error {
            border-left-color: #ef4444;
        }

        .event-header {
            display: flex;
            align-items: center;
            gap: 10px;
            margin-bottom: 10px;
        }

        .event-type {
            padding: 4px 10px;
            border-radius: 4px;
            font-size: 11px;
            font-weight: 600;
            text-transform: uppercase;
        }

        .type-http-in { background: #dbeafe; color: #1e40af; }
        .type-http-out { background: #dbeafe; color: #1e40af; }
        .type-chapter { background: #ede9fe; color: #5b21b6; }
        .type-sql-query { background: #d1fae5; color: #065f46; }
        .type-sql-update { background: #fef3c7; color: #92400e; }
        .type-mongo-query { background: #cffafe; color: #164e63; }
        .type-mongo-update { background: #ffedd5; color: #9a3412; }
        .type-redis-query { background: #fce7f3; color: #831843; }
        .type-redis-update { background: #ffe4e6; color: #881337; }
        .type-http-call { background: #e0e7ff; color: #3730a3; }
        .type-error { background: #fee2e2; color: #991b1b; }

        .event-title {
            font-weight: 600;
            font-size: 16px;
        }

        .event-summary {
            color: #6b7280;
            font-size: 14px;
            margin-bottom: 10px;
        }

        .source-location {
            display: inline-flex;
            align-items: center;
            gap: 6px;
            padding: 4px 10px;
            background: #f0fdf4;
            border: 1px solid #86efac;
            border-radius: 4px;
            font-size: 12px;
            color: #166534;
            text-decoration: none;
            margin-left: 10px;
            transition: all 0.2s;
        }

        .source-location:hover {
            background: #dcfce7;
            border-color: #4ade80;
        }

        .source-location-icon {
            font-size: 14px;
        }

        /* ========== 瀑布圖樣式 ========== */
        .waterfall-container {
            padding: 30px;
            background: white;
            border-bottom: 1px solid #e5e7eb;
        }

        .waterfall-header {
            display: flex;
            justify-content: space-between;
            align-items: center;
            margin-bottom: 20px;
        }

        .waterfall-title {
            font-size: 18px;
            font-weight: 600;
            color: #111827;
        }

        .waterfall-legend {
            display: flex;
            gap: 15px;
            font-size: 12px;
        }

        .legend-item {
            display: flex;
            align-items: center;
            gap: 5px;
        }

        .legend-color {
            width: 16px;
            height: 16px;
            border-radius: 3px;
        }

        #waterfall-svg {
            width: 100%;
            border: 1px solid #e5e7eb;
            border-radius: 6px;
            background: #fafafa;
        }

        .waterfall-event {
            cursor: pointer;
            transition: opacity 0.2s;
        }

        .waterfall-event:hover {
            opacity: 0.8;
        }

        .waterfall-event rect {
            stroke: rgba(0,0,0,0.1);
            stroke-width: 1;
        }

        .waterfall-event.error rect {
            stroke: #dc2626;
            stroke-width: 2;
        }

        .waterfall-tooltip {
            position: absolute;
            background: rgba(0, 0, 0, 0.9);
            color: white;
            padding: 10px 12px;
            border-radius: 6px;
            font-size: 12px;
            pointer-events: none;
            opacity: 0;
            transition: opacity 0.2s;
            z-index: 1000;
            max-width: 400px;
        }

        .waterfall-tooltip.show {
            opacity: 1;
        }

        /* 事件高亮效果 */
        .event.highlight {
            animation: highlight-pulse 1.5s ease-in-out;
            border-left-color: #f59e0b !important;
            background: #fffbeb;
        }

        @keyframes highlight-pulse {
            0%, 100% {
                background: #fffbeb;
                transform: scale(1);
            }
            50% {
                background: #fef3c7;
                transform: scale(1.02);
            }
        }

        .event-data {
            background: #f9fafb;
            padding: 12px;
            border-radius: 6px;
            font-size: 13px;
            margin-bottom: 10px;
        }

        .event-data-item {
            margin-bottom: 6px;
        }

        .event-data-key {
            color: #6b7280;
            font-weight: 500;
        }

        details {
            margin-top: 10px;
        }

        summary {
            cursor: pointer;
            padding: 8px 12px;
            background: #f3f4f6;
            border-radius: 6px;
            font-size: 13px;
            font-weight: 500;
            user-select: none;
        }

        summary:hover {
            background: #e5e7eb;
        }

        .details-content {
            margin-top: 10px;
            padding: 12px;
            background: #fafafa;
            border-radius: 6px;
            font-size: 13px;
            font-family: 'Monaco', 'Menlo', monospace;
            white-space: pre-wrap;
            word-break: break-word;
        }

        .slow-indicator {
            color: #f59e0b;
            font-weight: 600;
        }

        .footer {
            padding: 20px 30px;
            background: #f9fafb;
            border-top: 1px solid #e5e7eb;
            text-align: center;
            color: #6b7280;
            font-size: 13px;
            border-radius: 0 0 8px 8px;
        }

        .back-link {
            display: inline-block;
            margin-bottom: 20px;
            padding: 10px 20px;
            background: white;
            border: 1px solid #d1d5db;
            border-radius: 6px;
            text-decoration: none;
            color: #374151;
            font-size: 14px;
            transition: all 0.2s;
        }

        .back-link:hover {
            background: #f3f4f6;
        }
    </style>
</head>
<body>
    <a href="index.html" class="back-link">← Back to Index</a>

    <div class="container">
        <div class="header">
            <h1>📖 Story Trace Report</h1>
            <div class="header-meta">
                <div class="header-meta-item">
                    <strong>Trace ID:</strong> ${session.traceId}
                </div>
                <div class="header-meta-item">
                    <strong>Path:</strong> ${session.requestPath!'-'}
                </div>
                <div class="header-meta-item">
                    <strong>Method:</strong> ${session.httpMethod!'-'}
                </div>
                <div class="header-meta-item">
                    <strong>Status:</strong>
                    <span class="badge ${(session.httpStatus >= 200 && session.httpStatus < 300)?string('badge-success', 'badge-error')}">
                        ${session.httpStatus!'-'}
                    </span>
                </div>
                <div class="header-meta-item">
                    <strong>Duration:</strong> ${session.totalDurationMs!'?'}ms
                </div>
                <div class="header-meta-item">
                    <strong>Events:</strong> ${session.eventCount}
                </div>
                <#if session.failed>
                <div class="header-meta-item">
                    <span class="badge badge-error">FAILED</span>
                </div>
                </#if>
            </div>
        </div>

        <!-- ========== 瀑布圖可視化 ========== -->
        <div class="waterfall-container">
            <div class="waterfall-header">
                <h2 class="waterfall-title">📊 Timeline Waterfall</h2>
                <div class="waterfall-legend">
                    <div class="legend-item">
                        <div class="legend-color" style="background: #3b82f6;"></div>
                        <span>HTTP</span>
                    </div>
                    <div class="legend-item">
                        <div class="legend-color" style="background: #8b5cf6;"></div>
                        <span>Chapter</span>
                    </div>
                    <div class="legend-item">
                        <div class="legend-color" style="background: #10b981;"></div>
                        <span>SQL</span>
                    </div>
                    <div class="legend-item">
                        <div class="legend-color" style="background: #06b6d4;"></div>
                        <span>Mongo</span>
                    </div>
                    <div class="legend-item">
                        <div class="legend-color" style="background: #ec4899;"></div>
                        <span>Redis</span>
                    </div>
                    <div class="legend-item">
                        <div class="legend-color" style="background: #6366f1;"></div>
                        <span>HTTP Call</span>
                    </div>
                    <div class="legend-item">
                        <div class="legend-color" style="background: #ef4444;"></div>
                        <span>Error</span>
                    </div>
                </div>
            </div>
            <svg id="waterfall-svg"></svg>
            <div id="waterfall-tooltip" class="waterfall-tooltip"></div>
        </div>

        <div class="filters">
            <button class="filter-btn active" data-filter="all">All Events</button>
            <button class="filter-btn" data-filter="sql">SQL Only</button>
            <button class="filter-btn" data-filter="mongo">Mongo Only</button>
            <button class="filter-btn" data-filter="redis">Redis Only</button>
            <button class="filter-btn" data-filter="http">HTTP Only</button>
            <button class="filter-btn" data-filter="error">Errors Only</button>
            <button class="filter-btn" data-filter="slow">Slow Events</button>
        </div>

        <div class="timeline">
            <#list session.events as event>
            <div id="event-${event?index}"
                 class="event ${event.type?lower_case?replace('_', '-')}"
                 data-type="${event.type?lower_case}"
                 data-error="${event.error?c}"
                 data-slow="${((event.durationMs!0) > 1000)?c}">

                <div class="event-header">
                    <span class="event-type type-${event.type?lower_case?replace('_', '-')}">
                        ${event.type?replace('_', ' ')}
                    </span>
                    <span class="event-title">${event.title}</span>

                    <#-- ⭐ 源码位置链接（用于 IDE 跳转） -->
                    <#if event.details?? && event.details.sourceLocation??>
                        <#assign loc = event.details.sourceLocation>
                        <#if loc.sourceFilePath?? && loc.lineNumber??>
                            <a href="idea://open?file=${loc.sourceFilePath}&line=${loc.lineNumber?c}"
                               class="source-location"
                               title="Jump to ${loc.className}.${loc.methodName}() at line ${loc.lineNumber?c}">
                                <span class="source-location-icon">📍</span>
                                <span>${loc.methodName}:${loc.lineNumber?c}</span>
                            </a>
                        </#if>
                    </#if>

                    <#if event.durationMs??>
                        <#if (event.durationMs > 1000)>
                            <span class="slow-indicator">⚠️ ${event.durationMs}ms</span>
                        <#else>
                            <span style="color: #9ca3af;">${event.durationMs}ms</span>
                        </#if>
                    </#if>
                    <#if event.error>
                        <span class="badge badge-error">ERROR</span>
                    </#if>
                </div>

                <div class="event-summary">${event.summary}</div>

                <#if event.data?has_content>
                <div class="event-data">
                    <#list event.data?keys as key>
                    <div class="event-data-item">
                        <span class="event-data-key">${key}:</span>
                        <#if !event.data[key]??>
                            <em>null</em>
                        <#else>
                            ${event.data[key]?string}
                        </#if>
                    </div>
                    </#list>
                </div>
                </#if>

                <#if event.details?has_content>
                <details>
                    <summary>📋 Details</summary>
                    <div class="details-content">
                        <#list event.details?keys as key>
                        <div><strong>${key}:</strong>
                            <#if !event.details[key]??>
                                <em>null</em>
                            <#elseif key == "sourceLocation">
                                <#-- ⭐ 特殊处理 sourceLocation，显示更友好 -->
                                <#assign loc = event.details[key]>
                                <div style="margin-left: 20px;">
                                    <div>className: ${loc.className!'-'}</div>
                                    <div>methodName: ${loc.methodName!'-'}</div>
                                    <div>sourceFile: ${loc.sourceFile!'-'}</div>
                                    <#if loc.lineNumber??>
                                        <div>lineNumber: <strong style="color: #059669;">${loc.lineNumber?c}</strong></div>
                                    </#if>
                                    <#if loc.sourceFilePath??>
                                        <div>sourceFilePath: ${loc.sourceFilePath}</div>
                                    </#if>
                                </div>
                            <#else>
                                ${event.details[key]?string}
                            </#if>
                        </div>
                        </#list>
                    </div>
                </details>
                </#if>
            </div>
            </#list>
        </div>

        <div class="footer">
            Generated by Story Trace at ${displayFormatter.format(generatedAt)}
        </div>
    </div>

    <script>
        // ========== 瀑布圖數據 ==========
        const timelineEvents = ${objectMapper.writeValueAsString(timelineEvents)};
        const totalDurationMs = ${(session.totalDurationMs!0)?c};

        // ========== 瀑布圖渲染 ==========
        (function renderWaterfall() {
            const svg = document.getElementById('waterfall-svg');
            const tooltip = document.getElementById('waterfall-tooltip');

            // 配置
            const config = {
                width: svg.clientWidth || 1200,
                rowHeight: 32,
                rowGap: 4,
                leftMargin: 250,
                rightMargin: 100,
                topMargin: 40,
                bottomMargin: 20,
                minBarWidth: 2
            };

            // 計算總高度
            const totalHeight = config.topMargin +
                              (timelineEvents.length * (config.rowHeight + config.rowGap)) +
                              config.bottomMargin;

            svg.setAttribute('height', totalHeight);
            svg.setAttribute('width', config.width);

            // 時間軸寬度
            const timelineWidth = config.width - config.leftMargin - config.rightMargin;
            const maxTime = Math.max(totalDurationMs, 1); // 避免除以 0

            // 時間轉像素
            function timeToX(timeMs) {
                return config.leftMargin + (timeMs / maxTime) * timelineWidth;
            }

            // 事件類型顏色
            const eventColors = {
                'HTTP_IN': '#3b82f6',
                'HTTP_OUT': '#3b82f6',
                'CHAPTER': '#8b5cf6',
                'SQL_QUERY': '#10b981',
                'SQL_UPDATE': '#f59e0b',
                'MONGO_QUERY': '#06b6d4',
                'MONGO_UPDATE': '#f97316',
                'REDIS_QUERY': '#ec4899',
                'REDIS_UPDATE': '#f43f5e',
                'HTTP_CALL': '#6366f1',
                'ERROR': '#ef4444'
            };

            // 繪製時間軸刻度
            const axisGroup = document.createElementNS('http://www.w3.org/2000/svg', 'g');
            axisGroup.setAttribute('class', 'axis');

            // 頂部時間軸線
            const axisLine = document.createElementNS('http://www.w3.org/2000/svg', 'line');
            axisLine.setAttribute('x1', config.leftMargin);
            axisLine.setAttribute('y1', config.topMargin - 10);
            axisLine.setAttribute('x2', config.leftMargin + timelineWidth);
            axisLine.setAttribute('y2', config.topMargin - 10);
            axisLine.setAttribute('stroke', '#9ca3af');
            axisLine.setAttribute('stroke-width', '1');
            axisGroup.appendChild(axisLine);

            // 時間刻度
            const tickCount = 10;
            for (let i = 0; i <= tickCount; i++) {
                const timeMs = (maxTime / tickCount) * i;
                const x = timeToX(timeMs);

                // 刻度線
                const tick = document.createElementNS('http://www.w3.org/2000/svg', 'line');
                tick.setAttribute('x1', x);
                tick.setAttribute('y1', config.topMargin - 10);
                tick.setAttribute('x2', x);
                tick.setAttribute('y2', config.topMargin - 5);
                tick.setAttribute('stroke', '#9ca3af');
                tick.setAttribute('stroke-width', '1');
                axisGroup.appendChild(tick);

                // 刻度標籤
                const label = document.createElementNS('http://www.w3.org/2000/svg', 'text');
                label.setAttribute('x', x);
                label.setAttribute('y', config.topMargin - 15);
                label.setAttribute('text-anchor', 'middle');
                label.setAttribute('font-size', '11');
                label.setAttribute('fill', '#6b7280');
                label.textContent = Math.round(timeMs) + 'ms';
                axisGroup.appendChild(label);
            }

            svg.appendChild(axisGroup);

            // 繪製每個事件
            timelineEvents.forEach((event, index) => {
                const y = config.topMargin + index * (config.rowHeight + config.rowGap);
                const x = timeToX(event.startTimeMs);
                const width = Math.max(
                    (event.durationMs / maxTime) * timelineWidth,
                    config.minBarWidth
                );

                const eventGroup = document.createElementNS('http://www.w3.org/2000/svg', 'g');
                eventGroup.setAttribute('class', 'waterfall-event' + (event.error ? ' error' : ''));

                // 縮進（根據層級）
                const indent = event.level * 15;

                // 事件標籤（左側）
                const labelBg = document.createElementNS('http://www.w3.org/2000/svg', 'rect');
                labelBg.setAttribute('x', indent);
                labelBg.setAttribute('y', y);
                labelBg.setAttribute('width', config.leftMargin - indent - 10);
                labelBg.setAttribute('height', config.rowHeight);
                labelBg.setAttribute('fill', 'transparent');
                eventGroup.appendChild(labelBg);

                const label = document.createElementNS('http://www.w3.org/2000/svg', 'text');
                label.setAttribute('x', indent + 5);
                label.setAttribute('y', y + config.rowHeight / 2 + 4);
                label.setAttribute('font-size', '12');
                label.setAttribute('fill', '#374151');
                label.textContent = event.title.length > 30
                    ? event.title.substring(0, 30) + '...'
                    : event.title;
                eventGroup.appendChild(label);

                // 事件條
                const color = event.error ? eventColors['ERROR'] : (eventColors[event.type] || '#9ca3af');
                const rect = document.createElementNS('http://www.w3.org/2000/svg', 'rect');
                rect.setAttribute('x', x);
                rect.setAttribute('y', y);
                rect.setAttribute('width', width);
                rect.setAttribute('height', config.rowHeight);
                rect.setAttribute('fill', color);
                rect.setAttribute('rx', '3');
                eventGroup.appendChild(rect);

                // 持續時間標籤（條上）
                if (width > 40 && event.durationMs > 0) {
                    const durationText = document.createElementNS('http://www.w3.org/2000/svg', 'text');
                    durationText.setAttribute('x', x + width / 2);
                    durationText.setAttribute('y', y + config.rowHeight / 2 + 4);
                    durationText.setAttribute('text-anchor', 'middle');
                    durationText.setAttribute('font-size', '11');
                    durationText.setAttribute('fill', 'white');
                    durationText.setAttribute('font-weight', '600');
                    durationText.textContent = event.durationMs + 'ms';
                    eventGroup.appendChild(durationText);
                }

                // 交互：Tooltip
                eventGroup.addEventListener('mouseenter', (e) => {
                    let tooltipHtml = '<div><strong>' + event.title + '</strong></div>' +
                        '<div style="margin-top: 5px; color: #d1d5db;">' +
                        '<div>Type: ' + event.type + '</div>' +
                        '<div>Start: ' + event.startTimeMs + 'ms</div>' +
                        '<div>Duration: ' + event.durationMs + 'ms</div>' +
                        '<div>Level: ' + event.level + '</div>';

                    tooltipHtml += '<div style="margin-top: 8px; padding-top: 8px; border-top: 1px solid #4b5563;">';
                    tooltipHtml += '<div>🖱️ Click: Jump to event details</div>';
                    if (event.sourceFilePath) {
                        tooltipHtml += '<div>📍 Ctrl+Click: Jump to IDE</div>';
                    }
                    tooltipHtml += '</div>';

                    tooltipHtml += '</div>';

                    tooltip.innerHTML = tooltipHtml;
                    tooltip.classList.add('show');
                    tooltip.style.left = (e.pageX + 15) + 'px';
                    tooltip.style.top = (e.pageY - 15) + 'px';
                });

                eventGroup.addEventListener('mousemove', (e) => {
                    tooltip.style.left = (e.pageX + 15) + 'px';
                    tooltip.style.top = (e.pageY - 15) + 'px';
                });

                eventGroup.addEventListener('mouseleave', () => {
                    tooltip.classList.remove('show');
                });

                // 交互：點擊跳轉到詳細事件
                eventGroup.style.cursor = 'pointer';
                eventGroup.addEventListener('click', (e) => {
                    // 如果按住 Ctrl/Cmd 並且有源碼位置，跳轉到 IDE
                    if ((e.ctrlKey || e.metaKey) && event.sourceFilePath && event.lineNumber) {
                        const ideUrl = 'idea://open?file=' + event.sourceFilePath + '&line=' + event.lineNumber;
                        window.location.href = ideUrl;
                        return;
                    }

                    // 否則跳轉到詳細事件
                    const targetEvent = document.getElementById('event-' + event.index);
                    if (targetEvent) {
                        // 移除之前的高亮
                        document.querySelectorAll('.event.highlight').forEach(el => {
                            el.classList.remove('highlight');
                        });

                        // 滾動到目標事件
                        targetEvent.scrollIntoView({
                            behavior: 'smooth',
                            block: 'center'
                        });

                        // 添加高亮效果
                        targetEvent.classList.add('highlight');

                        // 3秒後移除高亮
                        setTimeout(() => {
                            targetEvent.classList.remove('highlight');
                        }, 3000);
                    }
                });

                svg.appendChild(eventGroup);
            });
        })();

        // ========== 過濾器功能 ==========
        const filterBtns = document.querySelectorAll('.filter-btn');
        const events = document.querySelectorAll('.event');

        filterBtns.forEach(btn => {
            btn.addEventListener('click', () => {
                const filter = btn.dataset.filter;

                filterBtns.forEach(b => b.classList.remove('active'));
                btn.classList.add('active');

                events.forEach(event => {
                    const type = event.dataset.type;
                    const isError = event.dataset.error === 'true';
                    const isSlow = event.dataset.slow === 'true';

                    let show = false;

                    if (filter === 'all') {
                        show = true;
                    } else if (filter === 'sql') {
                        show = type.includes('sql');
                    } else if (filter === 'mongo') {
                        show = type.includes('mongo');
                    } else if (filter === 'redis') {
                        show = type.includes('redis');
                    } else if (filter === 'http') {
                        show = type.includes('http');
                    } else if (filter === 'error') {
                        show = isError;
                    } else if (filter === 'slow') {
                        show = isSlow;
                    }

                    event.style.display = show ? 'block' : 'none';
                });
            });
        });
    </script>
</body>
</html>
