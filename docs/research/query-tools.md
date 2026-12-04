# 信息查询工具集集成定档

> 需求：借鉴 wxhelper 中心服务 nonebot 插件的查询类工具，在 Bridge 工具页落地一批「信息查询」功能——历史今天、今日金价、金价趋势、今日油价、天气预报。
> 本文是**定档文档（SSOT）**，回答：①需求定位与借鉴口径；②5 个工具的数据源清单；③解析口径；④架构与代码结构；⑤UI 交互；⑥版本脉络；⑦坑与边界。
> 定档日期：2026-12-04，版本区间 **v0.3.030 → v0.3.032**。

---

## 〇、结论速览

| 问题 | 结论 |
|---|---|
| 功能形态 | 工具页宫格 5 个入口（📅历史今天 / 💰今日金价 / 📈金价趋势 / ⛽今日油价 / 🌦️天气预报）→ 各自原生 Compose 全屏页 |
| 技术路线 | **纯客户端直连公开接口**（历史今天为本地 assets，零网络），零服务端改动 |
| 借鉴来源 | wxhelper `center-server/nonebot/plugins` 的 `query/`（weather/gold/gold_trend/oil）+ `history_today/`，**借鉴「数据源 + 解析口径 + 参数语义」，不照搬 matplotlib 出图与 nonebot 消息机制** |
| 数据源 | 5 个工具 6 类接口（jijinhao 实时、东方财富日 K、百度油价、和风天气、本地历史 JSON），**仅天气需 API Key，其余全免 key** |
| 图表 | 共享 `QueryChart.kt`（Canvas 自绘折线/阶梯线），**涨红跌绿**（中国惯例），支持点选看数值 + 双指缩放 + 拖动平移 + 双击复位 |
| 持久化 | `QueryPrefs.kt`（SharedPreferences）记忆油价/天气默认城市 |
| 当前状态 | 已定档，版本 v0.3.032，真机验证通过 |

---

## 一、需求定位与借鉴口径

### 1.1 原始诉求

用户提出「借鉴 nonebot 插件，把历史今天、今日油价、今日金价、天气预报等查询工具集成到咱们工具中」，并明确「同时开工 5 个可集成的，做完统一打包（打包耗时代价大）」。

### 1.2 插件清单与取舍

`nonebot/plugins` 下 11 个插件分三类：

| 分类 | 插件 | 是否可集成 |
|---|---|---|
| 信息查询类 | `query/`（weather·gold·gold_trend·oil）+ `history_today/` | ✅ **5 个全部可集成**（数据源公开、可移植性高） |
| 消息/交互类 | `ai` / `echo` / `help` / `reminder` / `text2img` / `test_demo` | ❌ 绑定 nonebot 消息机制，与 Bridge 工具形态无关 |
| 基础设施类 | `self_msg_filter` / `execute/hosts` | ❌ nonebot 内部支撑，无移植价值 |

其中 `query/server.py`（服务器状态）依赖 nonebot OneBot 适配器 action，**不可移植**，弃。

### 1.3 借鉴口径（与「新闻聚合」一致）

**借鉴「数据源清单 + 解析口径 + 参数语义」，不照搬实现**：

- nonebot 用 **matplotlib 生成 PNG 图片** → Android 端无等价物，改用 **Compose `Canvas` 自绘**（`QueryChart.kt`），复用项目已有 Canvas 经验（`SpeedDash.kt`），零第三方图表库。
- nonebot 金价趋势 `parseTrendArg`（天数/单日/区间三模式参数）**语义 1:1 对齐**，客户端用 chips + 输入框实现同语义。
- nonebot 油价 `_build_payload`（百度请求体 schema）与 `_normalize_location`（行政区后缀补齐）**逐字对齐**，含「body 为 JSON 字符串但 Content-Type 标 form-urlencoded」的 hack。
- 涨跌配色：nonebot 用 emoji 📈📉 不涉及颜色，客户端按**中国惯例涨红跌绿**新定。

---

## 二、数据源清单（5 工具 · 6 接口）

> 除「历史今天」（本地 assets）与「天气」（需 key）外，其余均为公开免费接口、无需 API Key、客户端 OkHttp 直连（带 referer/UA 防拒）。

### 2.1 历史今天（本地 JSON，零网络）

| 项 | 值 |
|---|---|
| 数据文件 | `app/src/main/assets/history_in_today.json`（4.26MB，从 wxhelper `nonebot/data/json/` 拷贝） |
| 来源 | 中文维基百科（CC BY-SA 4.0） |
| 覆盖 | 366 个日期（含 2-29），每日期三字段 `events`/`births`/`deaths` |
| 网络 | **无**（懒加载 + 常驻内存缓存，`HistoryData.load` 双检锁） |

