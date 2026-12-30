# BillHub · 个人账单中台

把微信支付 / 支付宝账单变成**能看懂的月度账本**：导入 → 归一化 → 去重 → 规则分类 → 报表 / 订阅识别 / 预算提醒。**多用户、自托管**——每个用户一套独立账本，互相看不到对方的账单。

> 当前进度：**W1 ~ W4b + 多用户全部完成**——导入 / 分类规则 / 口径对账 / 报表 / 订阅识别 / 预算、多用户注册登录与数据隔离、Next.js 前端 8 个页面、Docker Compose 一键部署（PostgreSQL + 后端 + 前端 + 可选 Caddy HTTPS）与备份脚本。
>
> 面向使用者的操作说明（启动、导出账单、页面用法、口径规则、FAQ 与报错处理）见 **[docs/使用手册.md](docs/使用手册.md)**；本文档偏开发与实现细节。

## 技术栈

| 层 | 选型 |
|---|---|
| 语言 / 框架 | Java 17 · Spring Boot 3.5.16 · Spring Web MVC |
| 数据访问 | Spring Data JPA（Hibernate 6）· Flyway 迁移 |
| 表格解析 | Apache POI 5.5.1（微信新版导出的 `.xlsx`，旧版 `.xls` 也可） |
| 认证 | 用户名 + 密码（BCrypt）· 随机会话 token（库里只存 SHA-256 哈希）· HttpOnly Cookie `billhub_session`；静态 `BILLHUB_TOKEN` 保留为 admin 的脚本访问凭证 |
| 数据库 | 默认 H2 文件库（零依赖本地跑）；`postgres` profile 切 PostgreSQL 16（Docker 部署默认用它） |
| 部署 | Docker Compose：`postgres:16-alpine` + 后端（`maven` 构建 → `eclipse-temurin:17-jre-alpine` 运行）+ 前端（`node:22-alpine` + Next standalone）+ 可选 `caddy:2-alpine`（HTTPS） |
| 测试 | JUnit 5 · AssertJ · Spring Boot Test + MockMvc（45 个用例） |

## 目录结构

```
D:/deploy
├── backend/                      # Spring Boot 后端
│   ├── pom.xml
│   ├── Dockerfile                # 多阶段构建：maven 打包 → JRE 运行（含 curl 供健康检查）
│   ├── .dockerignore
│   ├── src/main/java/com/billhub/
│   │   ├── config/               # 鉴权拦截器注册、配置属性、BCrypt PasswordEncoder
│   │   ├── auth/                 # 多用户：注册/登录/登出/改密码、会话校验、UserBootstrap（admin 初始化 + 存量数据归属）
│   │   ├── common/               # 统一异常 / 错误体、健康检查
│   │   ├── domain/               # 9 张表实体（7 张业务表 + users / user_sessions）
│   │   ├── repository/           # Spring Data 仓库
│   │   ├── billimport/           # 账单解析器 + 导入服务 + 接口
│   │   ├── category/             # 分类/规则 CRUD、规则引擎、种子数据
│   │   ├── reconcile/            # W2.5 对账：全额退款 / 退款挂接 / 内部转账配对
│   │   ├── report/               # W3 报表：月度汇总与分类占比、月度趋势
│   │   ├── subscription/         # W3b 订阅：周期扣款识别、确认/忽略/结束
│   │   ├── budget/               # W3b 预算：总预算 + 一级支出分类预算与超限判断
│   │   ├── transaction/          # 交易查询、改分类、学成规则
│   │   └── account/              # 账户列表
│   ├── src/main/resources/
│   │   ├── application.yml       # 默认 H2；application-postgres.yml 为 PG profile
│   │   └── db/migration/         # V1 建表、V2 category_locked、V3 对账字段、V4 订阅字段、V5 多用户（users/user_sessions + user_id）
│   ├── src/test/                 # 单元测试 + 接口集成测试 + 样例账单
│   └── scripts/gen_fixtures.py   # 重新生成样例账单
├── frontend/                     # Next.js 15 前端（App Router + TypeScript）
│   ├── Dockerfile                # 多阶段构建：node:22-alpine，NEXT_OUTPUT=standalone → node server.js
│   ├── .dockerignore
│   ├── public/                   # 静态资源目录（目前只有 .gitkeep，供 standalone 镜像 COPY）
│   ├── app/
│   │   ├── login/page.tsx        # 登录 / 注册（未登录时进入）
│   │   ├── account/page.tsx      # 当前账号信息与修改密码
│   │   ├── page.tsx              # 月度概览：汇总卡片 + 预算执行 + 支出/收入占比环形图 + 12 月趋势图
│   │   ├── transactions/page.tsx # 交易明细：筛选、游标分页、改分类、学成规则、解锁
│   │   ├── subscriptions/page.tsx# 订阅扣款：候选/已确认/已忽略/已结束分组、确认/忽略/结束、重新检测
│   │   ├── budgets/page.tsx      # 月度预算：总预算与分类预算编辑、进度条与超限提醒
│   │   ├── import/page.tsx       # 导入账单：拖拽/选择文件 → 预览 → 确认入库 → 结果
│   │   ├── categories/page.tsx   # 分类与规则：两级分类增删、规则增删与筛选
│   │   ├── api/[...path]/route.ts# BFF 代理：同源 /api/* → 后端 8080（透传 Cookie 与 Set-Cookie）
│   │   └── globals.css           # 全部样式（无 UI 框架依赖，支持深色模式）
│   ├── components/               # AppShell（登录态守卫）、Nav（含用户区与退出）、ShareDonut、TrendChart、BudgetBar
│   ├── lib/api.ts                # 类型定义、fetch 封装（401 跳登录页）、金额/月份格式化
│   └── .env.example              # BILLHUB_API_URL（后端地址）
├── docs/使用手册.md               # 使用手册（面向使用者：启动 / 页面 / 口径 / FAQ）
├── docs/screenshots/mobile/      # 移动端（390×844）逐页截图：概览 / 交易 / 订阅 / 预算 / 导入 / 分类 / 账号 / 登录
├── deploy/Caddyfile              # 可选 HTTPS 反代配置（compose 的 https profile）
├── scripts/                      # Docker 部署的备份 / 恢复脚本
│   ├── backup.sh                 # pg_dump → gzip 到 backups/，保留最近 N 份
│   └── restore.sh                # 清空 public schema 后导入备份
├── samples/                      # 样例账单（wechat_202406.csv/.xlsx、alipay_202406.csv、wechat_subscriptions.csv）
├── .env.example                  # Docker Compose 环境变量示例（复制为 .env）
└── docker-compose.yml            # 一键部署：postgres + backend + frontend（+ 可选 caddy）
```

