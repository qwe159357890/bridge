# 新闻聚合（纯文字）集成定档

> 需求：Bridge 工具页内置一个「新闻」功能，聚合订阅新闻源，每天/随时打开看当天要闻，能读即可。
> 本文是**定档文档（SSOT）**，回答：①需求定位与演进（为何是纯文字版）；②数据源清单（12 源）；③解析口径；④架构与代码结构；⑤UI 交互；⑥版本脉络；⑦坑与边界。
> 定档日期：2026-12-04，版本区间 **v0.3.026 → v0.3.029**。

---

## 〇、结论速览

| 问题 | 结论 |
|---|---|
| 功能形态 | 工具页宫格「📰 新闻」→ 原生 Compose 全屏页（非 WebView、非独立服务） |
| 技术路线 | **纯客户端直连公开接口**，无服务端改动、无音频、无 AI、无 API Key |
| 数据源 | **12 个**：热榜 6（百度/头条/微博/B站/掘金/HN）+ 资讯 6（知乎日报/IT之家/少数派/Solidot/人民网/中新网） |
| 借鉴来源 | wxhelper PC 端 `gui/widgets/新闻聚合`（PyQt5 工具），**借鉴「数据源清单 + 解析口径」，不照搬 UI** |
| 刷新方式 | 手动刷新 + 首次进入自动抓取 + 切换未缓存源自动补抓（不做定时任务） |
| 内容展示 | 聚合榜单（12 源交错合并去重）+ 单源视图；点击**内嵌 WebView**打开原文（可一键切系统浏览器） |
| 边栏 | 左侧源边栏（聚合榜单 + 分类分组），可折叠/展开，**状态持久化**，宽度**按内容自适应** |
| 当前状态 | 已定档，版本 v0.3.029 |

---

## 一、需求定位与演进

### 1.1 原始诉求

用户最初要「每天阅读新闻 + 最好能听」。经过调研（含音频源实测）发现：

- 大陆简体的「每日音频」新闻源几乎全在喜马拉雅/小宇宙等**防盗链平台**，客户端无法直连播放；
- 能直连播放的海外源多为台湾繁体，且需服务端代理（绕过喜马拉雅 IPv6 出口 403 等）。

曾按「服务端代理抓音频」落地了一版（v0.3.025），用户**真机体验后否定**，要求**完全回退**。

### 1.2 定档形态（用户拍板）

用户转而指定：**借鉴 wxhelper PC 端「新闻聚合」工具，做纯文字版**——只聚合阅读，不要音频。

最终定档边界（与音频版的关键差异）：

| 维度 | 音频版（v0.3.025，已废弃） | 纯文字版（v0.3.026+，定档） |
|---|---|---|
| 内容 | 文字 RSS + 音频播客 | 热榜 + 资讯 RSS，纯文字 |
| 音频 | Media3 + 服务端代理 | **无** |
| 服务端 | 新增 news_store/news 代理端点 | **零服务端改动** |
| 依赖 | 需部署服务端代码 + 重启 supervisor | 客户端单包，check_update 即可发 |

---

## 二、数据源清单（12 源，2026-12 实测可用）

> 全部为公开免费接口，无需 API Key，客户端 OkHttp 直连。实测状态：热榜 5 + RSS 5 全 200，微博 200；知乎/抖音热榜 429 限流（未纳入）。

### 2.1 热榜（hot，直连官方 JSON）

| id | 名称 | kind | URL | 热度后缀 |
|---|---|---|---|---|
| baidu | 百度热搜 | json_baidu | `https://top.baidu.com/api/board?platform=wise&tab=realtime` | 热度 |
| toutiao | 头条热榜 | json_toutiao | `https://www.toutiao.com/hot-event/hot-board/?origin=toutiao_pc` | 热度 |
| weibo | 微博热搜 | api60s_hot | `https://60s.viki.moe/v2/weibo`（60s API，官方接口需签名/Cookie 无法直连） | 热度 |
| bili | B站热门 | json_bili | `https://api.bilibili.com/x/web-interface/popular?ps=30&pn=1` | 播放 |
| juejin | 掘金热门 | json_juejin | `https://api.juejin.cn/content_api/v1/content/article_rank?category_id=1&type=hot` | 热度 |
| hackernews | Hacker News | json_hn | `https://hn.algolia.com/api/v1/search?tags=front_page&hitsPerPage=30` | points |

### 2.2 资讯（news）

| id | 名称 | kind | URL |
|---|---|---|---|
| zhihu_daily | 知乎日报 | json_zhihu_daily | `https://news-at.zhihu.com/api/4/news/latest` |
| ithome | IT之家 | rss | `https://www.ithome.com/rss/` |
| sspai | 少数派 | rss | `https://sspai.com/feed` |
| solidot | Solidot | rss | `https://www.solidot.org/index.rss` |
| people | 人民网·时政 | rss | `http://www.people.com.cn/rss/politics.xml`（http 明文，依赖 App `usesCleartextTraffic=true`） |
| chinanews | 中新网·滚动 | rss | `https://www.chinanews.com.cn/rss/scroll-news.xml` |

