# 家谱（familytree）集成调研

> 需求：把 `F:\pythonWork\familytree` 家谱项目集成进 Bridge 客户端，作为族谱的「第四个端」。
> 本文回答：①家谱项目现状（三端结构 / 数据规模 / 部署）；②后端接口契约；③集成方案与落地实现；④坑与边界。
> 集成/落地日期：2026-12-04，版本 **v0.3.020**。

---

## 〇、结论速览

| 问题 | 结论 |
|---|---|
| 家谱项目是什么 | **已完成的「后端 + Web 前端 + PC 客户端」三端系统**（FastAPI + SQLite 后端；Vue3 + TS + Vite 前端；PyQt5 PC 客户端） |
| 前端是否已适配移动端 | **是**。已做 900px 断点 + 单指平移 / 双指缩放 / 长按菜单 / 返回键，**塞进 WebView 零改造** |
| 前端 baseURL 形态 | **相对路径 `/api`** → nginx 同域托管，**一个 URL 同时拿到页面 + 接口** |
| 读 / 写接口鉴权 | 读接口**公开**（访客可浏览）；写接口（增删改成员）需 `admin`；用户管理需 `super_admin` |
| 推荐集成方式 | **方案 A：WebView 内嵌**（复用 `AdminWebPage` 范式，客户端只存一个「访问地址」配置项） |
| 登录态 | 家谱自建账号（`admin/admin123`），token 存家谱 origin 的 localStorage，靠 WebView `domStorageEnabled` 自动持久化，**客户端零 token 存取代码** |
| 当前状态 | **已实现并发布 v0.3.020**；真机验证：**双指缩放正常** |

---

## 一、家谱项目现状

### 1.1 三端结构

| 端 | 技术栈 | 说明 |
|---|---|---|
| 后端 | FastAPI + SQLite | 2737 人 / 28 代；提供 REST API（`/api/*`） |
| 外部端（Web） | Vue3 + TS + Vite | 已做完整移动端适配，生产由 nginx 托管 |
| PC 客户端 | PyQt5 | 复用同一套后端 API |

- 生产地址：`https://familytree.039039.xyz:15443`（nginx 同域托管前端 dist + 反代 `/api`）。
- 数据规模：2737 人、28 代；支系以 `backend/config.yaml` 的 `genealogy.branches` 为准（10 个：师家崖/东营庄/铜井集/泉口/师庄子/孙庄子/瓦屋/自义庄/尚庄子/徐公店）。
- 后端监听 `0.0.0.0:15143`，`main.py` 注册 4 个 router（people / meta / auth / users），启动时执行幂等迁移（`ensure_spouse_pinyin_column`）。

### 1.2 三个决定集成方式的关键事实

1. 前端 `baseURL` 是相对路径 `/api` → nginx 同域托管，**一个 URL 就能同时拿到页面 + 接口**，客户端无需另存 API 地址。
2. 前端已做完整移动端适配 → 塞进 WebView 几乎零改造，触屏手势 / 返回键都现成。
3. 读接口公开、写接口才要 admin → 「访客浏览」场景开箱即用，无需为只读场景做鉴权打通。

---

## 二、后端接口契约（已核实 `backend/routers/*.py`）

鉴权：JWT（HS256），`Authorization: Bearer <token>`；`access_token_expire_minutes=10080`（7 天）。

| 方法 | 路径 | 鉴权 | 说明 |
|---|---|---|---|
| GET | `/api/people` | 公开 | 成员列表，可按 `branch` 筛选 |
| GET | `/api/people/page` | 公开 | 分页查询，支持 `keyword` / `branch` / `generation` 筛选 |
| GET | `/api/people/{id}` | 公开 | 单成员详情 |
| POST | `/api/people` | admin | 新增成员（father_id 可选；generation 缺省按父 +1） |
| PUT | `/api/people/{id}` | admin | 编辑成员（仅更新传入字段；防环校验） |
| DELETE | `/api/people/{id}` | admin | 删除成员（硬删，子女 father_id 置空成根节点） |
| POST | `/api/people/regenerate-uuids` | admin | 重置全表成员 UUID |
| GET | `/api/family-tree` | 公开 | 族谱树数据（扁平 people 列表，前端构建树） |
| GET | `/api/branches` | 公开 | 支系列表 |
| GET | `/api/statistics` | 公开 | 家族统计 |
| GET | `/api/config` | 公开 | 前端运行时配置（站点标题/角色名/支系/特殊节点） |
| POST | `/api/auth/register` | 公开 | 注册（强制 role=user） |
| POST | `/api/auth/login` | 公开 | 登录，返回 JWT + 用户信息 |
| GET | `/api/auth/me` | 登录 | 当前用户信息 |
| GET/POST | `/api/users` | super_admin | 用户列表 / 新建 |
| PUT/DELETE | `/api/users/{id}` | super_admin | 编辑 / 删除用户 |

---

## 三、集成方案对比