### 2.2 今日金价（jijinhao 实时 + 东方财富日 K）

| 项 | 值 |
|---|---|
| 实时行情 | `https://api.jijinhao.com/quoteCenter/realTime.htm?codes=JO_71,JO_9753`（返回 JS 变量 `quote_json`，须正则提取） |
| 历史日 K | `https://push2his.eastmoney.com/api/qt/stock/kline/get?secid=...&klt=101&fqt=0&lmt=N&end=20500101`（`klines` 逗号分隔 11 字段） |
| 品种 | `118.au9999` 实物金 Au9999 / `118.autd` TD合约 Au(T+D)（上海金交所，元/克） |
| 鉴权 | 免 key，带 `referer: https://quote.cngold.org/` |

### 2.3 金价趋势（复用 2.2 东方财富日 K）

| 项 | 值 |
|---|---|
| 数据源 | 同 2.2 东方财富 `push2his`，支持 `lmt=N`（天数）/ `beg=&end=`（区间 YYYYMMDD） |
| 模式 | 天数（最近 N 交易日）/ 单日（取当日）/ 区间（起止日期）三模式 |

### 2.4 今日油价（百度公开接口）

| 项 | 值 |
|---|---|
| 接口 | `https://faster.pae.baidu.com/weaver/async/plot_by_filters`（POST） |
| 请求体 | body 为 JSON 字符串，但 `Content-Type` 标 `application/x-www-form-urlencoded`（对齐 nonebot hack） |
| 油品 | 92 号汽油 / 95 号汽油 / 0 号柴油（**百度不支持 98 号**） |
| 响应 | `data.chartData.dataset.source` 二维数组 → 调价记录（约 14 天一个周期） |
| 鉴权 | 免 key，带 `Origin/Referer: https://www.baidu.com/` |

### 2.5 天气预报（和风天气，唯一需 key）

| 项 | 值 |
|---|---|
| 服务 | Geo API（`geoapi.qweather.com/v2/city/lookup`）+ 天气 API（`devapi.qweather.com/v7/...`） |
| 端点 | `now`（实时）/ `air/now`（空气质量）/ `weather/{3,7,10,15,30}d`（每日）/ `weather/24h`（逐小时） |
| Key | `63493cf6e5bc4b92802c707954804f33`（免费订阅，**硬编码客户端常量**，见 §九风险） |
| 天数档位 | **只有 3/7/10/15/30 五档**，10/15/30 为付费档位，免费订阅仅 3/7（见 §三 降级逻辑） |

---

## 三、解析口径

### 3.1 历史今天

`history_in_today.json` 顶层 `{"MM-DD": {"events":[...], "births":[...], "deaths":[...]}}`。`HistoryData.load` 双检锁懒加载解析为 `Map<String, DayData>`，`JSONArray` 转 `List<String>` 缺失返回空列表。

### 3.2 金价实时（jijinhao）

响应是 JS 代码而非纯 JSON，用正则 `quote_json\s*=\s*(\{.*\})`（DOT_MATCHES_ALL）提取 JSON 后 `JSONObject` 解析。字段映射：

| 字段 | 含义 |
|---|---|
| `q63` | 现价 |
| `q1` / `q2` / `q3` / `q4` | 开 / 昨收 / 高 / 低 |
| `q70` / `q80` | 涨跌额 / 涨跌幅 |
| `unit` / `digits` / `time` | 单位（元/克）/ 小数位 / 时间戳 |

### 3.3 金价日 K（东方财富）

`data.klines[]` 每项为逗号分隔 11 字段，取 `[0]日期(YYYY-MM-DD→YYYY/MM/DD) [1]开 [2]收 [3]高 [4]低 [8]涨跌幅 [9]涨跌额`。

### 3.4 油价（百度）

- 请求体 `buildPayload`：固定 `schema` 字段描述 + `filter_args.oil_category / display_location` + `order_args`，其中城市/油品以 `"${location}..."` / `"${category}..."` 插值（**`$变量` 后接中文必须 `${}` 包裹**，否则 Kotlin 误判整段标识符）。
- 地区名 `normalizeLocation`：直辖市补「市」、省份补「省」、自治区补「自治区」，否则兜底补「市」。
- 响应 `source` 二维数组：`[0]` 日期串、`[1]` 价格；日期串含 `-` 的为当前周期（`2026.06.19-07.03` 取 `-` 前段标记 isCurrent），否则为历史调价日。

### 3.5 天气（和风）

- 所有响应 `code != "200"` 判失败返回 null/空。
- 每日预报 `fetchDaily(days)`：任意 1-30 天先 `coerceIn(1,30)` → 映射到「不小于它的最近档位」（≤3→3、≤7→7、≤10→10、≤15→15、否则→30）→ 拉取后 `take(目标天数)` 截断。
- **降级**：付费档位（10/15/30）请求返回空且 `step>7` 时，自动降级到 7 天重拉，`DailyResult` 携带 `actualDays` 供 UI 提示「免费订阅最多 7 天，10/15/30 需付费」。