---

## 三、解析口径（与 wxhelper PC 端 1:1 对齐）

统一输出 `NewsItem(title, url, sourceId, sourceName, hot, desc, published)`；解析后过滤「空标题 / 空链接」，补全来源信息。

### 3.1 JSON 解析器（8 类 kind）

| kind | 结构路径 | 关键字段（title / url / hot / desc） |
|---|---|---|
| json_baidu | `data.cards[].content[].content[]` | `word`(兜底`query`) / `url`(兜底`rawUrl`) / `hotScore` / `desc`(兜底`content`) |
| json_toutiao | `data.data[]` | `Title` / `Url`(兜底`url`) / `HotValue`(兜底`hotValue`) / `LabelDesc`(兜底`labelDesc`) |
| json_bili | `data.data.list[]` | `title` / `short_link_v2`(兜底拼 `bilibili.com/video/{bvid}`) / `stat.view` / `desc`；`published`=「UP：{owner.name}」 |
| json_juejin | `data.data[]` | `content.title` / 拼 `juejin.cn/post/{content_id}` / `content_counter.hot_rank`(兜底`view`/`digg`) |
| json_hn | `hits[]` | `title` / `url`(兜底 `news.ycombinator.com/item?id={objectID}`) / `points` / `num_comments` |
| json_zhihu_daily | `stories[]` | `title` / `url` / `hint`(作 desc) |
| api60s_hot | `code==200` 后 `data[]` | `title`(兜底`word`) / `link`(兜底`url`/`mobile_url`) / `hot_value`(兜底`hot`/`num`) / `detail`(兜底`desc`) |

热度统一经 `formatHot` 格式化为中文单位（≥1e8 亿 / ≥1e4 万 / 否则原数），非空时追加源 `hotLabel` 后缀。

### 3.2 RSS / Atom 解析（XmlPullParser）

- 同时支持 **RSS 2.0**（`<item>`）与 **Atom**（`<entry>`，命名空间 `http://www.w3.org/2005/Atom`）。
- 字段映射：title / link（Atom 取 `<link href rel=alternate>`）/ description/summary/content（desc）/ pubDate（Atom 为 published/updated，兜底 updated）。
- 发布时间 `formatPubDate`：RFC822 → `MM-dd HH:mm`，否则 ISO8601 正则截取 `MM-dd HH:mm`，仍失败则截断原串 30 字。
- **编码检测**：读 XML 头 200 字节的 `encoding="..."`，`gb2312/gbk/gb18030` → GB18030，否则 UTF-8。

---

## 四、架构

```
工具页「📰 新闻」宫格 → NewsUiState.showPage=true → MainScreen 覆盖层挂 NewsPage
        │
        └─ NewsFetcher（独立 OkHttpClient，PC UA，Dispatchers.IO 协程并发）
              ├─ json_baidu / json_toutiao / json_bili / json_juejin / json_hn / json_zhihu_daily / api60s_hot
              └─ rss（RSS2.0 + Atom）
```

- **客户端直连**：抓取不经 center-server，独立 `OkHttpClient`（connect 12s / read 15s / call 20s，`retryOnConnectionFailure`）。
- **协程并发**：`fetchAll` 对每个源 `async(Dispatchers.IO)` 独立 try/catch，`awaitAll` 聚合；**单源失败只标红叉，不影响其他源**。
- **无持久化缓存**：新闻本身不落盘（纯实时抓取），仅边栏折叠状态经 `NewsPrefs`（SharedPreferences）持久化。

---

## 五、代码结构（`app/src/main/java/my/bridge/com/news/`，5 文件）

| 文件 | 职责 |
|---|---|
| `NewsSource.kt` | `NewsSource`/`NewsItem` 数据模型 + `NEWS_SOURCES` 12 源注册表 + `NEWS_CATEGORYS` 分类 + 工具函数（`stripHtml`/`truncate`/`formatHot`/`normalizeTitle`/`hotValue`） |
| `NewsFetcher.kt` | 独立 OkHttpClient（PC UA）+ `fetchAll` 协程并发 + 8 类 JSON 解析 + RSS/Atom 解析 + 编码检测 + `formatPubDate` |
| `NewsPage.kt` | `NewsUiState` 单例 + 全屏页（顶部栏 + `SourceSidebar` 左侧边栏 + 列表 + 加载/空/错误态 + 状态栏） |
| `NewsReader.kt` | 内嵌 WebView 阅读页（顶部栏返回/标题/刷新/「浏览器」兜底 + 返回键后退栈优先 + 销毁释放） |
| `NewsPrefs.kt` | SharedPreferences（`news_aggregate`）记忆边栏折叠/展开状态 |

入口接线（非 news 包）：`ui/ToolsPage.kt` 宫格第三位「📰 新闻」+ `ui/MainScreen.kt` 覆盖层 `if (NewsUiState.showPage) NewsPage()`。

---

## 六、UI 交互

### 6.1 页面结构