| 维度 | A. WebView 内嵌 | B. 原生 Compose 重写 | C. 混合（WebView + 原生壳） |
|---|---|---|---|
| 工作量 | 约半天（复用 `AdminWebPage` 范式） | 大（数天~数周） | 中 |
| 上手体验 | 好（前端已移动端适配） | 最佳 | 好 |
| 离线可用 | 否 | 可（缓存全库） | 否 |
| 账户体系 | 家谱自建账号，与 Bridge 隔离 | 天然复用 Bridge 账户/设备 | 家谱账号，需另做 SSO |
| 主要风险 | 低 | 中高（2737 人全量渲染性能、工作量大） | 低 |
| 结论 | ✅ **起步首选（已采用）** | 远期目标 | 折中过渡 |

**选择 A 的理由**：家谱前端自己已把移动端适配做完，`AdminWebPage.kt` 又把「WebView 内嵌外部系统」这条路走通，集成就退化为「复制模板 + 换 URL + 加宫格入口」，技术风险几乎为零。

---

## 四、落地实现（v0.3.020）

### 4.1 三个拍板决策（用户确认）

1. **入口** = 工具页宫格**第二个按钮**，复用借鉴项目 favicon 图标，名称「家谱」。
2. **纯 WebView 可接受**（家谱前端已移动端适配，无需原生重写）。
3. **登录态** = 进族谱时用户自己登家谱账号，**「客户端记住 token」过渡**（WebView `domStorageEnabled` 自动持久化 localStorage）。

### 4.2 改动清单（6 处）

| 文件 | 改动 |
|---|---|
| `app/src/main/res/drawable-nodpi/ic_familytree.png` | 新增（家谱 favicon 200×200 复制而来） |
| `app/src/main/java/my/bridge/com/familytree/FamilyTreePrefs.kt` | 新增（URL 持久化，默认 `https://familytree.039039.xyz:15443`） |
| `app/src/main/java/my/bridge/com/familytree/FamilyTreeWebPage.kt` | 新增（WebView 页 + `FamilyTreeUiState` 状态） |
| `app/src/main/java/my/bridge/com/ui/ToolsPage.kt` | 加「家谱」宫格（第二位）+ `ToolGridItem` 图片图标支持 |
| `app/src/main/java/my/bridge/com/ui/MainScreen.kt` | 加家谱覆盖层接入（`if (FamilyTreeUiState.showPage) ...`） |
| `docs/CHANGELOG.md` | 里程碑 + 仓库同步锚点 |

### 4.3 关键实现点

- **页面形态**：`FamilyTreeWebPage` 沉浸式 WebView，顶部「返回 + 标题 + 刷新 + 改地址」工具条；未配置 URL 时先显示地址输入框。复用 `AdminWebPage` 范式。
- **返回键链**（Compose `BackHandler` 后注册优先）：兜底关闭页 → 编辑态退出编辑 → WebView `canGoBack()` 则 `goBack()`。
- **WebView 设置**（`configureSettings`）：`javaScriptEnabled` + `domStorageEnabled`（登录态关键）+ `loadWithOverviewMode`/`useWideViewPort`（viewport 生效）+ `builtInZoomControls`（族谱树缩放）。
- **URL 校验**：`FamilyTreePrefs.isValid` 只认 `^https?://`；默认值必须带协议。

---

## 五、坑与边界

1. **登录态靠 localStorage**：家谱 token 存其自身 origin 的 localStorage，`domStorageEnabled` 必须开，否则每次进都要重新登录。
2. **手势冲突风险**：WebView 自带 `builtInZoomControls` 与家谱前端双指缩放理论上可能抢手势。**真机验证结论：双指缩放正常**，无需去掉。
3. **数据安全边界**：家谱库是**真实姓名 + 生卒年月**（2737 人），且 familytree 仓库目前是**公开 GitHub**。若要扩大分发面，需一并考虑私有化 / 脱敏。
4. **JWT secret 硬编码**：`config.yaml` 的 `jwt.secret_key` 为占位值 `family-tree-secret-key-change-in-production`，生产未改。
5. **账户体系隔离**：家谱自建账号与 Bridge 账户/设备体系完全解耦，客户端只存一个「访问地址」，不污染 Bridge 侧。

---

## 六、发布信息（v0.3.020）

| 项 | 值 |
|---|---|
| main 功能提交 | `9c27e62a0415d2d7abadcc5e35aadd7760f153f1`（8 文件） |
| 发布标签 | `v0.3.020` → CI run `47255687524` success |
| mbh 更新通道产物 | `bridge-v0.3.020.apk`，sha256 `CAF412BF…A7A8897`，63,221,850 字节 |
| 锚点登记提交 | `d4dc9f2c94…`（回填 main sha + CI run） |
| 真机验证 | 工具页 → 家谱 → 加载 → 登录 → 浏览树图；**双指缩放正常** |

> 发布流程与产物 sha256（本地版 `CAF412…` vs CI 版 `44B888…` 差异系打包环境差异，版本/签名一致）详见 `docs/CHANGELOG.md` v0.3.020 条目与 `docs/dev/release-pipeline.md`。

---

## 七、待办

- [ ] 登录态「客户端记住 token」仍属过渡方案；如需免登录需动家谱后端加 SSO / 白名单（工作量最大，暂缓）。
- [ ] 数据安全（真实姓名脱敏 / 私有化）留待扩大分发面时决策。
- [ ] 原生 Compose 重写（方案 B）作为远期目标，需单独立项评估（2737 人全量渲染性能）。