---

## 四、架构

```
工具页 5 宫格 → XxxUiState.showPage=true → MainScreen 覆盖层挂 XxxPage
        │
        ├─ HistoryPage ── HistoryData（本地 assets 懒加载，零网络）
        ├─ GoldPage ───── GoldApi ──┬─ jijinhao 实时（正则提取 quote_json）
        │                           └─ 东方财富日 K（klines）
        ├─ GoldTrendPage ─ GoldApi（同上，天数/单日/区间三模式）
        ├─ OilPage ─────── OilApi（百度 POST，body JSON 字符串 + form-urlencoded 头）
        └─ WeatherPage ─── WeatherApi（和风 Geo/now/daily/hourly/air）
        └─ 三图表共用 QueryChart.TrendChart（Canvas 自绘，涨红跌绿 + 点选 + 缩放）
```

- **客户端直连**：抓取不经 center-server，各 API 对象独立 `OkHttpClient`（connect 12s / read 15~20s / call 20~30s，`retryOnConnectionFailure`），金价/油价带 referer 防拒。
- **图表共享**：金价/油价/金价趋势三页共用 `TrendChart`，中文标注用 `drawIntoCanvas + nativeCanvas.drawText`（系统 Paint，免字体坑）。
- **无第三方图表库**：折线/阶梯线/坐标轴/高亮全 Canvas 手绘，对齐项目 `SpeedDash.kt` 范式。

---

## 五、代码结构（`app/src/main/java/my/bridge/com/query/`，11 文件）

| 文件 | 职责 |
|---|---|
| `QueryChart.kt` | 共享 Canvas 折线/阶梯线图 `TrendChart`：多序列 + 阶梯线(stepLine) + 涨红跌绿 + X 轴标签去年份 + **点选看数值（竖线+白心高亮 + 顶部信息条）** + **双指缩放(1~20x)/拖动平移/双击复位** + Y 轴随可视窗口重算 |
| `HistoryData.kt` | 读 assets `history_in_today.json`，双检锁懒加载 + 常驻缓存 |
| `HistoryPage.kt` | 日期前后切换（Calendar 固定 2000 闰年避 2-29）+ 事件/出生/逝世 Tab + 编号列表，**`key(category)` 切换复位滚动** |
| `GoldApi.kt` | 数据模型 + `GOLD_CODES` 2 品种 + jijinhao 实时（正则提取）+ 东方财富日 K（天数/区间） |
| `GoldPage.kt` | 实时价卡片（双品种）+ 近 10 日折线 |
| `GoldTrendPage.kt` | 复用 GoldApi，天数/单日/区间三模式 + 折线 |
| `OilApi.kt` | `OIL_CODES` 3 油品 + `normalizeLocation` + `buildPayload`（schema 固定）+ `parseResponse` |
| `OilPage.kt` | 城市输入 + 文本报告 + 阶梯线（stepLine=true） |
| `WeatherApi.kt` | 和风 Geo/now/daily/hourly/air + `fetchDaily`（1-30 天映射 + 付费降级） |
| `WeatherPage.kt` | 实时卡片 + 实时/小时/3/7/10/15/30 天视图 chips + 自定义 1-30 天输入 + 降级提示 |
| `QueryPrefs.kt` | SharedPreferences（`query_tools`）记忆油价/天气默认城市 |

入口接线（非 query 包）：`ui/ToolsPage.kt` 宫格加 5 入口 + `ui/MainScreen.kt` 覆盖层挂 5 页面 + `app/build.gradle.kts` 版本号。

---

## 六、UI 交互

### 6.1 通用结构

5 个页面均为「顶部栏（返回/标题）+ 内容区」原生 Compose 全屏页，经 `MainScreen` 覆盖层渲染（对齐新闻聚合范式）。

### 6.2 历史今天

- 日期区：左右箭头前后切换（Calendar 固定 2000 闰年，避免 2-29 越界）；默认今天。
- 分类 Tab：事件 / 出生 / 逝世；**切换 Tab 自动回到列表顶部**（`key(category)` 强制重建）。
- 列表：编号 + 条目文本（条目本身为一段完整描述）。

### 6.3 今日金价 / 金价趋势