- **顶部栏**：☰（边栏折叠/展开）/ 返回 / 标题「新闻」/ 去重开关（仅聚合视图）/ 刷新。
- **左侧边栏**（`SourceSidebar`）：
  - 🔥 聚合榜单（虚拟视图 `__aggregate__`）+ 分类分组 `── 热榜 ──` / `── 资讯 ──` + 源列表；
  - 选中源高亮（浅蓝背景 + 蓝字加粗），失败源红字 `✕` 标注；
  - **宽度自适应**：`width(IntrinsicSize.Max)` + `widthIn(max = 176.dp)`，精确贴合最宽源名（约 116dp），不再固定 200dp 挤压窄屏；
  - **折叠/展开状态持久化**：`NewsPrefs`，下次进入恢复。
- **内容区**：排名徽章（前三红/橙/黄）+ 标题（2 行省略）+ 来源·时间·热度；点击 → 内嵌 WebView 打开原文。

### 6.2 聚合榜单

`currentItems`：各源取前 `max(1, 50 / 源数)` 条交错合并（rank 轮转）；去重开时 `dedupItems` 按归一化标题（去标点空白、转小写）去重，**同题保留热度更高者**。

### 6.3 内嵌阅读（NewsReader）

- WebView 配置：JS + DOM storage + `loadWithOverviewMode` + `useWideViewPort` + 内置缩放（复用家谱页范式）。
- 返回键：WebView 有后退栈则 `goBack`，否则关闭详情回列表。
- 右上角「浏览器」兜底：个别站点（微博/百度/知乎移动页）引导跳 App 时可切系统浏览器。

### 6.4 刷新语义

- 首次进入自动抓取当前视图；切换未缓存源自动补抓；☰ 折叠/展开不触发抓取；刷新按钮手动全量重抓当前视图。
- 无定时自动刷新（定档决策：内容节奏由「随时刷新」满足，避免后台常驻任务）。

---

## 七、版本脉络

| 版本 | 内容 |
|---|---|
| v0.3.025 | ❌ 音频版（服务端代理 + Media3），真机体验后**完全回退**，未保留 |
| v0.3.026 | 纯文字版落地：12 源 + 客户端直连 + 顶部横滑源 Tab + 聚合榜单去重 + 点击跳系统浏览器 |
| v0.3.027 | 改版：顶部 Tab → 左侧可收缩边栏（☰）；点击改为**内嵌 WebView**打开原文（不再跳浏览器） |
| v0.3.028 | 边栏宽度自适应：固定 200dp → `IntrinsicSize.Max`（约 116dp，上限 176dp），修窄屏挤压 |
| v0.3.029 | 记忆边栏折叠/展开状态（`NewsPrefs`），下次进入恢复 |

---

## 八、关键坑与经验（定档沉淀）

- **借鉴跨端工具重在「数据源清单 + 解析口径」，不在照搬 UI**：PC 端 PyQt 左右分栏 → 手机左侧可收缩边栏，解析字段 1:1 对齐（字段名/热度格式化/去重归一化）。
- **第三方公开接口直连需 PC UA**：部分接口对非浏览器 UA 返回 403；独立 OkHttpClient 固定 PC Chrome UA + Accept 头。
- **RSS 编码必须用 XML 声明检测**：`gb2312/gbk/gb18030` → GB18030，否则中文乱码。
- **边栏/侧栏宽度优先自适应而非固定 dp**：固定宽度在窄屏必然挤压内容区；`IntrinsicSize.Max` 贴合最宽子项内容，必要时 `widthIn(max)` 兜底。
- **详情覆盖层优于 early-return 切换**：用覆盖层渲染详情（`reader?.let { NewsReader(...) }`），列表页 remember 状态（缓存/选中源）始终在组合中不丢；if/else early-return 切换会重建列表页状态导致缓存丢失。
- **`expandHorizontally` 是 scaleX 缩放动画**，与 `IntrinsicSize` 自适应宽度无测量冲突，可直接搭配。
- **单源失败必须隔离**：并发抓取每个源独立 try/catch + 抛带源名中文异常，失败只标红叉，绝不拖垮整页。

---

## 九、边界与已知限制

- 未纳入：知乎热榜 / 抖音热点（60s API 429 限流）、60s 简报（独立卡片视图，非列表）。
- 微博热搜走 60s API（官方接口需签名/Cookie，无法直连）。
- 无音频、无 AI 摘要、无服务端缓存（纯客户端实时抓取，不落盘新闻本体）。
- 内嵌 WebView 对个别站点（微博/百度/知乎移动页）可能引导跳 App 或展示不佳，已提供「浏览器」兜底按钮。
- 人民网 RSS 为 `http://` 明文，依赖 App `usesCleartextTraffic=true`（已配置）。

---

## 十、发布面

- 纯客户端功能，发布走 **check_update 通道**（scp APK + `update.json` 至 mbh），**零服务端改动、无需重启 supervisor**。
- 已发布至生产：v0.3.026 / 0.3.027 / 0.3.028 / 0.3.029（当前）。