## 快速开始（本地开发）

> 只想长期跑起来用？直接看下面的 [部署（W4b）](#部署w4b) 一节，`docker compose up -d --build` 一条命令起 PostgreSQL + 后端 + 前端。

```bash
cd D:/deploy/backend

# 1. 跑测试（45 个用例，含 Flyway 迁移 + Hibernate 校验 + MockMvc 全链路 + 多用户隔离）
mvn test

# 2. 启动服务（默认 H2 文件库，数据落在 backend/data/billhub.mv.db）
mvn spring-boot:run
# 首次启动（users 表为空）会创建内置 admin 账号（密码取 BILLHUB_ADMIN_PASSWORD，默认 admin123），
# 并给 admin 灌入 23 个预置分类 + 128 条种子规则；其他用户可在页面注册（注册时各自灌一份种子账本）

# 可选：切 PostgreSQL（先 docker compose up -d postgres）
mvn spring-boot:run -Dspring-boot.run.profiles=postgres
```

- 页面登录：打开 `http://localhost:3000` 会进入 `/login`，用 `admin / admin123` 登录，或点「注册一个」新建账号；登录后右上角可进「账号」改密码、退出。
- **移动端适配**：≤640px 时顶栏压缩为两行（标签栏可横向滑动），交易 / 订阅 / 规则列表改为卡片布局（金额与操作按钮直接可见），规则列表默认显示 20 条、点「显示更多」加载；详见使用手册 5.7。
- `BILLHUB_TOKEN`（默认 `dev-token`）：不再是页面登录凭据，仅保留给脚本 / curl 以 **admin** 身份调用接口（`Authorization: Bearer <token>`）。
- 登录会话有效期默认 30 天（`BILLHUB_SESSION_DAYS`）；HTTPS 部署时设 `BILLHUB_COOKIE_SECURE=true` 给 Cookie 加 `Secure`。

### 启动前端（另开一个终端）

```bash
cd D:/deploy/frontend
npm install                  # 首次
npm run build && npm start   # 生产模式，http://localhost:3000（开发用 npm run dev）
```

前端通过 `app/api/[...path]/route.ts` 做同源 `/api/*` 代理：浏览器请求 `localhost:3000/api/*`，Next 服务端原样透传 Cookie 与 `Set-Cookie`（登录会话 `billhub_session`）到 `BILLHUB_API_URL`（默认 `http://localhost:8080`），不再持有固定 token；需要改后端地址时复制 `.env.example` 为 `.env.local` 修改。前后端都启动后打开 `http://localhost:3000` → 登录页；用 `admin / admin123` 登录（或注册新账号），在「导入账单」页上传 `samples/wechat_202406.csv`（或同内容的 `wechat_202406.xlsx`）与 `samples/alipay_202406.csv` 即可看到完整效果；再导入 `samples/wechat_subscriptions.csv`（跨 2023-01 ~ 2024-05 的周期扣款）可以在「订阅」页看到识别结果。

## 接口一览（除健康检查、注册、登录、登出外，都要登录：Cookie `billhub_session` 或 `Authorization: Bearer <会话 token / 静态 admin token>`）

| 方法与路径 | 用途 |
|---|---|
| `GET /api/health` | 健康检查（免鉴权） |
| `POST /api/auth/register` | 注册：`{"username","password","displayName"?}`（用户名 2~32 位字母数字下划线中文，密码 ≥ 6 位）；建用户 + 灌一套种子分类/规则 + 写会话 Cookie，返回 `{token, user}` |
| `POST /api/auth/login` | 登录：`{"username","password"}` → 写会话 Cookie，返回 `{token, user}`；失败 401 `BAD_CREDENTIALS` |
| `POST /api/auth/logout` | 登出：删除当前会话并清 Cookie（204） |
| `GET /api/auth/me` | 当前登录用户 `{user}`；未登录 401 |
| `POST /api/auth/password` | 修改自己的密码：`{"oldPassword","newPassword"}`；旧密码错误 400 `OLD_PASSWORD_INCORRECT` |
| `POST /api/imports/preview?accountId=` | 上传账单预览（multipart `file`），**不落库**；样例行带预测分类 `categoryId` |
| `POST /api/imports?force=true` | 正式入库并自动分类，随后自动对账；同一文件（内容哈希）重复提交 409，`force=true` 可重跑；返回 `categorizedRows`、`transferRows`、`refundRows`（后两者为当前全库口径行数） |
| `GET /api/imports?limit=50` | 导入历史（最新在前） |
| `GET /api/transactions` | 交易列表：`month=YYYY-MM`、`accountId`、`categoryId`、`direction`、`kind`、`q`、`cursor`、`limit`(1~200)；每项含 `categoryName`、`categoryLocked`、`relatedTxId`、`kindLocked` |
| `PATCH /api/transactions/{id}` | 改单笔：`categoryId`（设置即锁定）、`categoryLocked=false`（解锁并按规则重算）、`kind`（设置即 `kindLocked=true` 并清空自动转账组/退款关联，其余交易重新对账）、`kindLocked=false`（解锁 kind 并重新对账）、`note` |
| `POST /api/transactions/{id}/learn-rule` | 从这笔交易学成规则（可传 `keyword`/`field`/`categoryId`/`priority`，默认取商户名 + 当前分类 + priority 10），并重算历史；返回 `{rule, reclassified}` |
| `POST /api/reconcile` | 手动触发一次全量对账（幂等，升级后可给已有数据补跑）；返回 `{transferGroups, transferRows, refundRows, resetRows}` |
| `GET /api/reports/monthly?month=YYYY-MM` | 月度报表：汇总（毛额/退款冲减/净支出/收入/结余）+ 两级分类占比（含未分类）；`month` 缺省取最新交易所在月 |
| `GET /api/reports/trend?months=12&endMonth=YYYY-MM` | 月度趋势：`months` 1~36（默认 12），返回按月份升序、缺月补零的序列；`endMonth` 缺省取最新交易所在月 |
| `GET /api/subscriptions?status=` | 订阅列表（可按 `candidate`/`active`/`ignored`/`ended` 过滤）：每项含周期、首次/上次/下次扣款日、扣款次数、置信度、分类；`summary` 为各状态数量与已确认订阅的月均/年化开销 |
| `POST /api/subscriptions/detect` | 重新识别周期扣款（幂等，不覆盖用户设置的确认/忽略状态）；返回 `{detected, created, updated, removed, ended}` |
| `PATCH /api/subscriptions/{id}` | 改订阅状态：`{"status":"active|ignored|ended|candidate"}` |
| `GET /api/budgets?month=YYYY-MM` | 某月预算与执行情况：`total`（总预算）+ `categories`（一级支出分类预算，按使用率降序）；`month` 缺省取最新交易所在月 |
| `PUT /api/budgets` | 整体替换某月预算：`{"month","totalAmountCents","categories":[{"categoryId","amountCents"}]}`；`totalAmountCents` 省略或 null 即取消总预算 |
| `GET /api/categories` · `POST` · `PATCH /{id}` · `DELETE /{id}` | 分类列表 / 新建（`name, kind, parentId?, sort?`）/ 改名与排序、挂父级 / 删除（有子分类 409 `CATEGORY_HAS_CHILDREN`，被规则或交易引用 409 `CATEGORY_IN_USE`） |
| `GET /api/rules` · `POST` · `PATCH /{id}` · `DELETE /{id}` | 规则列表（priority 升序）/ 新建（`keyword, field?, categoryId, priority?`）/ 修改 / 删除；增删改后自动重算历史 |
| `GET /api/accounts` | 账户列表 |

错误体统一为 `{"code": "...", "message": "..."}`。业务错误码：`UNAUTHORIZED` `EMPTY_FILE` `FILE_TOO_LARGE` `UNKNOWN_SOURCE` `NO_HEADER` `BAD_ENCODING` `ZIP_ENCRYPTED` `FILE_ENCRYPTED` `BAD_SPREADSHEET` `EMPTY_BILL` `ALREADY_IMPORTED` `BAD_CURSOR` `INVALID_PARAM` `BAD_MONTH` `TX_NOT_FOUND` `CATEGORY_NOT_FOUND` `CATEGORY_EXISTS` `CATEGORY_IN_USE` `CATEGORY_HAS_CHILDREN` `CATEGORY_KIND_MISMATCH` `CATEGORY_REQUIRED` `RULE_NOT_FOUND` `RULE_EXISTS` `PARENT_INVALID` `NEUTRAL_TRANSACTION` `KEYWORD_REQUIRED` `SUBSCRIPTION_NOT_FOUND` `BUDGET_CATEGORY_INVALID` 等。

### curl 联调

```bash
# 方式一：脚本 / 调试用静态 token（相当于内置 admin 账号）
TOKEN="Authorization: Bearer dev-token"

# 方式二：以某个注册用户的身份调用 —— 先登录拿会话 token
curl -s -X POST -H "Content-Type: application/json" \
  -d '{"username":"alice","password":"secret123"}' http://localhost:8080/api/auth/login
# 返回 {"token":"...","user":{...}}，之后请求带 -H "Authorization: Bearer <token>"

# 注册新用户（自带一套 23 分类 + 128 条种子规则）
curl -s -X POST -H "Content-Type: application/json" \
  -d '{"username":"alice","password":"secret123","displayName":"Alice"}' http://localhost:8080/api/auth/register

# 当前用户
curl -s -H "$TOKEN" http://localhost:8080/api/auth/me

# 导入（预览会带预测分类）
curl -s -H "$TOKEN" -F "file=@D:/deploy/samples/wechat_202406.csv" http://localhost:8080/api/imports/preview
curl -s -H "$TOKEN" -F "file=@D:/deploy/samples/wechat_202406.csv" http://localhost:8080/api/imports
curl -s -H "$TOKEN" -F "file=@D:/deploy/samples/alipay_202406.csv" http://localhost:8080/api/imports

# 分类 / 规则 / 交易
curl -s -H "$TOKEN" http://localhost:8080/api/categories
curl -s -H "$TOKEN" http://localhost:8080/api/rules
curl -s -H "$TOKEN" --get --data-urlencode "q=京东" http://localhost:8080/api/transactions

# 把某笔交易改到「数码」（需替换 <txId>/<数码分类id>，设置后该笔被锁定）
curl -s -X PATCH -H "$TOKEN" -H "Content-Type: application/json" \
  -d '{"categoryId": <数码分类id>, "note": "生日礼物"}' http://localhost:8080/api/transactions/<txId>

# 学成规则（关键词取商户名、priority=10）并重算历史
curl -s -X POST -H "$TOKEN" -H "Content-Type: application/json" -d '{}' \
  http://localhost:8080/api/transactions/<txId>/learn-rule

# 解锁并按规则重算
curl -s -X PATCH -H "$TOKEN" -H "Content-Type: application/json" \
  -d '{"categoryLocked": false}' http://localhost:8080/api/transactions/<txId>

# 订阅：列表 / 重新检测 / 确认
curl -s -H "$TOKEN" http://localhost:8080/api/subscriptions
curl -s -X POST -H "$TOKEN" http://localhost:8080/api/subscriptions/detect
curl -s -X PATCH -H "$TOKEN" -H "Content-Type: application/json" \
  -d '{"status":"active"}' http://localhost:8080/api/subscriptions/<subId>

# 预算：查看 / 整体保存（金额单位：分）
curl -s -H "$TOKEN" "http://localhost:8080/api/budgets?month=2024-06"
curl -s -X PUT -H "$TOKEN" -H "Content-Type: application/json" \
  -d '{"month":"2024-06","totalAmountCents":80000,"categories":[{"categoryId":1,"amountCents":8000}]}' \
  http://localhost:8080/api/budgets
```

## 导入管线说明（W1）

1. **CSV / XLSX / ZIP**：微信新版「用于个人对账」导出的是 `.xlsx`，直接支持（旧版 `.xls` 也可）；表格文件用 Apache POI 读第一个工作表，按单元格显示文本逐行转成 CSV 文本后走同一套表头/行解析（空行保留行号，异常行号与表格行号一致）。ZIP 若本身就是表格（含 `xl/` 目录）直接解析；若是压缩包则取其中的 CSV / XLSX；加密 ZIP 或带打开密码的表格分别提示 `ZIP_ENCRYPTED` / `FILE_ENCRYPTED`。
2. **编码识别**：先按 UTF-8 严格解码，失败再按 GB18030（支付宝导出常见）。文件开头的 BOM 自动去掉。
3. **来源识别**：看前导说明行里的“微信支付账单 / 支付宝”，识别不到再看表头列（`交易分类`/`交易订单号` → 支付宝；`金额(元)`/`交易类型` → 微信）。
4. **列定位**：不依赖列顺序，按表头名映射；`/`、`-` 视为空；金额去掉 `¥ ￥ , 元` 后转**整数分**（四舍五入）；`支出/收入/不计收支` → `expense/income/neutral`。
5. **逐行容错**：单行失败只记一条 `rowError`，不影响其他行入库。
6. **去重**：`dedupe_hash = SHA-1(accountId|交易时间|金额分|方向|交易对方|交易单号)`，库里唯一；同文件内重复、跨文件重复都计入 `duplicateRows`。
7. **账户自动建**：不带 `accountId` 时按来源落到“微信支付”/“支付宝”账户（没有就建）。

## 分类与规则引擎（W2）

- **预置数据**：23 个分类（支出 11 个一级 + 7 个二级：外卖/咖啡茶饮/堂食、打车/公共交通、网购/数码；收入 5 个：工资/退款/理财收益/转账收入/其他收入）+ 128 条种子规则（`origin=seed`, `priority=100`, `field=any`）。
- **匹配规则**：关键词（忽略大小写）包含于字段即命中；`field` 可取 `any`（商户+商品+备注+交易状态）、`merchant`、`product`、`note`、`status`；**priority 数值越小越优先**，同优先级按规则 id 升序，先命中先用；用户规则默认 `priority=10`。
- **方向约束**：规则的分类 kind 必须与交易方向一致——支出类分类只匹配支出交易，收入类分类只匹配收入交易。所以同一关键词（如“红包”）可以在支出侧、收入侧各配一条规则；`neutral` 交易不参与分类。
- **锁定机制**：`transactions.category_locked`（V2 迁移新增）。用户通过 `PATCH /api/transactions/{id}` 指定分类后该笔被锁定，规则重算不会覆盖；传 `categoryLocked=false` 解锁后按规则重算。
- **历史重算**：新建/修改/删除规则、学成规则，都会对所有未锁定交易按当前规则全量重算（包括从有分类变成无分类），所以规则对历史与新导入数据立即生效。
- **导入即分类**：`preview` 返回每行预测 `categoryId`；`commit` 落库时直接写入分类并返回 `categorizedRows`。

## 口径对账（W2.5）

每次导入提交、手动改 `kind`、解锁 `kind`、以及调用 `POST /api/reconcile` 时，`ReconciliationService` 会对**未锁定**交易做一次全量重算（先清空旧自动标记再重新推导，结果幂等）：

1. **全额退款（状态）**：支出且 `statusRaw` 含「已全额退款」→ `kind=refund`、`relatedTxId=null`（净额即 0，不挂原交易）；分类不受影响。
2. **退款入账挂接**：收入且 `statusRaw` 含「退款」→ 在**同账户、同商户**的原支出里找：发生时间不晚于退款、180 天窗口内、`金额 ≤ 原支出剩余可退额`；优先最近的原支出（同时间取金额更小者）。命中则退款行 `kind=refund`、`relatedTxId=原支出 id`；原支出保持 `normal`，**净额 = 原支出 − 已挂退款**。多笔部分退款可挂同一原支出；找不到原支出则保持 `normal` 不动（宁可不动也不乱挂）。
3. **内部转账**：**不同账户**、方向相反、金额相等、时间差 ≤ 72 小时的未匹配收支两腿成对 → 两行共享 `transferGroupId`、`kind=transfer`，不进入支出/收入统计；找搭档时优先时间最接近的一笔。同账户同额反向不走转账（例如微信里同账户收付同额不会被配成转账）。含「退款」状态的收入不参与转账配对。
4. **手动锁定**：`PATCH /api/transactions/{id}` 传 `kind` 会设 `kindLocked=true` 并清掉自动挂接；对账时锁定行不参与也不被覆盖（其原配对腿会被重新对账、通常回到 `normal`）。传 `kindLocked=false` 解锁并重新对账。
5. **统计口径（W3 报表已按此实现，见下节）**：支出净额 = Σ(`direction=expense` 且 `kind=normal`) − Σ(`direction=income` 且 `kind=refund` 且 `relatedTxId` 指向原支出)，且全额退款支出因 `kind=refund` 天然不计入毛额；`transfer`、`neutral`、未挂接的 `refund` 行均不计入支出/收入。

## 报表（W3）

**`GET /api/reports/monthly?month=2024-06`** 返回：

```json
{
  "month": "2024-06",
  "summary": { "expenseGrossCents": 72440, "refundOffsetCents": 2860, "expenseNetCents": 69580, "incomeCents": 30000, "balanceCents": -39580 },
  "expenseCategories": [
    { "categoryId": 3, "name": "购物", "amountCents": 39900, "percent": 57.34,
      "children": [ { "categoryId": 17, "name": "网购", "amountCents": 39900, "percent": 57.34, "children": [] } ] },
    { "categoryId": 4, "name": "日用百货", "amountCents": 10000, "percent": 14.37, "children": [] }
  ],
  "incomeCategories": [ { "categoryId": null, "name": "未分类", "amountCents": 20000, "percent": 66.67, "children": [] } ]
}
```

- **汇总**：`expenseGrossCents` 只算 `expense & normal`；`refundOffsetCents` 为挂接到原支出的退款入账；`expenseNetCents = 毛额 − 冲减`；`incomeCents` 只算 `income & normal`（退款入账不算收入）；`balanceCents = 收入 − 净支出`。
- **分类占比**：子分类并入所属一级分类，`children` 保留子项明细；`categoryId=null` 归入「未分类」；金额为 0 的不展示；按金额降序；`percent` 占该方向总额，两位小数（`HALF_UP`）。两级 `percent` 都用同一个分母（支出净额 / 收入）。
- **跨月退款归属**：退款按**原支出**的月份与分类冲减——6 月买、7 月退，冲减记在 6 月；7 月既不增加收入、也不出现负支出。
- **默认月份**：`month` 缺省 = 最新一笔交易所在月（全库无数据时为当前月，各项为 0）。

**`GET /api/reports/trend?months=4&endMonth=2024-06`** 返回 `{"months":[{"month":"2024-03","expenseGrossCents":0,"refundOffsetCents":0,"expenseNetCents":0,"incomeCents":0,"balanceCents":0}, ...]}`：按月份升序、缺月补零；`months` 范围 1~36，`endMonth` 缺省 = 最新交易所在月；非法 `month/endMonth` → 400 `BAD_MONTH`，非法 `months` → 400 `INVALID_PARAM`。

## 订阅识别（W3b）

`POST /api/imports` 提交后会顺带调用一次订阅检测；也可以随时 `POST /api/subscriptions/detect` 全量重算（幂等）。

- **输入范围**：只看 `direction=expense` 且 `kind=normal` 的交易（全额退款、内部转账、不计收支都不算）。
- **分组**：按「商户（忽略大小写、压缩空白）+ 金额」分组；同一天同商户同额的多笔只算一次扣款。
- **周期判定**：同一组至少 2 个不同扣款日，相邻间隔的中位数落在周期区间，且**每个**间隔都在区间内：
  `weekly` 5~10 天 · `biweekly` 11~19 天 · `monthly` 25~36 天 · `quarterly` 80~100 天 · `yearly` 350~385 天。
- **置信度** = 间隔规律度 × 次数系数：规律度 = `1 − 平均绝对偏差 / 中位数间隔`；次数系数 2 次 0.55、3 次 0.75、4 次 0.85、5 次及以上 0.95；低于 0.35 不出候选。
- **推算日期**：`firstChargedOn` / `lastChargedOn` 为首次与最近一次扣款日；`nextExpectedOn` 按周期向后推（月付 +1 月、年付 +1 年等）；`categoryId` 取最近一笔有分类的扣款。
- **状态流转**：
  - 新识别 → `candidate`（待确认）；用户 `PATCH` 可改为 `active`（确认）/ `ignored`（忽略）/ `ended`（结束）/ 退回 `candidate`；
  - 重新检测不会覆盖用户设置的状态，只刷新金额、周期、日期、次数、置信度；
  - 不再满足周期条件的 `candidate` 会被移除（例如把其中一笔改成了转账）；
  - `active` 且「数据基准日（全库最新交易日期）> nextExpectedOn + 宽限期」→ 自动 `ended`（宽限期：周付 7 天、双周 10 天、月付 14 天、季付 30 天、年付 60 天）；
  - `ended` 的订阅若又出现更晚的扣款（且仍构成周期）→ 重新检测时恢复为 `active`。
- **汇总**：`summary.monthlyCostCents` 只统计 `active` 订阅并折算到每月（周付 ×52/12、双周 ×26/12、季付 ÷3、年付 ÷12），`yearlyCostCents = 月均 × 12`。
- **已知限制**：只按商户 + 金额匹配，不跨金额识别「涨价」；中途断档或间隔不稳定的序列不会被识别（保守策略，宁可漏报不乱报）。

## 月度预算（W3b）

- **粒度**：总预算（`category_id` 为 null）+ **一级支出分类**预算；子分类支出自动并入所属一级分类。二级分类、收入分类传进来会返回 400 `BUDGET_CATEGORY_INVALID`。
- **已用金额**：直接复用月度报表的净额口径——总预算已用 = `summary.expenseNetCents`；分类预算已用 = 报表 `expenseCategories` 中对应一级分类的 `amountCents`（含子分类、退款按原支出分类冲减）。
- **字段**：`budgetCents`（未设置时为 null）、`spentCents`、`remainingCents = 预算 − 已用`（可为负）、`percent = 已用 / 预算 × 100`（两位小数，`HALF_UP`）、`over = spentCents > budgetCents`。
- **保存语义**：`PUT /api/budgets` 是**整体替换**该月预算（先删该月全部预算再写入）；`totalAmountCents` 省略或 null 表示不设总预算；`categories` 只传要保留/设置的分类。金额必须 > 0 且 ≤ 1000 万元；同一分类重复出现返回 400。校验全部在删除之前完成，失败不会破坏已有预算。
- **超限提醒**：`GET /api/budgets` 与 `PUT` 的响应自带 `over` 标记；前端首页月度概览与预算页都会把超限项标红并列出超支金额。
- **分类删除保护**：分类被某月预算引用时 `DELETE /api/categories/{id}` 返回 409 `CATEGORY_IN_USE`；订阅的 `category_id` 为 `ON DELETE SET NULL`，不阻塞分类删除。

## 多用户与数据隔离（V5）

每个用户一套完全独立的账本：`accounts`、`import_batches`、`transactions`、`categories`、`category_rules`、`subscriptions`、`budgets` 七张业务表全部带 `user_id`，所有查询 / 写入都按当前登录用户过滤。

- **用户与会话**：`users`（用户名唯一、BCrypt 密码哈希、显示名）+ `user_sessions`（`token_hash` 为主键，存 SHA-256 哈希、过期时间与最后使用时间）。登录 / 注册成功时生成 32 字节随机 token，写入 HttpOnly Cookie `billhub_session`（`Path=/; SameSite=Lax; Max-Age=30 天`，`BILLHUB_COOKIE_SECURE=true` 时加 `Secure`），响应体同时返回 `token` 便于脚本使用。
- **鉴权拦截器**（`AuthInterceptor`）：`Authorization: Bearer <token>` 等于 `billhub.token` → 视为内置 `admin`（脚本兼容）；否则当作会话 token；再退回 Cookie `billhub_session`。都没有或失效 → 401 `UNAUTHORIZED`。放行白名单：`/api/health`、`/api/auth/register`、`/api/auth/login`、`/api/auth/logout`。
- **每个用户独立的数据**：新用户注册时自动灌入 23 个预置分类 + 128 条种子规则（`SeedService.seedForUser`）；分类名、规则、订阅、预算、文件判重（同一份账单文件两个用户都能导入）、账户（“微信支付”/“支付宝”）全部按用户隔离。
- **越权即 404**：修改别人的交易 / 分类 / 规则 / 订阅，或引用别人的分类 id，都按「不存在」返回 404（不泄露资源是否存在）。
- **内置 admin 与存量数据**：`UserBootstrap` 在启动时执行——若 `users` 为空则创建 `admin`（密码取 `billhub.admin-password`，默认 `admin123`；显示名“管理员”），把升级前 `user_id` 为空的存量数据全部归属给 admin，并为 admin 灌入种子账本（如果它还没有分类）。V1 的 `accounts.name` / `categories.name` 全局唯一约束在此迁移为 `(user_id, name)` 唯一索引（H2 / PostgreSQL 通用，幂等）。
- **唯一约束调整**：`subscriptions` 唯一索引 `(user_id, merchant_key, amount_cents)`；`budgets` 唯一索引 `(user_id, category_id, budget_month)`（总预算 `category_id` 为 null 的唯一性仍由服务层保证）。`transactions.dedupe_hash` 含 `accountId`（账户已按用户隔离），保持全局唯一。
- **会话有效期**默认 30 天（`BILLHUB_SESSION_DAYS`）；过期会话在下次使用或登出时清理。

## 数据模型（9 张表，V1 ~ V5）

`accounts` 账户 · `import_batches` 导入批次 · `transactions` 交易（核心）· `categories` 分类 · `category_rules` 分类规则 · `subscriptions` 订阅 · `budgets` 预算 · `users` 用户 · `user_sessions` 登录会话。

- 金额一律整数分（`amount_cents`），且始终为正，方向看 `direction`。
- `transactions` 唯一约束：`(account_id, external_id)` 与 `dedupe_hash`；索引：`occurred_at`、`(category_id, occurred_at)`、`merchant`、`direction`；V2 增加 `category_locked BOOLEAN NOT NULL DEFAULT FALSE`；V3 增加 `related_tx_id BIGINT REFERENCES transactions(id)`、`kind_locked BOOLEAN NOT NULL DEFAULT FALSE`。
- `subscriptions`（V1 建表 + V4 补字段）：`merchant_key`、`amount_cents`、`cycle`、`first_charged_on`、`last_charged_on`、`next_expected_on`、`charge_count`、`confidence`、`status`、`category_id`（`ON DELETE SET NULL`）；V4 加唯一索引 `(merchant_key, amount_cents)`（V5 改为按用户唯一）。
- `budgets`：`(category_id, budget_month)` 唯一，`category_id` 为 null 表示总预算；`budget_month` 为 `YYYY-MM` 字符串。总预算的唯一性由服务层保证（整体替换时先删后插）。
- **V5 多用户**：`users`、`user_sessions` 两张新表；七张业务表加 `user_id BIGINT REFERENCES users(id)` 及索引（`ix_transactions_user_time`、`ix_budgets_user_month` 等）；`accounts.name` / `categories.name` 的唯一性改为按用户（bootstrap 里迁走旧匿名约束，建 `uq_accounts_user_name` / `uq_categories_user_name`）。
- DDL 同时兼容 H2（PostgreSQL 模式）与 PostgreSQL 16；测试里用 H2 跑**同一份**迁移并做 `ddl-auto=validate`。

## 部署（W4b）

### 一键启动（Docker Compose）

前置：已安装 Docker（含 Compose v2）。首次启动需要联网拉取基础镜像并下载 Maven / npm 依赖。

```bash
cd D:/deploy
cp .env.example .env          # 改成自己的 BILLHUB_ADMIN_PASSWORD、BILLHUB_TOKEN 与 POSTGRES_PASSWORD；按需改 BIND_IP / FRONTEND_PORT
docker compose up -d --build  # 构建并启动 postgres + backend + frontend
docker compose ps             # 等三个服务都变成 healthy / running
```

`.env.example` 默认 `BIND_IP=0.0.0.0`、`FRONTEND_PORT=80`，所以构建完成后打开 `http://<本机局域网IP>`（如 `http://192.168.1.100`）即可；本机也可以用 `http://localhost`。如果用 `FRONTEND_PORT=3000/8088`，地址后面要带 `:端口`。打开会进入登录页：用 `admin` + `.env` 里的 `BILLHUB_ADMIN_PASSWORD` 登录，或直接注册新账号。首次启动时后端会自动执行 Flyway V1~V5 迁移，创建内置 admin 并灌入 23 个分类 + 128 条种子规则；其他用户注册时各自灌一份。

| 服务 | 镜像 | 端口 | 说明 |
|---|---|---|---|
| `postgres` | `postgres:16-alpine` | `127.0.0.1:${POSTGRES_PORT:-5432}` | 数据卷 `billhub_billhub-pgdata`；只绑定本机，`docker compose exec postgres psql -U billhub -d billhub` 可进库，本地开发切 `postgres` profile 也连这个端口 |
| `backend` | 本地构建 `billhub-backend:local` | `127.0.0.1:8080`（可改 `BACKEND_PORT`） | `SPRING_PROFILES_ACTIVE=postgres`，连接 `postgres:5432`；健康检查 `GET /api/health` |
| `frontend` | 本地构建 `billhub-frontend:local` | `${BIND_IP:-0.0.0.0}:${FRONTEND_PORT:-3000}` | 同源 `/api` 代理到 `http://backend:8080`，透传浏览器 Cookie（登录会话）；`BIND_IP=127.0.0.1` 时只允许本机访问 |
| `caddy`（可选） | `caddy:2-alpine` | 80 / 443 | `--profile https` 才启动，见下方 HTTPS |

常用命令：

```bash
docker compose logs -f backend     # 看后端日志（frontend / postgres 同理）
docker compose restart backend     # 重启单个服务
docker compose down                # 停止并删除容器（保留数据卷）
docker compose down -v             # 停止并删除数据卷（清空全部数据，慎用）
docker compose up -d --build       # 改了代码 / 升级后重新构建并滚动更新（Flyway 自动迁移）
```

**环境变量**（写在根目录 `.env`，完整示例见 `.env.example`）：

| 变量 | 默认 | 说明 |
|---|---|---|
| `BILLHUB_TOKEN` | `dev-token` | 脚本 / curl 以 **admin** 身份访问用的静态 token（页面登录已改为用户名密码 + 会话 Cookie，不再使用它）；对外部署请改成随机长串 |
| `BILLHUB_ADMIN_PASSWORD` | `admin123` | 内置 `admin` 账号的初始密码（仅首次创建 admin 时生效；之后请在页面「账号」里修改） |
| `BILLHUB_COOKIE_SECURE` | `false` | 通过 HTTPS 访问时设为 `true`（会话 Cookie 加 `Secure` 标记；纯 http 访问保持 `false`，否则浏览器不会带 Cookie） |
| `BIND_IP` | `0.0.0.0` | 浏览器入口绑定的宿主机 IP：`0.0.0.0` 局域网可访问；`127.0.0.1` 仅本机；也可填具体局域网 IP（`.env.example` 为 `0.0.0.0`） |
| `FRONTEND_PORT` | `3000` | 浏览器访问端口（`.env.example` 推荐 `80`，可直接用 `http://<本机IP>`；被占用可改 `8088` 等；启用 Caddy 时用 `3000`） |
| `BACKEND_PORT` | `8080` | 后端映射到 `127.0.0.1` 的调试端口（不需要可删掉 compose 里 `backend.ports`） |
| `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD` | `billhub` / `billhub` / `billhub` | PostgreSQL 账号（只在数据卷首次初始化时生效） |
| `POSTGRES_PORT` | `5432` | PostgreSQL 映射到 `127.0.0.1` 的端口（本地开发用 `postgres` profile 时连接它） |
| `NPM_REGISTRY` | `https://registry.npmjs.org` | 构建前端镜像用的 npm 源（国内可改 `https://registry.npmmirror.com`） |
| `BILLHUB_DOMAIN` | `localhost` | 可选 HTTPS（Caddy）的域名；域名 + HTTPS 时同时设 `BILLHUB_COOKIE_SECURE=true`、`BIND_IP=127.0.0.1`、`FRONTEND_PORT=3000` |

### 改访问地址（IP / 端口 / 域名）

容器内部端口始终是 前端 3000 → 后端 8080 → PostgreSQL 5432；对外访问只改根目录 `.env` 里的下面几项，改完执行 `docker compose up -d`（只改端口/绑定 IP 不需要重新构建镜像）：

| 变量 | 作用 | 常用取值 |
|---|---|---|
| `BIND_IP` | 宿主机上绑定的网卡地址 | `0.0.0.0`：局域网所有设备可访问；`127.0.0.1`：仅本机；也可填本机某个具体局域网 IP（如 `192.168.1.100`，IP 变了要同步改） |
| `FRONTEND_PORT` | 浏览器访问的宿主机端口 | `80` → 直接 `http://<本机IP>`；80 被占用改 `8088` 等；启用 Caddy 时不能是 80 |
| `BILLHUB_DOMAIN` | 仅 `--profile https` 用 | 公网域名；本机测试保持 `localhost` |

1. **局域网用 IP 访问（最常用）**：`.env` 设 `BIND_IP=0.0.0.0`、`FRONTEND_PORT=80`，执行 `docker compose up -d`，浏览器打开 `http://<本机局域网IP>`（本机用 `ipconfig` 查 IPv4；其他设备不能填 `localhost`）。若 80 被占用，改成 `FRONTEND_PORT=8088`，访问 `http://<本机IP>:8088`。
2. **Windows 防火墙**：换端口后若本机能开、别的设备打不开，用管理员 PowerShell 放行入站：
   `New-NetFirewallRule -DisplayName "BillHub HTTP" -Direction Inbound -Protocol TCP -LocalPort 80 -Action Allow -Profile Any`
   （端口改了就把 `80` 换成新端口；Windows 把家庭网络识别为「公用」时 `Private` 规则不会生效，所以在可信家庭网络里用 `Any`，或先到「设置 → 网络和 Internet」把该网络改成「专用」；手机 / 电脑要和本机在同一网段，例如连同一个 WiFi。）
3. **只允许本机访问**：设 `BIND_IP=127.0.0.1` 再 `docker compose up -d`，此时只能通过 `http://localhost:<FRONTEND_PORT>` 访问。
4. **域名 + HTTPS**：见下方「可选 HTTPS（Caddy）」——同时设 `BILLHUB_COOKIE_SECURE=true`、`BIND_IP=127.0.0.1`、`FRONTEND_PORT=3000`（把 80/443 让给 Caddy），执行 `docker compose --profile https up -d --build`，访问 `https://你的域名`。前置条件：域名 A 记录指向公网 IP、路由器把 80/443 转发到本机、防火墙放行 80/443。

> 改 `.env` 后必须用 `docker compose up -d` 让容器按新配置重建；`docker compose restart` 不会重新读取 `.env`。改端口 / 绑定 IP 不影响数据库数据。

**从单用户版升级到多用户版**：已有的 Docker 部署直接 `docker compose up -d --build` 重新构建即可——后端启动时 Flyway 执行 `V5__multi_user.sql`（新建 `users` / `user_sessions`、给业务表加 `user_id`），`UserBootstrap` 创建 `admin`（密码取 `.env` 的 `BILLHUB_ADMIN_PASSWORD`，未设置则 `admin123`），并把升级前全部存量数据（交易、分类、规则、订阅、预算等）归属给 `admin`。升级后打开页面用 `admin` 登录即可看到原有数据；其他成员在登录页注册自己的账号（各自独立账本）。如果不希望保留旧数据，也可以用 `docker compose down -v` 清空后重建。

**镜像构建说明**：后端 `Dockerfile` 用 `maven:3.9-eclipse-temurin-17` 打包（`--mount=type=cache,target=/root/.m2` 缓存依赖），运行阶段用 `eclipse-temurin:17-jre-alpine` + curl；前端 `Dockerfile` 在 `node:22-alpine` 里 `npm ci && next build`（`NEXT_OUTPUT=standalone`，由 `next.config.mjs` 读取），运行阶段只拷贝 `.next/standalone`、`.next/static`、`public`，`node server.js` 启动，监听 `0.0.0.0:3000`。

### 备份与恢复

数据全在 PostgreSQL 数据卷里，用 `pg_dump` 备份最稳妥：

```bash
# 备份：导出并 gzip 到 backups/billhub_YYYYmmdd_HHMMSS.sql.gz，默认保留最近 14 份
bash scripts/backup.sh
bash scripts/backup.sh --keep 30      # 自定义保留份数

# 恢复：先停掉写入方，再导入（会先清空 public schema）
docker compose stop backend frontend
bash scripts/restore.sh backups/billhub_20261230_120000.sql.gz
docker compose up -d
```

- 两个脚本都会自动读取 `.env` 里的 `POSTGRES_USER` / `POSTGRES_DB`，并检查 `postgres` 容器是否在运行；Windows 下用 Git Bash 执行（或 WSL）。
- PowerShell 等价命令（不压缩，适合临时备份）：

```powershell
docker compose exec -T postgres pg_dump -U billhub -d billhub --no-owner --no-privileges > "backups\billhub_$(Get-Date -Format yyyyMMdd_HHmmss).sql"
Get-Content backups\billhub_20261230_120000.sql | docker compose exec -T postgres psql -U billhub -d billhub
```

- 定时备份：Linux / macOS 用 cron：`0 3 * * * cd /path/to/deploy && bash scripts/backup.sh >> backups/backup.log 2>&1`；Windows 用「任务计划程序」每天运行 `bash D:\deploy\scripts\backup.sh`（程序填 Git Bash 的 `bash.exe`）。
- `backups/` 与 `.env` 已在 `.gitignore` 中忽略。

### 可选 HTTPS（Caddy）

```bash
# .env 里设置 BILLHUB_DOMAIN=你的域名、BILLHUB_COOKIE_SECURE=true、BIND_IP=127.0.0.1、FRONTEND_PORT=3000
# 并让 80/443 可从公网访问（防火墙放行 + 路由器端口转发）
docker compose --profile https up -d --build
```

Caddy 读取 `deploy/Caddyfile`，自动为 `BILLHUB_DOMAIN` 申请 / 续期 Let's Encrypt 证书并反代到 `frontend:3000`；证书与配置存在 `billhub-caddy-data` / `billhub-caddy-config` 卷里。本机测试保持 `BILLHUB_DOMAIN=localhost` 时 Caddy 使用自签证书，浏览器会提示不受信任，属正常现象。注意启用 Caddy 后 `FRONTEND_PORT` 不能再占 80（Caddy 需要 80 做 ACME 验证和跳转），并且 `BIND_IP=127.0.0.1` 可避免绕过 Caddy 直接访问 3000。

### 关于已有本地数据（H2 → PostgreSQL）

Docker 部署使用的是全新的 PostgreSQL 库，**不会自动读取本地 `backend/data/` 下的 H2 数据**。目前没有自动迁移工具；如果本地已经导入过账单，最简单的做法是启动容器后在「导入账单」页重新上传原始账单文件（交易、分类、对账、订阅、预算都会重新计算），但**自定义分类 / 规则、手动锁定、已确认订阅、预算设置需要重新配置**。想保留本地 H2 数据继续用，就继续按「快速开始（本地开发）」的方式运行，并按使用手册 7.2 复制 `backend/data/` 备份。

## 路线图

- [x] **W1** 骨架 + 导入管线：微信/支付宝解析、去重、preview/commit、交易列表（游标分页 + 过滤）、Token 鉴权、导入历史
- [x] **W2** 分类与规则引擎：预置两级分类与 128 条种子规则、规则匹配（字段/优先级/方向约束）、分类与规则 CRUD、交易改分类（锁定/解锁重算）、“学成规则”、导入自动分类
- [x] **W2.5** 口径：全额退款（`statusRaw` 含已全额退款）、退款入账按同账户+同商户+剩余可退额+180 天窗口挂原支出（`relatedTxId`）、内部转账不同账户反向同额 ±72h 配对（`transferGroupId`）；手动改 `kind` 锁定（`kindLocked`）、`POST /api/reconcile` 幂等重算
- [x] **W3a** 报表：月度汇总（毛额/退款冲减/净支出/收入/结余）+ 两级分类占比（含未分类）、趋势序列（缺月补零、默认以最新数据月为终点）
- [x] **W4a** 前端基础版：Next.js 15 月度概览 / 交易明细 / 导入账单 / 分类与规则 + `/api` BFF 代理（无 UI 框架与图表库依赖，环形与趋势图自绘 SVG）
- [x] **W3b** 订阅 / 预算：周期扣款识别（weekly/biweekly/monthly/quarterly/yearly + 置信度 + 状态流转）、订阅页（确认/忽略/结束/重新检测）；总预算与一级支出分类预算、`PUT` 整体替换、超限标红提醒（预算页 + 首页预算卡片）
- [x] **W4b** 部署：Docker Compose 一键起 postgres + 后端 + 前端（+ 可选 Caddy HTTPS）、多阶段 Dockerfile、`.env.example`、`scripts/backup.sh` / `restore.sh`（pg_dump + gzip + 保留份数）、README / 使用手册收尾
- [x] **V5 多用户**：`users` / `user_sessions` 表与 BCrypt 密码、随机 token 会话 Cookie、`/api/auth/*` 五个接口；七张业务表加 `user_id` 全链路隔离（越权 404）；每用户独立种子账本；内置 admin 与存量数据自动归属；静态 token 保留为 admin 脚本凭证；前端新增登录/注册页、账号页、登录态守卫与导航用户区