- 金价页：实时价卡片（实物金 Au9999 / TD Au(T+D) 双品种，现价 + 涨跌额/涨跌幅，涨红跌绿）+ 近 10 日折线。
- 趋势页：chips 切换「天数/单日/区间」，天数默认 10、单日显示当日 OHLC 报告、区间输入起止日期。
- 图表交互（两页共用 `TrendChart`）：**点选节点**顶部信息条显示「日期 + 各序列数值」+ 竖参考线 + 白心高亮点；**双指捏合**横向缩放（1~20x）；**单指拖动**平移；**双击**复位。未选中时信息条提示「点选看数值 · 双指缩放 · 双击复位」。

### 6.4 今日油价

- 城市输入框（记忆上次城市，`QueryPrefs`）+ 查询。
- 文本报告 + 92/95/0 三油品阶梯线（调价记录 stepLine，约 14 天一个周期）。

### 6.5 天气预报

- 城市输入框（记忆上次城市）+ 实时卡片（温度/体感/天气/湿度/风向风力/空气质量 AQI）。
- 视图 chips（LazyRow）：实时 / 小时 / 3 天 / 7 天 / 10 天 / 15 天 / 30 天。
- 每日视图下「自定义 1-30 天」输入框：映射到最近档位请求后截断；点 10/15/30 天时免费订阅失败自动降级 7 天并红字提示。

---

## 七、版本脉络

| 版本 | 内容 |
|---|---|
| v0.3.030 | 5 工具一次性落地（11 文件 + assets 4.26MB + 入口接线），统一打包 |
| v0.3.031 | ① 历史今天 Tab 切换滚动复位（`key(category)`）② 走势图点选看数值 ③ 天气多天预报（10/15/30 预设 + 自定义 1-30 天 + 付费降级） |
| v0.3.032 | ① 修天气自定义输入框 placeholder 底部遮挡（去 `height(48.dp)`）② 走势图手势缩放（双指捏合/拖动平移/双击复位） |

---

## 八、关键坑与经验（定档沉淀）

- **`$变量` 后紧跟中文会整段被当标识符**：`"$location最新油价"` 编译报错，必须 `"${location}..."`。凡 `$变量` 后接中文/字母数字/下划线一律用 `${}` 包裹。
- **多序列图表不逐点标注，选点选**：金价 2 线、油价 3 线在每个节点都标数字会严重重叠不可读；点选（竖线 + 顶部信息条显示该日期所有序列值）既清晰又不挤。
- **点选与缩放两个 `pointerInput` 叠加互不干扰**：`detectTapGestures`（单指点选）+ `detectTransformGestures`（双指缩放/单指平移/双击复位）分开挂，手势不冲突。
- **缩放后 Y 轴范围必须随可视窗口重算**：否则放大后曲线被压扁；X 轴刻度/点选坐标反算都要带 scale/offset 映射，超出窗口由 Canvas 自动裁剪。
- **LazyColumn 复用导致切 Tab 滚动位置残留**：切换分类要复位滚动，用 `key(category)` 强制重建列表，而非手动 scrollTo。
- **Material3 `OutlinedTextField` 别显式 `height(48.dp)`**：默认内容区按 56dp 设计，48dp 会把 12sp placeholder 底部裁进下边框；去掉高度限制即可完整显示。
- **数据源直连需带 referer/UA 防拒**：jijinhao 带 `referer: quote.cngold.org`、百度油价带 `Origin/Referer: baidu.com`、东方财富是公开 K 线接口，均免 key。
- **Kotlin `List<Double>` 与 `List<String>` 不可混**：`listOf(name, symbol, kl.open...)` 混 String/Double 会推断成 `Comparable<*> & Serializable`，赋给 `List<List<String>>` 报类型不匹配；数值一律 `"%.2f".format()` 转 String 再入表。

---

## 九、边界与已知限制

- **天气 API Key 硬编码客户端**：`WeatherApi.API_KEY` 常量，反编译可扒出。当前为个人项目/单机使用可接受；如需防泄露，改 center-server 加 `/weather` 转发接口（key 留服务端 config），客户端拉取。
- **和风免费订阅仅 3/7 天**：10/15/30 天为付费档位，客户端已做「自动降级 7 天 + 红字提示」，非免费能力不可解锁。
- **百度油价不支持 98 号汽油**（接口仅 92/95/0 三油品）；调价记录约 14 天一个周期，非每日更新。
- **历史今天数据静态打包**（4.26MB 进 APK）：更新需重新发版换 assets，无在线更新渠道。
- **金价实时为国内行情**（上海金交所），非国际伦敦金；若需国际金价需换数据源。
- **图表为 Canvas 自绘**：无 tooltip 悬浮层、无图例点击筛选，多序列靠顶部信息条承载数值。

---

## 十、发布面

- 纯客户端功能（历史今天为本地 assets），发布走 **check_update 通道**（scp APK + `update.json` 至 mbh），**零服务端改动、无需重启 supervisor**。
- 已发布至生产：v0.3.030 / 0.3.031 / 0.3.032（当前，真机验证通过）。
