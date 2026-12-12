# AGENTS.md

本文件是 AI 编码助手在本仓库工作的说明，也是项目开发约定的唯一来源（CLAUDE.md 只引用本文件）。面向人的介绍和快速开始见 README.md。

## 项目概述

在线判题系统（Online Judge）后端。技术栈：**Spring Boot 3.5 + Java 21 + MyBatis-Plus 3.5**（spring-boot3 starter + mybatis-plus-jsqlparser 分页插件，每页最多 100 条兜底，见 `MyBatisPlusConfig`）+ Hutool + Knife4j（OpenAPI 3 + Jakarta）。没有 Spring Security，鉴权用自定义 session + AOP 切面；线上的登录会话（Spring Session）、账号安全的计数和验证码存在 Redis，开发和测试默认不连 Redis。

用户代码在独立的代码沙箱 [my-oj-sandbox](https://github.com/Huangjl-cn/my-oj-sandbox) 中执行，接口约定见 `docs/sandbox-contract.md`。**不要在本后端里运行用户提交的代码。**

## 常用命令

```bash
docker compose -f deploy/docker-compose.dev.yml up -d   # 开发库：MySQL 8.4，root / oj_dev，首次启动只建空库 oj_db（表由 Flyway 建）；另有一个 Redis，只在 redis profile 下连
mvn spring-boot:run          # 本地运行：pom 自动激活 dev profile，127.0.0.1:8102，context-path /api
mvn test                     # 全部测试，不依赖数据库、沙箱和 Redis
mvn test -Dtest=类名          # 单个测试类
mvn clean package            # 构建，产物 target/my-oj.jar
```

- 前置条件：JDK 21、Maven 3.6.3+。clone 后不需要任何配置文件。
- 在 IDE 里运行 `MainApplication` 时加 VM 参数 `-Dspring.profiles.active=dev`。
- 接口文档（仅 dev）：`http://localhost:8102/api/doc.html`。
- **数据库结构**由 Flyway 管，表结构的唯一来源是 `src/main/resources/db/migration/`：`V1__init.sql` 是 Flyway 接管前的全部表，之后每次改表加一个新版本（`V2__question_review.sql`、`V3__hint_levels.sql`……）。后端启动时按版本号执行还没执行过的，记录在 `flyway_schema_history`；已经有表、但没有记录的库（接管前建的）把现有结构记为第 1 版（`baseline-on-migrate`）。
  - 要读写数据、靠 SQL 写不出来的迁移用 Java 写，放在 `src/main/java/db/migration/`（例如 `V5__starter_code_stdin`：把没人改过的初始代码换成标准输入的新模板，判断用冻结在旁边的旧生成逻辑 `LegacyArgsStarterCode`；`V8__cpp_starter_oj_io` 同样把没人改过的 C++ 初始代码换成用判题读写库的模板，旧逻辑冻结在 `LegacyJsonCppStarterCode`；`V9__cpp_starter_using_std` 再换成带 `using namespace std` 的，冻结在 `LegacyStdCppStarterCode`）。冻结的生成逻辑里按值类型的 `switch` 都有 `default`：之后加的类型不会出现在当时的模板里，加类型时不用改它们。
  - **执行过的版本不能再改**（校验值对不上会拒绝启动），要调整就再加一个版本；MySQL 的表结构变更不能回滚，迁移失败时后端起不来、部署脚本会切回上一版，修好后再部署。新加的列要有默认值，让切回的旧版本照常能跑。
  - 开发用管理员 admin / 12345678 在 `db/dev/R__dev_admin.sql`，只在 dev 下执行（`application-dev.yml` 多加了这个目录），只在 user 表为空时插入；线上没有默认管理员。它存的是老的 MD5 摘要，第一次登录时换成 BCrypt。
  - 测试不连数据库，`application-test.yml` 关掉了 Flyway。

## 架构

经典分层：controller → service → mapper；`model/` 下分 entity / dto / vo / enums；`common/` 统一返回（BaseResponse + ResultUtils + ErrorCode）；`exception/` 全局异常（BusinessException + GlobalExceptionHandler）；`aop/` 请求日志和权限切面。

### 判题模块（`judge/`）

1. **提交即入队 + 有界调度**：`QuestionSubmitServiceImpl.doQuestionSubmit` 校验语言和题目、检查上限（每人同时在排队或判题的最多 `judge.submit.max-active` 个、每分钟最多 `judge.submit.per-minute` 次，默认 2、10，超了 `SUBMIT_RATE_LIMITED` 42930），写入 WAITING 记录后直接返回提交 ID——`question_submit` 表就是队列（WAITING 按 id 升序即提交顺序，雪花 id 单调递增），事务提交后发 `SubmissionQueuedEvent`。`judge/queue/JudgeTaskDispatcher` 在自己的线程里派发：收到新提交、有名额空出来时立刻派，另外每 `judge.queue.poll-interval-ms`（默认 1s）兜底查一次（多实例、通知丢了、重启后遗留的 WAITING）。派发时在调度线程里领取（`claimWaitingSubmission`：`WAITING → RUNNING`、`judgeAttempts + 1`，一条条件 SQL），再交给判题线程，同一条不会派两次。同时在用沙箱的名额由 `SandboxSlots`（`judge.queue.concurrency`，默认 2，和标程运行共用，公平信号量）控制：沙箱和后端在同一台 2 核机器上，再多不会更快，还会让用户代码的墙钟时间变长、被误判超时。判题线程是固定数量的平台线程（`judgeExecutor`）：判题长时间阻塞在等沙箱的 HTTP 响应上，JDK 21 的 HttpURLConnection 里有 `synchronized`，虚拟线程会占住载体线程，把推送这些虚拟线程上的活卡住。轮询和排队计数依赖 `idx_status_id (status, id)` 索引。排队人数通过 `/question/question_submit/queue/status` 查询（`aheadCount` = 前方 WAITING 数，`queueLength` = 队列总长，与实际派发顺序一致；登录即可访问；Long 字段序列化为字符串）：状态按主键只取 id 和 status，人数用调度器每轮记在内存里的排队快照算（`JudgeQueueStatus`，最多记 2000 条 id 和提交人，再多只算总数），不再 COUNT 提交表。判题进度推给提交人（推送 `judge`，data 同排队状态）：领取时推「开始判」、`finish` 里推「判完」（事务提交后），快照里位置变了的（前面有人开始判了、退回排队的）推新的位置；队尾来了新提交不推前面的人。页面收到推送马上查一次，平时只慢慢轮询兜底（3、5、10 秒，见前端仓库）。快照和推送只适用于单实例。
2. **编排**：`JudgeServiceImpl.judgeClaimed` 判一个已经领取的提交，返回结局（`JudgeOutcome`），不抛异常：`runJudgePipeline` 调用沙箱、构建上下文、调用 `JudgeManager.applyStrategy` 并回写结果，成功时 `RUNNING → SUCCEED`。**沙箱没给出结果**（连不上、超时、HTTP 不是 200、响应读不懂、沙箱报系统错误，`RemoteCodeSandbox` 抛 `SandboxUnavailableException`）时提交退回排队（`REQUEUED`；退回之前先发 `SandboxFailedEvent` 让调度器马上暂停，免得这中间空出来的名额又把它领走），调度器暂停派发 2 秒，之后先探活（`JudgeService.sandboxAvailable` → 沙箱的 `/health`），不通就每 2 秒再探、不领取提交（以前直接拿排在最前面的提交去试，沙箱重启的几秒里同一个提交就被试满次数判了系统错误），通了再只派一个试试（出事之前就派出去的判题判成了不算沙箱恢复：503 这类故障只拒新请求），还不行就 4、8……最多 60 秒；派满 `judge.queue.max-attempts`（默认 3）次还没结果的判系统错误（`GAVE_UP`）。后端自己出错（题目没了、没有用例、任何 `Throwable`，包括栈溢出）时 `RUNNING → FAILED`（`FAILED`，不暂停）。`processSubmission` 是「领取 + judgeClaimed」，领取失败返回 `SKIPPED`。多实例部署时重复派发靠原子领取收敛，不会重复判题。
3. **崩溃恢复（at-least-once）**：启动后首轮派发自动续判遗留的 WAITING 记录；每 60s 把 RUNNING 超过 `judge.queue.stale-running-minutes`（默认 10 分钟，必须远大于判题最长耗时）的记录重置回 WAITING 重判；派满次数的判系统错误，不再每隔几分钟重判一次（判它会把后端弄挂的提交也就最多挂这么几次）。派发次数存在 `question_submit.judgeAttempts`（`V19__judge_attempts.sql`）。
4. **沙箱**（工厂 + 代理模式）：`CodeSandboxFactory` 按 `codesandbox.type` 创建实现，`CodeSandboxProxy` 包一层，在 DEBUG 级别记录完整的请求和响应。两个实现：
   - `RemoteCodeSandbox`：调用真实沙箱的 `/executeCode`，所有语言走同一个接口；每个请求用 ECDSA 签名（`SandboxAuthSigner`，协议见 `docs/sandbox-auth/README.md`）；
   - `ExampleCodeSandbox`：本地模拟，不联网，判题结果是假的，只用于跑通流程。
5. **策略**（策略模式 + 模板方法）：`AbstractJudgeStrategy.evaluate` 统一处理执行错误和资源限制（运行出错、超时、内存超限、输出超限时，在结论后写上沙箱停在第几个用例和它的输入，再接沙箱的诊断，格式和答案错误一样，大内容只给开头）；`JudgeManager` 用语言枚举注册表选择策略，再由共享的 `JudgeOutputComparator` 解析模板输出的 JSON 并按声明的类型比较。C++ 使用题目的基准限制，Go 额外 16 MB，Java 额外 64 MB / 2000 ms，Python 额外 32 MB / 2000 ms，JavaScript 额外 64 MB / 1000 ms（Node 空程序就要 50 MB 左右）。时间补偿也加在交给沙箱的 CPU 时间上限里（`JudgeStrategy.timeLimitWithAllowance`，判题请求的 `timeLimit`）；内存补偿加在用户代码容器的内存上限里（`JudgeManager.sandboxMemoryLimit`，判题请求的 `memoryLimit`，KB，夹在 64MB 到 256MB 之间：两个判题容器一起吃满也不能把同一台机器上的 MySQL、后端挤掉），判内存超限仍按沙箱测到的峰值。沙箱返回的时间是 CPU 时间、内存是常驻内存峰值。
6. **用例**：题目的 `judgeCase` 只存输入参数定义和输出类型；用例在 `question_judge_case` 表，一行一个，存**原文**：`input` 就是程序的标准输入（一个参数一行，每个值写成 JSON，字符串带引号），`expectedOutput` 是一个 JSON 值。判题时 `input` 加上末尾换行就是程序的标准输入。判题请求只带它的指纹（用例表的生成列 `stdinHash`，`V25__judge_case_stdin_hash.sql`，MySQL 每次写 `input` 时自动算，不会和内容对不上），走沙箱的 v2 接口，沙箱按指纹在磁盘上缓存输入；沙箱回 409 说缺哪些才取原文补发，回 404（旧沙箱）就带上全部原文走 v1（`RemoteCodeSandbox`，规则见 `docs/sandbox-contract.md`）。所以判题时不读输入（`QuestionJudgeCaseService.listForJudge`），`JudgeTestCase.input()` 用到时才取（`inputOf`：补发、在结果里给出错用例的输入）。请求用 Jackson 直接写成 UTF-8 字节再签名、发送，不先拼成字符串；`expectedOutput` 在比较到这个用例时才读成 JSON（`JudgeTestCase.expectedOutput()`，200 个用例、每个 1MB 时一开始全部解析要占几百 MB）；各语言的初始代码模板（`QuestionStarterCodeDefaults`）按行读（C++ 用沙箱镜像里的判题读写库 `oj::read` / `oj::write`，不再 include nlohmann/json）。链表 `LINKED_LIST`、二叉树 `BINARY_TREE` 在用例里和 LeetCode 一样写成数组（二叉树按层序、空位写 `null`），各语言用沙箱镜像里判题读写库的 `ListNode` / `TreeNode` 和数组互相转换；校验规则见 `docs/frontend/judge-cases.md`，判题时二叉树去掉末尾的 `null` 再比。沙箱只把输入交给程序并返回 stdout，不理解 OJ 的值类型，也不接收预期答案。

### 出题：用例和标程（`QuestionJudgeCaseServiceImpl`、`StandardRunService`，前端对接见 `docs/frontend/judge-cases.md`）

- **保存**：题目的 add / edit / update 请求带 `judgeCases`（全部用例，按顺序）。已保存且没改的用例只带 `id`，改了的带内容，新的不带 `id`，列表里没有的旧用例删掉；`QuestionJudgeCaseService.plan` 先把每个用例检查一遍（行数等于参数个数、每行和预期输出的类型，`JudgeCaseDataService.checkInputText` / `checkValueText` 边读边查，不建整棵树），算出增删改，任何一个不合格整次保存都不动；`apply` 在题目的事务里执行。改了参数定义时必须一起传用例，没改内容的旧用例从库里取出来按新定义再查一遍。
- **题面和题解**：各最多 2 万字（`QuestionServiceImpl.MAX_TEXT_LENGTH`）。两列是 `TEXT`（65535 字节），全是中文也存得下；题解会原样放进鸭鸭的系统提示词，再放宽要考虑上下文占用，超过 2.1 万中文字还得先把列改成 `MEDIUMTEXT`。
- **上限**：一道题最多 200 个用例；单个输入 8MB，单个预期输出 1MB（沙箱每个用例的输出上限），全部加起来 16MB（每次判题都把全部输入发给沙箱）。nginx 的请求体上限要比 16MB 大。
- **编辑页**：`/question/get` 的 `judgeCases` 里，2 万字符以内的内容带全文，更长的只带开头 200 个字符和字节数（SQL 里截，不读全文到后端）；全文用 `GET /question/judge-case/get` 单独取。
- **标程**：题目表 `standardLanguage` / `standardCode`，只给作者和管理员看（`QuestionVO` 不带）。`POST /question/judge-case/standard-run` 用标程跑用例：`generate` 生成预期输出，`verify` 和已有的预期输出核对；用例可以是页面上还没保存的（带内容），已保存没改的只带 `id`。任务在内存里排队（单线程，同时只跑一个；每人同时只能有一个没跑完的，全站排着的最多 3 个，超了 42930），每批交给沙箱前先占一个沙箱名额（`SandboxSlots`，和判题共用、先来先得），每批最多 5 个用例或 4MB 输入交给沙箱，某个用例出错就从下一个继续；页面用 `GET /question/judge-case/standard-run/get?from=` 轮询，只拿新结果。任务半小时后丢掉，跑完、结果全给了页面 1 分钟后也丢掉（生成的预期输出可能有十几 MB），后端重启就没了。

### 提交归档与统计（`QuestionSubmitServiceImpl` + `QuestionSubmitMapper.xml`）

为什么这样建表、建索引，改造前后量了多少，见 `docs/database-performance.md`。

1. **全部提交视图** `list/page`：请求用独立的 `QuestionSubmitArchiveQueryRequest`（不继承 PageRequest，sortOrder 默认 descend；`my/list/page` 使用的 `QuestionSubmitQueryRequest` 保持不动）。`judgeResult` / `sortField` / `sortOrder` 走白名单校验（非法抛 PARAMS_ERROR）；判题结果语义的唯一来源是 `JudgeResultEnum`（含 SQL 片段常量：通过 `accepted = 1`、没通过 `accepted = 0`、判题中 `status IN (0, 1)`；和 `from(status, message)` 派生）。**分两段**：先只查这一页的 id（`select("id")`，计数和排序只读索引），再按 id 取整行（`listInOrder`）。排序通过 `wrapper.last("ORDER BY ...")` 整体拼接：按提交时间排就是按 id 排（雪花 id 和提交时间同序），按用时 / 内存排用 `timeMs` / `memoryKb`，缺失指标排在最后，同值按 id 倒序。响应平铺 questionTitle / questionTags / userName / userAvatar 和派生的 judgeResult，题目（只取 id、标题、标签）和用户摘要批量预取（不要改回 N+1）。
2. **按题聚合视图** `group/page`：**分两段**。XML 里的 `selectQuestionGroupPage` 按题 `GROUP BY`，只出最近一次提交的 id（`MAX(id)`）和 `MIN(timeMs)` / `MIN(memoryKb)`，排序分页（只读 `idx_question_result`）；服务层再按 id 取这一页的提交和题目（`fillGroupRows`）。不要改回窗口函数带着代码、判题信息排整张表。total 是题目数（`setSearchCount(false)` + 显式 `countQuestionGroup`）；bestTime / bestMemory 分别独立取最小值（可能来自不同提交），统计范围随 `judgeResult` 等筛选变化，没有有效指标的行自动排除，null 排在最后。
3. **指标击败率** `rank`：对比人群是同题、同语言、仅 Accepted（`accepted = 1`，`idx_question_result` 上的一段范围，只读索引）、含本人；"超过"按指标 `>=` 本次提交计（持平计入，首次通过为 1/1 = 100%）。只返回 Total / Beaten 计数，比例由前端计算。
4. **学习统计** `progress/stats`（`getMyLearningStats`）：各标签的题目数 / 已通过 / 做过没通过（`QuestionStats.buildTagProgress`，难度标签不算）、各语言的提交次数和通过题数、最近第一次通过的 10 道题、一次通过的题数和最近 6 道、最近一年一天里各小时的提交次数（`selectUserHourCounts`）、判完的提交按结果分的次数（`selectUserVerdictCounts` 按 `verdict` 列分组）、最常卡住的标签（`QuestionStats.buildTagAttempts`：已通过的题平均第几次才过，通过不到 2 道的标签不算）。做题进度、通过了哪些题、好友的通过数（`selectUserQuestionProgress`、`selectSolvedCounts`）和「第一次通过是哪次、第几次」（`selectUserFirstAccepted`）都查 `user_question_status`，还在排队、判题中的照旧从提交表取（走 `idx_status_id`）；按天、按小时、按语言、按结果的次数只读 `idx_user_stats`。题目（id、title、tags）只查一次。按难度的进度（`progress/my`）和做题日历（`progress/calendar`）是另外的接口，不重复返回。
5. **结果真列和每人每题状态**（`V21__submit_result_columns.sql`，已有数据由 Java 迁移 `V22__backfill_submit_results` 按主键每批 500 条回填，判定规则冻结在迁移里）：`question_submit` 的 `accepted`（1 / 0）、`timeMs`、`memoryKb`、`verdict`（`Verdict` 的名字）在判完时由 `SubmitResult` 按状态和判题信息算好、和状态一起写（通过 = 已判完而且消息逐字是 `Accepted`，和 `JudgeResultEnum.from`、前端一样；结果分类同 `VerdictClassifier`；判题失败一律系统错误、没有用时内存），排队、判题中的是 null。`user_question_status`（主键 userId + questionId）记通过过没有、第一次通过的提交和时间、第几次才过（按 id 数这道题这个人没删的提交），判完时在同一个事务里用一条 upsert 更新（`UserQuestionStatusMapper.recordJudged`：后交的先判完也取 id 更小的那次，通过过的不会变回没通过）。索引（`V23__submit_covering_indexes.sql`，覆盖索引：查询都带 `isDelete = 0`，列不全就要回表读带代码的整行）：`idx_question_result (questionId, language, accepted, isDelete, timeMs, memoryKb)` 给击败率、按题目看、公开提交的计数和排序；`idx_user_stats (userId, isDelete, createTime, accepted, verdict, language, questionId)` 给日历、学习统计、我的提交按时间翻页。加查询时照着这两个索引的列写，改了列要看 EXPLAIN 是不是还只读索引。
6. **SQL 前提**：列表和统计的 SQL 不读 `judgeInfo`，只用结果列；`judgeInfo` 仍永远是合法 JSON（WAITING 行写 `"{}"`，见 `doQuestionSubmit`），`SubmitResult` 和前端依赖这一点；自定义 SQL 的列名直接用 camelCase（因为 `map-underscore-to-camel-case: false`）；`user_question_status` 的 upsert 用了行别名（`INSERT … AS j (…)`），要 MySQL 8.0.19+。

### 题目审核（`QuestionServiceImpl`，接口 `/question/review`）

- `question.reviewStatus`：0 待审核 / 1 已通过 / 2 未通过（`QuestionReviewStatusEnum`），`reviewMessage` 是驳回理由，`reviewerId` / `reviewTime` 记谁什么时候审的。管理员发的题直接通过（`initReview`），其他人发的待审核。
- **可见范围**：已通过的所有人可见，其余只有作者和管理员可见（`isVisibleTo`）。按 id 取题凡是面向用户的（题目详情、题解、初始代码、提交、鸭鸭、加进题单、挂笔记）都走 `getVisibleQuestion`，看不到的当作不存在（NOT_FOUND）。列表和统计在查询里只取已通过的：题库列表、标签、做题进度、学习统计、公开提交（`list/page` 的 `notInSql`、`group/page` 的 JOIN）；题单的 `selectActiveItems` 带 `viewerId`，别人没通过的题不显示。
- **题库列表和标签**：`/question/list/page/vo`、`/my/list/page/vo` 只取 `QuestionService.LIST_COLUMNS`（id、作者、标题、标签、提交数、通过数、审核状态和理由、时间），不读题面、题解、用例定义、标程，`QuestionVO` 里这些是 null；管理员的 `/list/page` 要数外链图片，照旧整行。`/question/tags`（`listTagStats`）存在内存里，加题、改题（`create/updateQuestionWithStarterCodes`）、删题、审核时 `clearTagStats` 清掉（在事务里提交后再清一次；算到一半被清过的不存），10 分钟兜底过期；只适用于单实例。
- **改题**（`reviewAfterEdit`）：作者改已通过的题，改了标题、题面、答案、判题配置、参数定义、用例（内容、个数、顺序）或初始代码就回到待审核（只改标签、标程不用）；待审核、没通过的改了就（重新）提交。管理员改不影响。
- **审核**：`POST /question/review`（管理员）通过或驳回（驳回要理由，200 字以内；已通过的也能驳回，相当于下架），用 `UpdateWrapper` 写，不改 `updateTime`；`GET /question/review/count` 是待审核数。审完通知作者（通过 / 没通过 / 下架，见「通知」；管理员审自己的题、再通过已通过的题不发）。前端对接见 `docs/frontend/question-review.md`。

### 题单和收藏（`QuestionListServiceImpl`，接口 `/question_list/*`）

- 表 `question_list`（type：favorite 我的收藏 / custom 自建 / official 官方）和 `question_list_item`（同一题单里题目唯一，按 `sortOrder` 排，删题直接删行）。
- 「我的收藏」每人一个，第一次用到时建；`uniqueKey = favorite:<userId>` 的唯一索引保证并发下也只有一个（`DuplicateKeyException` 时重新读）。收藏不能改名、不能删。
- 权限：收藏和自建题单只有本人能改；本人和分享给了的好友能看（好友只读，别人的收藏叫「某某的收藏」），其他人当作不存在（NOT_FOUND）；官方题单所有登录用户能看，只有管理员能建能改。能看的题单都能复制成自己的（`/question_list/copy`，算进 50 个的上限）。
- 已删除的题不显示也不计数：查题单里的题统一走 `selectActiveItems`（JOIN 未删除的题）。卡片上的题目数和已通过数（`listSolvedQuestionIds`）对所有题单一次查出，不逐个查。
- 限制：每人 50 个自建题单，每个题单 500 道题（收藏 2000）；标题 40 字、简介 200 字。改名用 `UpdateWrapper.set` 写入，简介清空时写成 null（`updateById` 会跳过 null 字段）。

### 笔记（`NoteServiceImpl`，接口 `/note/*`）

- 表 `note`：`questionId` 可空（自由笔记），一道题可以有多篇；只有作者能改；作者和分享给了的好友能看（`isVisibleTo`，好友打开是只读的，`NoteVO.readOnly` 带作者），其他人当作不存在（NOT_FOUND）。
- 保存带版本号：`UpdateWrapper` 条件里带 `version`，`setSql("version = version + 1")`；没更新到时再查一次，区分「不存在」和「在别处改过了」（`ErrorCode.CONFLICT_ERROR` 40900）。
- 列表按 `updateTime` 倒序，只取 `LEFT(content, 800)`：`NoteSnippets.plain` 做纯文字摘要（图片只留说明，说明后面 Obsidian 写法的大小 `|300` 去掉），`NoteSnippets.excerpt` 做卡片墙用的 Markdown 片段（约 600 字，整行截断，截进代码块就补上结尾）。关键词在标题和正文里 LIKE，`escapeLike` 让 `%`、`_` 按普通字符找；`linked` 只看挂题的 / 自由的，`tag` 按挂的题的标签筛（`tags LIKE '%"标签"%'`，参数绑定）。`/note/overview` 给总数、挂题和自由的篇数、笔记最多的标签。
- 自由笔记没有题目：取题目信息用 `questionOf`（`Map.of()` 不能用 null 查）。
- 限制：每人 2000 篇，标题 80 字，正文 10 万字；挂题时默认标题「题目名 笔记」，否则「未命名笔记」。

### 图片（`image/` + `ImageServiceImpl`，接口 `/image/*`、`/setting/image-limits`）

前端对接见 `docs/frontend/images.md`。

- **存储**（`ImageStorage`，按 `image.storage` 选）：线上 `oss`（`OssImageStorage`，北京内网地址，RAM 子账号只能读写 `myoj-img`，AccessKey 来自 `OSS_ACCESS_KEY_ID` / `OSS_ACCESS_KEY_SECRET`，缺了启动失败）；开发 `local`（`LocalImageStorage`，目录 `IMAGE_LOCAL_DIR`，默认系统临时目录下的 `my-oj/images`，不连线上 OSS）。
- **文件名**（`ImageKeys`）：`<pub|check>/<question|note|avatar|feedback|chat>/<年>/<月>/<32 位随机>.<png|jpg|gif|webp>`，页面地址是 `/img/` 加文件名。第一段 `pub` 读取不检查，`check` 每次读取都检查；格式之外的地址一律不认，所以认出来的文件名可以直接拼路径。
- **看图**：线上后端不碰图片内容，nginx 直接从 OSS 内网取（前端仓库 `nginx.conf`）：`/img/pub/` 直接转发，`/img/check/` 先 `auth_request` 问 `GET /image/auth`（头 `X-Original-URI`，能看 204、不能看 403）。Bucket 私有，授权策略只允许服务器所在的 VPC 匿名读单个文件：外网读不到，谁都列不出文件。开发环境 `image.serve-raw=true`，由后端的 `/image/raw/**` 提供（Vite 把 `/img/` 转过来），线上关掉。
- **谁能看 check 下的图**（`canView`）：上传的人；或者看图的人能看到某篇**上传者自己的**、用着这张图的笔记（`NoteService.isVisibleTo`：作者，或分享给了他而且还是好友）或题目（`QuestionService.isVisibleTo`：已通过所有人，待审核、没通过的作者和管理员）；反馈截图还有管理员（见「题目反馈」）；聊天图见「好友和聊天」的「图片」。别人把地址抄进自己的内容不会让图对更多人可见。看图时没有会话就不新建会话。每张图都问一次，所以只查要用的列：图片取 id 和上传者，笔记 `getForVisibility` 只取 id 和作者（不读最多 10 万字的正文），题目只取 id、作者、审核状态，反馈截图只问有没有这一行，聊天图只取消息和会话里要用的列；结果不缓存，删好友、下架要马上生效。
- **上传**（`POST /image/upload`，`purpose` 为 `question` / `note` / `avatar` / `feedback` / `chat`）：Spring 先把文件写到磁盘临时文件（`file-size-threshold: 0`），`ImageSniffer` 只读文件头认 PNG / JPEG / GIF / WebP 和宽高（不认 SVG），单边不超过 16384、像素不超过 2500 万，再边读边写进存储，不把图片读进内存。系统上限 10MB（`image.hard-max-bytes`，和 `spring.servlet.multipart.max-file-size` 一致），管理员也受它限制。头像和管理员传的题目图放 `pub`，其他人的题目图（审核通过前只有作者和管理员能看）、所有笔记图、题目反馈的截图和聊天图放 `check`。头像由页面裁成 512×512（以前是 256）的 WebP 再传，后端只收不超过 1024×1024、512KB 的非 GIF 图（管理员也一样）。
- **限额**（只管普通用户，管理员不限）：单张、单张 GIF、每天张数、空间，存在 `system_setting` 表的 `image.limits`（JSON），管理员在网站上改（`/setting/image-limits`），`SystemSettingServiceImpl` 在内存里留一份、改了立刻生效；默认 2MB / 3MB / 50 张 / 200MB，每天张数或空间设成 0 就是不让传。管理员还能给某个人单独设（`user_image_limit` 表，`UserImageLimitService`）：每一项为空就用默认限额，全部为空等于恢复默认，范围和默认限额一样（`ImageLimitRules`），不能给管理员设；上传和 `/image/usage` 都按 `getLimits(userId)` 算，删用户时一起删掉。空间只算正在被内容用着的图，不算聊天图（会自己过期；传聊天图也不查空间，只查单张大小和每天张数）。超限返回 `IMAGE_LIMIT_ERROR`（40030）。`GET /image/usage` 返回自己的用量和限额。
- **引用**（`image_ref`，`ImageRefService`）：保存笔记（`NoteService` 的新建和保存，鸭鸭写入的也走这里）和题目（`createQuestionWithStarterCodes` / `updateQuestionWithStarterCodes`，题面和题解一起算）时，按正文里的本站图片地址重写这篇内容的引用；删笔记、删题时清掉；正文里的聊天图不记引用（不然传成聊天图、抄进笔记就能不占空间一直留着）。聊天图的引用是 `chat` + 消息 id（`ChatImages`）。头像的引用是 `avatar` + 用户 id，在 `UserController` 改资料（自己改、管理员改）时按 `userAvatar` 重写、删用户时清掉；换下来的头像没人用了，照常被清理。
- **清理**：`ImageCleanupJob` 每天 4:30（`image.cleanup.cron`）通过 `ImageCleanupRunner` 删「上传超过 `grace-days`（7）天、又没有任何引用」的图，每次最多 `batch-size`（500）张；删之前先去掉过期的聊天图的引用（`ChatImages.expireRefs`，出错只记日志），这些图同一次就删掉。Runner 保证同一时间只跑一个，并放在虚拟线程里跑：定时任务和判题调度共用一个线程，一张张删 OSS 文件不能占着它。每次清理在 `image_cleanup_run` 记一行（定时还是手动、删了几张、腾出多少、失败几张、有没有剩下），记录留 180 天；服务重启时停在「进行中」的记录显示为「中断」。删除是真删（Bucket 没开版本控制），删不掉的下次再删。
- **头像**（`user.userAvatar`）：预设头像的标识（`avatar_` 开头，图在前端），或用户自己传的头像 `/img/pub/avatar/…`。`ImageService.checkAvatar` 在新增用户、管理员改用户、自己改资料时检查：别人传的图、其他用途的图、外站地址都不认（「头像无效」），新增用户只能用预设头像；带域名或 `?` 的存成 `/img/…`。管理员删掉一张头像图时，用着它的用户 `userAvatar` 置空（前端显示默认头像）。
- **管理员**：`GET /image/admin/overview`（总数、在用、下次清理会删的、还在保留期的、下次清理时间）、`GET /image/admin/cleanup/list`（最近 30 次）、`POST /image/admin/cleanup/run`（立即清理，已经在清理时返回 40000）、`POST /image/admin/delete`（按地址立刻删一张图，连引用一起，不等清理）、`GET /image/admin/limit/list` / `POST /image/admin/limit/update` / `POST /image/admin/limit/delete`（单独设了限额的人，带他们用了多少空间；设、恢复默认）。

### 好友和聊天（`chat/`、`realtime/` + `FriendServiceImpl` / `ChatServiceImpl`，接口 `/friend/*`、`/chat/*`、`/realtime/stream`）

前端对接见 `docs/frontend/chat.md`。

- **表**（`V12__social.sql`）：`friend_request`（`pendingKey = from:to` 只在待处理时有值，唯一索引保证一对人同时只有一条待处理的申请）、`friendship`（一对好友两行，各自的备注）、`user_block`、`chat_conversation`（一对人一个，`userLow < userHigh` 唯一）、`chat_member`（每人自己的已读位置、删除到哪、隐藏、置顶、免打扰、`hasSent`、`greetTime`；`doneId` 见下面「完成」，`V18__notification.sql`）、`chat_message`（雪花 id 即顺序；`senderId + clientId` 唯一，页面重发不存两条）；`user.messagePermission`（`all` / `friends`）。
- **依赖方向**：`RelationService` 只读好友、黑名单、待处理的申请；`ChatService` 和 `FriendService` 都用它，`FriendService` 再调 `ChatService`（加系统提示、重置打招呼），不要反过来，否则循环依赖。
- **陌生人规则**（`ChatRules`，纯逻辑）：按「我和对方在这个会话里发没发过消息」算状态（friend / open / waiting / request / new / blocked / gone）；不是好友时各能先发一条，对方回复后能接着聊；对方设了只收好友就不能先发；24 小时内先打招呼的人数有上限（`chat_member.greetTime`）。删好友、拉黑时 `resetGreetings` 清掉两边的 `hasSent`。
- **好友**：申请不带附言；对方也申请过我就直接成为好友；过期 7 天、忽略后冷却 3 天（不告诉申请人）、24 小时内申请数有上限。通过时两边各插一行好友关系，在会话里加一条系统提示「你们已经是好友了」。删好友、拉黑不通知对方，聊天记录留着。删用户时 `FriendService.removeUser` 清掉他的好友、申请、黑名单和他那边的会话（别人的会话显示「已注销」）。
- **未读**（`/chat/unread`，侧栏红点；会话列表的 `unread` 同一套）：先用会话的 `lastMessageId` 挑出最后一条在我读到、删除到的位置之后的会话，再按每个会话自己的范围数（`selectUnreadCounts`：`(conversationId = ? AND id > ?) OR …`，走 `idx_conversation_id`，不沿着历史消息扫）；`/chat/unread` 不拼整个会话列表，只有我没发过言、有未读的会话才查对方算是不是陌生人消息。页面在本地加减未读，只在重连、会话变了时来拉。
- **消息**：最多 2000 字；`ChatRateLimiter` 每人每分钟 30 条（内存计数，单实例内有效，按 kind 分开计数，超了 `CHAT_RATE_LIMITED` 42910）；`SensitiveWordFilter`（Hutool DFA，词表 `resources/chat/sensitive-words.txt`）把命中的字换成 `*`；2 分钟内可撤回（清空正文、删掉回应）；`ChatMessage.content` 和 `ChatSendRequest.content` 不进日志。会话列表的状态、未读、最后一条按看的人一次算出（查询次数固定，`selectUnreadCounts` 一条 SQL 数有未读的会话）。
- **完成**（像飞书，`/chat/conversation/update` 的 `done`）：标为完成时 `doneId` 记下当时的最后一条消息（还没有消息记 1）并读完；`ConversationVO.done = doneId > 0 && lastMessageId <= doneId`，所以来了新消息（谁发的、系统提示都算）自动回到列表，不用再写库。完成的会话照样在列表接口里，页面分开放、搜索也搜得到；`openConversation`（主动去聊）把 `doneId` 清零。删除会话（`hidden` + `clearedId`）是另一回事。
- **实时推送**（`RealtimeHub`）：`GET /realtime/stream` 用 `SseEmitter`，连接按用户记在内存里（每人最多 5 条，多了关掉最早的；连接时长 25～35 分钟随机，到时浏览器重连，`ready` 里让浏览器隔 2～5 秒的随机时间重连：同时连上的页面不会一起断、一起重连）；连上先发 `ready`，没登录发 `denied` 就结束。`publish` 在事务里调用时等提交后再推；发送和心跳（25 秒一行注释）都在虚拟线程上，慢连接不拖别人，同一条连接上的事件排队按顺序发。推送只是提醒，页面收到 `ready` 后自己补拉，所以推丢了不丢数据。**没漏就不补拉**：每个事件的 id 是「启动标识-序号」（序号每人一个，推的时候这人没连接也加一），重连时浏览器带回收到的最后一个 id（`Last-Event-ID` 头或 `lastEventId` 参数），启动标识和序号都对得上，`ready` 的 `resumed` 就是 true，页面什么都不拉。**只适用于单实例**：多实例要改成经 Redis 发布订阅转发。nginx 的 `/api/realtime/` 不缓冲、读超时 1 小时（前端仓库 `nginx.conf`）。
- **找人**：`/friend/search` 只认完整账号；`/user/list/page/vo` 要登录，且不能按账号、第三方 id 查（账号不公开，免得被一个个试出来）。用户卡片 `/user/card` 带通过题数（`QuestionSubmitService.countSolvedByUsers`，只算题库里的题）和与我的关系，不含账号。
- **图片**（`ChatImages`，只用 mapper，图片和聊天的 service 都用它）：`type = image`，`content` 是 `{"url","width","height"}`（JSON），VO 里放在 `image`、`content` 不给。先用 `purpose=chat` 上传，再用 `/chat/message/send` 的 `image` 发（只认自己传的聊天图，`requireOwnImage`），规则同 OJ 表情（`grantsAccess = false`）；发出后记引用 `chat` + 消息 id，撤回、管理员删消息时去掉。会话里的两个人能看（`isVisibleTo`，只认上传者自己发的那条消息），发出 `chat.image-retention-days`（30）天后谁都看不到：列表里（`withCards`）`expired = true`、`url` 为空；管理员能看有人举报过的会话里的图。每天清理图片前去掉过期的引用（`ImageRefMapper.selectExpiredChatRefIds`：消息早于 30 天或已经没了，而且没有还没处理的举报），文件同一次删掉。
- **表情**（`V14__chat_reaction_report_home.sql`）：表情面板在前端，表情就是文字里的字符。OJ 表情是 `type = sticker` 的消息，`content` 是 `ChatStickers` 里的标识（图在前端，两边的标识要一致），规则和公开卡片一样（`deliver` 的 `grantsAccess = false`）。表情回应存在 `chat_reaction`（`(messageId, userId)` 唯一，每人一个，换表情就改那行），只收 `ChatEmoji.isEmoji` 认的（Java 21 的 `Character.isEmoji` 等）；好友和 `open` 的陌生人才能回应（`ChatRules.reactionRefusal`），取消随时可以；每人每分钟 60 次（`ChatRateLimiter.REACTION`）。消息列表的回应按页一次查出（`withCards` 里的 `reactionsOf`），变了推 `reaction` 给两边。

### 在线状态（`PresenceServiceImpl`，接口 `/friend/presence`，推送 `presence`）

前端对接见 `docs/frontend/chat.md`「在线状态」。表结构 `V16__online_status.sql`：`user.lastSeenTime`（上线、下线时写，迁移时先用 `lastLoginTime` 填上）、`user.showOnline`（默认 1）。

- **在线 = 有推送连接**：`RealtimeHub` 在一个人第一条连接连上、最后一条断开时通知 `ConnectionListener`（`PresenceServiceImpl` 启动时登记自己）。断开后等 `realtime.offline-grace-seconds`（60 秒）还没连回来才算下线：刷新页面、30 分钟一次的到时重连都会先断一下。在线的人记在内存里，只适用于单实例；停机时把还在线的人的 `lastSeenTime` 一起写一次，停机关连接不算下线。
- **谁看得到**：只有好友，而且两个人都开着 `showOnline`（关了的人别人看不到他，他也看不到别人）。只给「在线」或「最近哪天来过」（`lastSeenDays`，按日历算，超过 30 天不给），不给具体时间。
- **推送**：上线、下线时写 `lastSeenTime`（不改 `updateTime`），推 `presence` 给开着网站、也开着 `showOnline` 的好友。改开关（`/user/update/my` 的 `showOnline`）时 `settingChanged`：告诉这些好友他现在的状态或「看不到了」（`online` 为空），他自己的其他标签页重新拉。写库和推送在虚拟线程上做，不占连接的线程。

### 分享（`ShareServiceImpl` / `ChatCardServiceImpl` / `ContentShareService`，接口 `/share/*`、`/chat/shared`）

前端对接见 `docs/frontend/chat.md`「分享」。

- **卡片消息**（`V13__share.sql`）：`chat_message.type = card`，`cardType`（`ChatCardTypeEnum`：question / solution / submission / note / list / stats）、`cardId`、`cardData`（分享时的快照，就是填了一部分字段的 `ChatCardVO`，见 `ChatCards`）；`content` 是附言。对象后来删了、收回了，卡片显示「已失效」和原来的标题。
- **发**：`ShareService.send` 先检查能不能分享（自己的笔记和题单、官方题单、审核通过的题、判完的提交；战绩的数字由 `QuestionSubmitService.getShareStats` 现算，不信前端：通过数和按难度的通过数（只算题库里的题）、连续天数、最近 7 天、最近 12 周每天的提交次数和分享那天），存好快照，再对每个人调 `ChatService.sendCard`（各自的事务，一个人发不了不影响其他人，不要给 `send` 加事务）。`sendCard` 走和文字一样的规则、频率和敏感词，另加 `ChatRules.cardRefusal`：好友都能发；不是好友时笔记、题单不能发，其他卡片要已经聊起来（open）或者是回复（request），第一条只能是文字。
- **只读权限**（`content_share`，唯一键 `(resourceType, resourceId, userId)`）：笔记和自建题单、收藏发给好友时同时写一行；能不能看 = 有这行而且还是好友（每次都查好友关系）。删好友、拉黑（`FriendServiceImpl.separate` → `removeBetween`）、删笔记、删题单（`removeResource`）、删用户（`removeUser`）、收回（`/share/revoke`）、撤回会话里最后一张这样的卡片时删掉。笔记里的图跟着 `NoteService.isVisibleTo` 走，自动生效。
- **按看的人算**（`ChatCardServiceImpl.resolve`）：消息列表、「分享过的」、推送里的卡片按类型批量查（题目、提交、笔记要用的题一次查出），查询次数不随卡片张数增加：题目、题解给看的人和发的人各自的状态（`questionStatuses`）；提交只查还在不在，结果、用时、超过多少人用快照；笔记能打开才给摘要；题单给看的人的进度（`QuestionListService.listReadableVOs`）；战绩只用快照。`sendCard` 给两边各推一份。会话列表的最后一条只用快照，不查库。
- **依赖方向**：`ShareService` → `ChatService` → `ChatCardService` → 笔记、题单、题目、提交、`ContentShareService`、`RelationService`；后面这些都不能反过来依赖 `ChatService` / `ShareService`。

### 举报（`ChatReportServiceImpl`、`ChatRestrictions`，接口 `/chat/report`、`/chat/admin/report/*`）

前端对接见 `docs/frontend/chat.md`「举报」。

- **表**：`chat_report`（`targetType` 是 `message` 或 `user`；`snapshot` 存举报时的消息 VO 或资料，之后撤回、改资料也看得到；`(reporterId, messageId)` 唯一）；`user.chatBanUntil`（禁止私信到什么时候）；`chat_message.removed`（管理员删的，同时 `recalled = 1`）。
- **举报**：只能举报我所在会话里别人发的、没撤回的消息（不能是系统提示），或别人的资料；同一个人的资料处理完之前不重复举报；每人 24 小时最多 20 次（`chat.reports-per-day`）；可以同时拉黑（`FriendService.block`）。
- **限制**（`ChatRestrictions`，只读举报表，聊天和好友都能用）：`chatBanUntil` 没过时不能发消息、回应、加好友（「你被禁止私信到……」）；被 `chat.report-pause-reporters`（3）个不同的人举报、还没处理完时，不能给陌生人发消息、回应、加好友（好友照常），处理完自动解除。`/chat/unread` 带 `mutedUntil`、`paused`，页面据此锁输入框。
- **处理**（管理员）：先用条件更新占住这条（只有待处理的能改），再按选的做：删消息（`ChatService.removeMessage`：清空正文和卡片快照、删回应、是笔记题单卡片时同撤回一样收回权限、推 `recall` 带 `removed`）、清空昵称头像简介（头像引用一起清掉，图过几天被清理）、禁止私信 `chat.mute-days`（7）天、封号（`userRole = ban`）；管理员不能被处罚；驳回只改状态。`includeOthers` 把这个人其他待处理的举报一起结掉（`result = together`，一条条条件更新，知道结掉了哪几条）。处理完通知举报的人（见「通知」：只说已处理还是没有违规，不说怎么处罚；同一个人只收一条，管理员自己举报的不发）。管理员看一条时带被举报消息前后各 5 条（只是举报人所在的那段聊天）。
- **依赖方向**：`ChatReportService` → `ChatService`、`FriendService`；`ChatService`、`FriendService` 只用 `ChatRestrictions`，不能依赖 `ChatReportService`。

### 题目反馈（`QuestionFeedbackServiceImpl`，接口 `/question/feedback/*`）

前端对接见 `docs/frontend/question-feedback.md`。

- **表**（`V17__question_feedback.sql`）：`question_feedback`：题目、反馈人、类型（`QuestionFeedbackTypeEnum`：题面 / 用例 / 初始代码 / 题解 / 其他）、说明（500 字以内）、截图（JSON 数组，最多 3 张）、反馈时编辑器的语言、状态（0 待处理 / 1 已修复 / 2 不用改）、管理员的回复（200 字以内）、处理人和时间。
- **反馈**：要登录，只能反馈看得到的题（`getVisibleQuestion`，看不到当作不存在）；每人 24 小时最多 10 次。截图用 `purpose=feedback` 上传（放 `check`，算进上传限额），只认自己传的反馈截图，存成 `/img/…`；保存后按截图写引用（`syncRefs(FEEDBACK, 反馈 id)`），截图不会被清理。`/my` 给我对这道题的反馈和回复（最近 20 条）；处理结果通过通知告诉反馈的人（见「通知」）。
- **截图谁能看**（`ImageServiceImpl.canView`）：上传的人；管理员通过上传者自己的那条反馈看（`isOwnedBy`），地址抄进别人的反馈不算。
- **处理**（管理员）：列表按状态分页（待处理的先来的在前），题目、反馈人、处理人一次查出，带这道题还有几条待处理；处理用条件更新只改待处理的（两个管理员同时处理只有一个生效），`includeSameQuestion` 把这道题其他待处理的一起结掉（同样的结果和回复，一条条条件更新）；结掉的每个人收到一条通知（同一个人只收一条，管理员自己的不发）。
- **依赖方向**：`ImageService` → `QuestionFeedbackService`；`QuestionFeedbackService` 只用 `ImageMapper`、`ImageRefService`、`NotificationService`，不能依赖 `ImageService`。

### 通知（`NotificationServiceImpl`，接口 `/notification/*`，推送 `notification`）

前端对接见 `docs/frontend/chat.md`「通知」。表结构 `V18__notification.sql`。

- **表**：`notification`（发给谁、`type`：feedback / report / review、`result`、`refId`、点开去的 `questionId`、`subType`、发通知时的 `title` 快照、`content`：回复或理由；`(userId, id)` 索引）；`notification_state`（每人一行，`readId` 读到哪条、`doneId` 标为完成时最新的一条，第一次用到时建，`DuplicateKeyException` 时重新读）。文字由页面按 `type + result` 拼，后端不存成句的文字。
- **谁发**：举报处理完（`ChatReportServiceImpl.handle`）、题目反馈处理完（`QuestionFeedbackServiceImpl.handle`）、题目审核（`QuestionServiceImpl.review`），都在各自的事务里调 `send`，提交后推 `notification`。举报只说已处理（`handled`）还是没有违规（`rejected`），不说怎么处罚。
- **未读和完成**：未读 = `id > readId` 的条数，也在 `/chat/unread` 的 `notifications`（侧栏数字算上它）；`/read` 把 `readId` 挪到最新一条。「通知」在消息列表里像一个会话，能标为完成：`doneId` = 当时最新一条（同时读完），有更新的通知就不算完成，和会话的「完成」一样不用再写库。读、完成、移回都推 `notification-state` 给自己的其他标签页。删用户时删掉他的通知（`UserController`）。
- **依赖方向**：`NotificationService` 只用自己的两张表和 `RealtimeHub`；聊天、举报、反馈、题目都可以依赖它，它不能反过来依赖任何业务 service。

### 个人主页（`UserHomeServiceImpl`，接口 `/user/home`、`/user/home/compare`）

前端对接见 `docs/frontend/chat.md`「个人主页」。

- 要登录。资料和关系复用用户卡片（不含账号）；被封的账号只返回 `banned`。
- 做题记录（`QuestionSubmitService.getSolvedRecord`）只放公开的部分：按难度的通过数、近一年日历、活跃天数、连续天数、通过最多的 5 个标签、3 种语言（只有通过题数）、最近通过的 20 道（不带第几次才过）；不放错误统计、几点做题。`user.showSolved` 为 0 时别人看不到做题记录和「和我比」，自己照样看得到。
- 「和我比」只算题库里（审核通过、没删）的题：两个人的通过集合做交集、差集，从易到难排后在内存里分页；「他过了我没过」带我的状态（做过没过）。「出的题」直接用题库接口按 `userId` 查。

### 旧数据清理（`cleanup/`）

- 只增不删的表每天删一次旧的（`DataCleanupJob` 4:45，`data-cleanup.cron`；在虚拟线程里跑，同一时间只跑一个）：鸭鸭的轨迹（`companion_trace_turn` 和它的 `companion_trace_step`）留 `trace-days`（90）天，通知留 `notification-days`（180）天，处理过的好友申请（通过、忽略、过期，按处理时间；一直没人处理的按申请时间）留 `friend-request-days`（90）天。提交、聊天消息、和鸭鸭的对话是业务数据，不删。
- `DataCleaner` 按 id 从小往大一批批删（`batch-size` 500，批间停 `pause-millis`）：轨迹和通知的 id 是雪花 id，和时间同序，从最老的读起，读到没过期的就停，不用给时间建索引；好友申请的处理时间和 id 不同序、表也小，按条件查。每张表一次最多 `max-rows-per-run`（2 万）条，剩下的第二天接着删。一张表出错不影响别的表，每次结果记一行日志。
- 轨迹的系统提示词和工具清单和上一轮相同时存空、读时沿用更早的一轮，所以删一段对话里较早的轮之前，先把它们最后存下的值补到留下的第一轮上。
- **`data-cleanup.dry-run`**：true 时只数会删多少条、记日志，不真删。`application.yml` 里是 false（真删）；不配时默认 true，新加一类要清理的数据时可以先开着它看一次日志里的数字。

### AI 陪练（`ai/` + `companion/`）

LangChain4j 调用 DeepSeek（OpenAI 兼容接口），费用走用户自己的 API Key。前端对接见 `docs/frontend/ai-companion.md`。

- **分层**：`ai/` 是通用 AI 基础设施（配置与校验、按用户 Key 创建模型、模拟模型、Key 加解密与校验、调用许可、错误翻译、用量日志），不依赖任何业务代码，以后的 AI 功能直接复用；`companion/` 是陪练的 AI 编排（AI Service 接口、分级规则、事实计算、提示词、工具、护栏、记忆、兜底话术）；接口和持久化沿用 controller / service / mapper 分层。依赖方向：controller → service → companion → ai。
- **AI Service**（`companion/assistant/`）：聊天（流式、记忆、工具）、看答案（流式、思考模式、记忆）、提示和提交后反应（结构化输出 + 输出护栏）、记忆压缩。每次请求按用户的 Key、模型和改代码权限新建，不做单例；底下的 HTTP 客户端全站共用一个（`SharedHttpClientBuilder`：一个 JDK HttpClient、HTTP/1.1 连接池、连接超时 10 秒，读超时仍按每次的设置），不再每次调用新建客户端、线程和连接。**系统提示词和用户消息只能通过 `@V` 变量代入**：框架会把模板当模板渲染，题目或代码里的 `{{` 直接作为模板会报错（见 `CompanionAssistantWiringTest`）。
- **提示档位**（`companion/hint/HintLadder`）：0 不插手 / 1 搭把手（新题默认）/ 2 手把手 / 3 看答案，用户调 0-2，看答案只能通过「看答案」进入；提示接口按当前档位出，不改档位。用户只看到每档的名字、会说到哪、能改代码到哪；每档按方向（找思路 IDEA / 找 bug BUG）各有一条给模型的规则，搭把手和手把手分第一步、第二步（按这段对话里这一档给过几条提示，由后端告诉模型这次给哪一步），方向由模型判断、存在会话里，不展示给用户。文字回答的分寸由提示词约束。有问必答模式等同看答案。
- **思考强度**（`ai/model/ThinkingEffort`，存 `user_ai_setting.thinkingEffort`，默认 low）：聊天、提示、压缩上下文按用户选的强度开 DeepSeek 思考（`reasoning_effort`），提交后反应不思考，看答案一直思考（选了不思考时用 high），见 `CompanionAssistantFactory.thinkingFor`。开了思考的聊天带工具，DeepSeek 要求之后每次请求回传之前各轮的思考内容（否则 400），所以记忆里保留思考（`MysqlChatMemoryStore`），模型配 `sendThinking`。每条回答的思考过程存在 `companion_message.thinking`，前端直接展示。
- **改代码权限**按内容判断、不数行数：`EditClassifier` 把一处修改分成修语法 / 批注 / 框架（签名、空实现、返回默认值、不带运算的声明、调用自己的函数、读输入、打印、原样挪动用户的代码）/ 解题逻辑（循环、分支、运算、库函数调用，拿不准的也算），`CodeEditPolicy` 按档位放行（不插手不给改代码工具，搭把手到框架，手把手可以写解题逻辑，看答案才有整体替换）。超出档位时（模型调用 `suggestLevel`、修改被拦下、提示说到了头，或者回答里说了要调档却没调用工具）由 `LevelSuggestion` 记下建议档位，随 `done` / 提示结果给前端出调档按钮。
- **改代码**（`companion/edit/`）：修改只作用于请求带上来的代码快照，原文必须唯一匹配；返回 `CodeEditProposal`（baseHash + 每处明细 + resultCode + status），前端预览后由用户决定是否应用。每处明细带 `diff`（`companion/diff/LineDiff`，用 java-diff-utils 按整行比较，前后各带 3 行上下文），只给前端展示，模型看不到。用户接受或拒绝后前端调 `/companion/code-edit/decide` 改 `status`（`CompanionCodeEditServiceImpl`，接受后不再变）；代码只在前端写进编辑器。
- **读写笔记**（`companion/note/` + `NoteTools`，只在聊天时提供）：鸭鸭能列出本题的笔记、按关键词搜全部笔记、读某一篇，只能看到用户自己的。新建、局部替换、追加、整篇改写都只记在本次请求的 `NoteEditSession` 里，同一篇的多处修改合成一条 `NoteProposal`，随回答落在 `companion_message.noteEdits`（SSE 事件 `notes`）；用户预览后 `/companion/note/apply` 才写进笔记（`CompanionNoteServiceImpl`），`/companion/note/reject` 标记拒绝。提议带提议前后正文的 `diff`（同改代码）。修改记着提议时的 `baseVersion`，应用时笔记已经改过就按 `changes` 在新内容上重放（对不上的跳过，整篇改写要用户确认覆盖）。`NoteContentPolicy`：还没到「看答案」时，提议的代码块里有新写的解题逻辑就拒绝（和改代码同一个判断；用户编辑器里和笔记原文里已有的行不算）。模拟模式下说到「笔记」会真的调用笔记工具，说「帮我写」会调用 `suggestLevel`（`MockReplyGenerator.toolCalls`）。
- **轨迹**（`companion/trace/` + `CompanionTraceServiceImpl`，接口 `/companion/trace`）：每一轮（聊天、提示、看答案、提交后反应、压缩上下文）在 `companion_trace_turn` 记一行，轮里每次模型调用、工具调用在 `companion_trace_step` 记一行（开始时间、耗时、token 含缓存命中、正文、思考、工具参数和结果）。`TraceRecorder` 作为 `ChatModelListener` 经 `ChatModelOptions.listeners` 挂到这一次的模型上（模拟模型同样回调），第一次调用时记下系统提示词、用户消息和工具清单（和这段对话上一轮相同就存空，读时沿用）；工具由流式回答的 `onToolExecuted` 交给它。记录写库失败只记日志，不影响回答。读的时候步骤按开始时间排；没有记录的旧对话从记忆还原（没有耗时）。参考题解随系统提示词原样显示（题解本来就是登录可见）。
- **删除对话**（`/companion/conversation/delete`）：物理删除对话、消息、记忆和轨迹；删的是当前对话就换成最近的另一段（`activateLatest`），没有就开一段新的。占用 `AiCallGuard`，鸭鸭回答中不能删。
- **事实由代码算，表达交给模型**（`companion/context/`）：提交后反应用到的"第几次、进步还是退步、连续同错、离上次多久"由 `SubmissionFactsBuilder` 计算；判题结果兼容 judgeInfo.message 中英文两种写法（`VerdictClassifier`）。
- **会话与对话**：`companion_session` 每人每题一行（档位、方向、当前对话）；`companion_conversation` 是同一题下的多段对话，各有记忆和上下文占用；消息带 `conversationId`。聊天、提示、看答案、压缩上下文都按请求里的 `conversationId` 操作，并把它设为当前对话，提交后的反应记在当前对话里。打开题目时取会话（`GET /companion/session`、对话列表）只读，不建会话和对话（`find` / `findActive`），还没有的返回默认档位、`conversationId` 为空；开一段对话（页面第一次说话前）、调档、提交后反应时才建（`getOrCreate` / `getActive`）。
- **记忆**（`companion/memory/`）：每段对话一份，存 `companion_conversation.memory`（LangChain4j 序列化格式，带思考内容：开了思考又带工具时，DeepSeek 要求之后每次请求原样回传之前的思考，见「思考强度」）。上下文占用到了压缩线（`ai.companion.compact-tokens` 6.4 万 token 和窗口的 `compact-ratio` 0.8 取先到的，`AiProperties.Companion.compactThreshold`；窗口是 100 万，只按比例几乎不会压）时发送前自动压缩，至少攒够 `keep-recent-rounds` 轮新对话才自动压（`MemoryCompactor.hasEnoughToFold`，最近几轮本身就很长时不会每轮都多调一次模型）。用户可以在 AI 设置里关掉自动压缩（`user_ai_setting.autoCompact`，`V24__auto_compact.sql`，默认开），关了只按 `compact-ratio` 压（到了窗口上限模型会直接拒绝请求），`contextUsage.compactTokens` 为空。也可手动压缩：较早的对话整理成分节笔记、最近 `keep-recent-rounds` 轮原样保留，超长时分段滚动压缩。用户的提问不交给模型整理，由 `MemoryCompactor.withUserQuestions` 附在笔记最后：上一次压缩（`compaction` 消息）以来问的全部原文（不截断、不限条数，`CompanionMessageService.userQuestions`），更早的在 2 万字以内从最近的往前附；旧笔记交给模型前先去掉这一节。提示和反应不挂记忆，提示的结果由服务层补写进记忆，反应在下一轮作为"最近的提交与你的反应"带进用户消息。**每一轮只读写一次库**：聊天、提示、看答案、压缩都经 `TurnMemory`（第一次用到时读一次，之后在内存里改，结束时 `flush` 写一次；流式出错时也写回出错前的部分）。LangChain4j 的 `MessageWindowChatMemory` 每加一条消息都要整份读写，带工具调用的一轮以前读 7 次、写 4 次。只有同一用户同一时间一个 AI 调用（`AiCallGuard`）才能这样：别的地方不写这份记忆，提交后反应只读。
- **调用约束**：同一用户同一时间只有一个进行中的 AI 调用（`AiCallGuard`，单实例内生效）；提交后反应在没配 Key 或调用失败时用兜底话术（只表达情绪，不给解题信息），同一次提交重复调用返回同一结果，同时来两次（两个标签页）只调用一次模型，后来的等着用同一个结果（`reacting`，单实例）。**等模型不占请求线程**（`AiWorkers`，每个任务一个虚拟线程）：流式的聊天、看答案、提示（`/companion/hint/stream`）、手动压缩（`/companion/compact/stream`）先把 SSE 交给页面，再在虚拟线程里压缩记忆、组提示词、开始回答，压缩时推 `compacting` 进度（`CompactionProgress`，nginx 300 秒没数据才断）；开始推流前能发现的错误（参数、没配 Key、`AiCallGuard` 忙）照旧直接抛出、页面收到 JSON，之后的错误是 `error` 事件。一次性返回的（`react` 和旧的 `hint`、`compact`）由 `CompanionController.async` 放到虚拟线程里调，返回 `DeferredResult`。`AiCallGuard` 的许可在这一轮做完（存好、出错）时才还：页面断开了模型还在写记忆，提前还了会让下一轮同时改写同一份记忆；SSE 到了总时长（30 分钟）兜底还。流式提示的模型照样输出 HintAnswer 的 JSON（JSON 格式说明由 `CompanionHintStreamAssistant.FORMAT` 加，和一次性的一字不差），`JsonFieldStreamer` 边收边解出 `message` 推给页面；没有输出护栏（字已经显示出去了，没法重答），整段 JSON 不合格时能用的照用（`parseStreamedHint`）。**全站非流式调用的上限**（`AiSyncCallLimiter`，`ai.sync-call-limit` 默认 60）：提交后反应、压缩上下文、旧的一次性提示接口，现在只防同一刻几百个调用把堆和连接占满，满了不排队——反应用兜底话术、自动压缩这一轮先不压、手动压缩和旧提示接口回 `AI_OVERLOADED`（42902）；流式的聊天、看答案、提示不算。提交后反应不拿 `AiCallGuard`（用户聊着天交题也照样有反应），只拿这个名额。
- **提交后点评开关**（`user_ai_setting.submitReaction`，`V20__submit_reaction.sql`，默认开）：关了以后 `react` 返回 null（不调用模型、不存消息，前端也不调，只按结果做一下本地表情）；用户主动发消息时，「最近的提交与你的反应」改成直接取上次写入记忆之后（新对话从建对话起）判完的提交，只带结果，关之前点评过的带上当时说的话（`judgedSubmissionEvents`）。
- **上下文占用**：流式结束时 LangChain4j 给的是整轮累计用量，当前上下文取最后一次调用的输入加输出（总数减去中间各次）。

### 账号（`account/` + `AccountServiceImpl`，接口在 `AccountController`：`/user/register`、`/user/login`、`/user/challenge`、`/user/email/*`、`/user/password/*`、`/user/admin/password/reset`）

前端对接见 `docs/frontend/account.md`。表结构 `V15__account_security.sql`：`user.email`（小写，唯一索引；删用户时清空）、`lastLoginTime`、`lastLoginIp`、`registerIp`。

- **密码**（`PasswordHasher`）：BCrypt（Hutool，2^10 轮）。以前的「固定盐 + MD5」照样认，登录成功时换成 BCrypt，不用迁移数据。**换过的密码旧版本认不出**：上线后别手动回滚到这之前的版本，真要回滚，这期间登录过、注册的人要管理员重置密码。密码 8 到 64 位；管理员新建用户、重置密码都生成 10 位临时密码（`newTempPassword`，去掉了容易看混的字符），只在那次返回里给。
- **注册**：账号 4 到 20 位字母、数字、下划线（老账号不受影响），昵称 1 到 20 字，邮箱要验证码（`purpose=register`，发之前查邮箱没被占用）；一个 IP 一天最多注册 5 个（`account.registrations-per-ip-per-day`）。
- **人机校验**（`ProofOfWork`）：工作量证明，浏览器找 nonce 让 `SHA-256(challenge + nonce)` 开头有 N 个 0 比特（发验证码 18，登录 20）。题目自带用途、难度、到期时间和 HMAC 签名（密钥每次启动随机生成，重启后旧题作废），后端不存题目；用过的记到过期，不能用两次。发验证码、找回密码一定要；登录只在 15 分钟内这个账号输错 5 次或这个 IP 输错 20 次以后要（返回 `CHALLENGE_REQUIRED` 42800）。
- **验证码**（`EmailCodes`）：6 位数字，10 分钟、最多试 5 次、用过作废，只存哈希。发之前查频率（`ACCOUNT_RATE_LIMITED` 42920）：同一邮箱同一用途 60 秒、一个邮箱一天 10 封、一个 IP 一天 20 封、全站一天 200 封（阿里云邮件推送的免费额度一天最多用 200 封）。60 秒冷却先占住再发信，没发出去（到了每天的上限、邮件发不出）就取消。
- **计数和验证码存在哪**（`AccountConfig` 按有没有 Redis 连接选，规则两边一样，`AccountCountersContract` / `EmailCodeStoreContract` 两种实现跑同一套测试）：
  - 线上在 Redis，发版不清零。计数（`RedisAccountCounters`）是有序集合 `oj:rl:{键}`（键如 `code-email:…`、`code-ip:…`、`code-all`、`register-ip:…`、`login-account:…`、`login-ip:…`），一次一个成员、分数是时间，Lua 里去掉时间窗外的再计数（滑动窗口），过期时间等于时间窗。验证码（`RedisEmailCodeStore`）是哈希 `oj:code:{用途}:{邮箱}`（验证码哈希、试错次数，过期时间就是有效期），Lua 里原子核对；冷却是 `oj:code-cooldown:{用途}:{邮箱}`（`SET NX PX`）。
  - 开发和测试在内存（`MemoryAccountCounters` 基于 `AttemptCounter`、`MemoryEmailCodeStore`），重启清零。
  - Redis 出错（连不上、超时）回「服务暂时不可用，稍后再试」（`SYSTEM_ERROR`，`RedisCalls`），不退回内存，否则发版、重启时额度又被放大。
  - 登录失败的计数每个键最多留到阈值那么多条（只关心到没到阈值），按账号计时账号名只取前 64 个字符（登录时账号可以随便填）。
  - 按分钟算的限制（提交、下载出错用例、聊天）仍然直接用内存里的 `AttemptCounter` / `ChatRateLimiter`：发版最多多放一分钟。人机校验用过的题也在内存（密钥每次启动重新生成，旧题本来就作废）。
- **发信**（`AccountMailer`，按 `account.mail.mode` 选）：dev 是 `log`，只把邮件的标题和纯文字版（含验证码）打进日志；prod 是 `smtp`，经阿里云邮件推送的 SMTP（`smtpdm.aliyun.com:465`，SSL），账号即发件地址 `MAIL_USERNAME`，密码 `MAIL_PASSWORD`。健康检查不包括邮件（`management.health.mail.enabled=false`）。
- **验证码邮件**（`CodeMail`）：HTML 版套 `resources/mail/code.html`（表格排版 + 行内样式，各家邮箱才显示得一样），和内容相同的纯文字版一起发，鸭鸭 `mail/logo.png` 作为附件嵌在信里（`cid:logo`）；三种用途只换标题和第一句。邮件标题「123456 是你的 MyOJ 验证码」，底部的网站地址是 `account.mail.site-url`（默认 `https://myoj.space`）。
- **IP**（`ClientIp`）：取 nginx 的 `X-Real-IP`（nginx 会覆盖浏览器带的同名头；后端端口只在本机，外面伪造不了），没有就用连接地址。
- **找回密码**：账号或邮箱 → 验证码发到绑定的邮箱（返回打码的邮箱）；没绑邮箱的账号提示找管理员；填的邮箱没有账号时照样说发了、但不发。设新密码后清掉这个账号的失败次数。
- **绑定 / 更换邮箱**：验证码发到新邮箱（`purpose=bind`，要登录），再输现在的密码。
- **会话**（`LoginSessions`）：登录时 `changeSessionId`，会话里只存用户 id、密码指纹（密码哈希的 SHA-256）和这次之前那一次登录的时间、IP（`/user/get/login` 的 `lastLoginTime` / `lastLoginIp`），都是 Java 自带的类型：会话要序列化，不存 User（加字段后旧会话读不出来，密码哈希和旧角色也不该在里面）。登录不改 `updateTime`。`getLoginUser` 每次从库里取用户，角色、封号立刻生效；**会话里的密码指纹和库里的对不上就当作没登录**：自己改密码（改的那个会话随即更新）、找回、管理员重置后，别处的会话都失效；同时 `RealtimeHub.disconnect` 断开他的推送连接。

### 鉴权

- **会话存在哪**：线上在 Redis（Spring Session 的 `RedisSessionRepository`，key 是 `oj:session:sessions:<会话 id>`，Cookie 名 `SESSION`），发版重建后端容器不掉线；过期时间和 Cookie 的设置沿用 `server.servlet.session.*`（见 `RedisSessionStoreTest`）。会话里只放 Java 自带的类型（`LoginSessions`），存进 Redis 时用 JDK 序列化。Redis 连不上时登录的请求马上回「服务暂时不可用，稍后再试」（`SYSTEM_ERROR`，和别的接口错误一样是 HTTP 200 + JSON；Controller 里抛的由 `GlobalExceptionHandler`、外面抛的由排在会话过滤器外面的 `RedisDownFilter` 接，`RedisFailures` 认异常，只记一行 error），健康检查是 DOWN，没登录的浏览不受影响。连接断开时命令直接失败、不排队等 0.5 秒的超时，后台重连的间隔最长 2 秒（Lettuce 默认最长 30 秒，Redis 停得久了，回来后还要再等最多 30 秒才能登录）（都在 `RedisClientConfig`），会话过滤器也不经过错误页（`spring.session.servlet.filter-dispatcher-types`），以前一个请求要等一两秒、回 Tomcat 的 HTML 错误页。开发和测试没有 `redis` profile 时，`application-dev.yml` 排除了 `RedisAutoConfiguration`，没有 Redis 连接也就不启用 Spring Session，会话在进程里（见 `SessionStoreTest`）。
- 登录态存在 session：`UserService.getLoginUser(request)` 读会话里的用户 id 和密码指纹（`LoginSessions`），只用 `getSession(false)` 读：没登录的请求不新建会话（不带 Cookie 的爬虫每个请求都建一个会话的话，一天几十万个）；登出时整个会话作废（`invalidate`）；密码在别处改过的会话当作没登录（见「账号」）。会话 Cookie 的路径是 `/`（`server.servlet.session.cookie.path`），不是默认的 `/api`：取 `/img/check/` 下的图片时浏览器也要带上它。
- 接口权限：`@AuthCheck(mustRole = "admin")` 注解 + `AuthInterceptor` 切面校验。
- 提交代码公开（产品决策"公开代码促进学习"）：`list/page`、`group/page`、`rank`、`get` 登录即可访问，提交的 `code` 对所有登录用户可见；`userAccount` 脱敏不返回（与 UserVO 一致）。

### 重要约定

- **提交相关接口都在 `QuestionController`**：`/question/question_submit/do`、`list/page`（每页最多 50 条）、`group/page`、`rank`、`get`、`queue/status`、`my/list/page`、`my/get`（判完的带上题目最新的 `questionSubmitNum` / `questionAcceptedNum`，做题页不用再取整道题）、`case`（没通过时出错用例的全文，一个最大 8MB：每人每分钟 20 次、全站同时 2 个；判题信息记下 `caseIndex` / `caseId` / `caseHash`，用 `QuestionJudgeCaseService.fingerprint` 判断提交之后用例改过没有，前端对接见 `docs/frontend/my-submissions.md`）。
- **JSON 以文本存库**：`question.tags` / `judgeCase` / `judgeConfig` 和 `question_submit.judgeInfo` 是 text 列存 JSON 字符串；`judgeCase`（参数定义）和用例文本统一经 `JudgeCaseDataService` 校验和转换，其他字段沿用 Hutool `JSONUtil`。
- **Long 精度**：`JsonConfig` 全局把 Long 序列化为字符串（防止前端 JS 精度丢失）。
- **`map-underscore-to-camel-case: false`**：实体字段名必须与数据库列名完全一致（如 `userAccount`）。
- **逻辑删除**：全局 `isDelete` 字段（MyBatis-Plus 全局配置）。
- **状态与结果分离**：提交状态 `SUCCEED` 表示判题流程完成，不代表 Accepted；最终结果、首个错误用例或沙箱诊断在 `judgeInfo.message`，可能是多行文本。
- **判题并发**：`claimWaitingSubmission`、`requeueRunningSubmission`、`finishSubmission` 都是单条条件 SQL，保证 `WAITING → RUNNING → SUCCEED|FAILED`（或沙箱出错时 `RUNNING → WAITING`）；终态只走 `finishSubmission`（正常判完经 `completeSubmissionAndUpdateStats`，判题失败、沙箱一直没结果、卡死回收判失败都是它），结果列和每人每题状态跟着在同一个事务里写，别再直接改 `status`；并发上限由 `SandboxSlots` 的名额控制，没有分布式锁。修改并发、重试或失败处理时，必须测试重复执行和终态。

## 配置（`src/main/resources/`）

公共项在 `application.yml`，环境差异在 profile 文件中覆盖。**`application.yml` 不设默认 profile**：`mvn spring-boot:run` 由 pom 自动激活 dev，IDE 运行需加 `-Dspring.profiles.active=dev`，Docker 镜像固定 `SPRING_PROFILES_ACTIVE=prod`。不指定 profile 时应用因缺少数据库配置而启动失败，不会退回开发配置。

- `application-dev.yml`：写全开发默认值，clone 即可运行（只要 MySQL；默认不连 Redis，加 `redis` profile 才连本机 `localhost:6379`：`mvn spring-boot:run -Dspring-boot.run.profiles=dev,redis`）。监听 127.0.0.1:8102（`SERVER_ADDRESS` 可覆盖）；MySQL `localhost:3306/oj_db`，root / oj_dev（`MYSQL_URL` / `MYSQL_USERNAME` / `MYSQL_PASSWORD` 可覆盖）；SQL 日志和 Knife4j 打开；沙箱默认 `example`，联调真实沙箱设 `CODESANDBOX_TYPE=remote` 和 `CODESANDBOX_URL`（默认 `http://localhost:8100`）。内置**开发专用**签名密钥对（key-id `sandbox-key-dev-2026`，与沙箱 dev 公钥配对；私钥已公开，生产沙箱不信任）。本机差异用环境变量或项目根目录的 `config/application-dev.yml`（已 gitignore）覆盖，不要改仓库里的文件。
- `application-prod.yml`：生产配置的唯一来源。端口 8101，数据库 `my-oj-db:3306/oj_db`，账号 `oj_app`；Redis `my-oj-redis:6379`（密码 `REDIS_PASSWORD`）；SQL 日志和接口文档关闭，session 24 小时，HikariCP 池 10（等连接最多 5 秒）、SELECT 最多 10 秒，响应压缩开。密码、沙箱地址、签名密钥、OSS 的 AccessKey 和发信账号从环境变量读取（`MYSQL_PASSWORD`、`REDIS_PASSWORD`、`CODESANDBOX_URL`、`CODESANDBOX_AUTH_KEY_ID`、`CODESANDBOX_AUTH_PRIVATE_KEY`、`OSS_ACCESS_KEY_ID`、`OSS_ACCESS_KEY_SECRET`、`MAIL_USERNAME`、`MAIL_PASSWORD`），缺失时启动失败。验证码邮件走阿里云邮件推送的 SMTP（`spring.mail.*`，`account.mail.mode=smtp`）。图片存 OSS（`image.storage=oss`，Bucket `myoj-img`，北京内网地址）。
- `src/test/resources/application-test.yml`：叠加在 dev 之上（所以也不连 Redis），关闭判题调度器（`judge.queue.enabled=false`）、图片清理（`image.cleanup.enabled=false`）和旧数据清理（`data-cleanup.enabled=false`）。
- AI 配置（`ai.*`，绑定到 `AiProperties`，启动时由 `AiConfig` 校验）：公共部分在 `application.yml`（DeepSeek 地址、可选模型及上下文窗口、超时、陪练参数）；dev 的 `ai.mode` 默认 `mock`（模拟模型，不需要任何 Key，`AI_MODE=live` 切到真实模型），并内置**开发专用**的 Key 加密主密钥；prod 为 `live`，主密钥从 `AI_KEY_ENCRYPTION_KEY` 读取，缺失时启动失败。用户 Key 用 AES-GCM 加密存进 `user_ai_setting`，接口只返回后 4 位。

公共配置中的其他项：Redis 的命令和建连接超时都是 500ms（`spring.data.redis.timeout` / `connect-timeout`），会话 key 的前缀 `spring.session.redis.namespace: oj:session`；`codesandbox.timeout`（毫秒，HTTP 连接超时，也是读取超时里和用例数无关的部分；读取超时按用例数和时间上限加长，不超过 `stale-running-minutes` 减 1 分钟，见 `docs/sandbox-contract.md`）；`codesandbox.url` 不带 `/executeCode` 后缀；`judge.queue.*`（`enabled`、`concurrency`、`poll-interval-ms`、`stale-running-minutes`）。`codesandbox.type` 只有 `remote` 和 `example` 两个取值。

日志由 `logback-spring.xml` 管理：dev 控制台、`com.hjl.oj` 为 DEBUG；prod 控制台 INFO + 滚动文件（`logs/`，按天滚动，保留 30 天）+ 单独的 ERROR 文件；其他情况（单独的 test、未指定 profile）只输出到控制台。

## 测试

- JUnit 5 + Spring Boot Test + Mockito。测试放在与被测代码相同的包下，覆盖成功和校验失败两类路径。
- 加载 Spring 上下文的测试统一用 `@ActiveProfiles({"dev", "test"})`，上下文不连数据库。
- `CodeSandboxTest` 调用真实沙箱，默认跳过；需要时设 `RUN_SANDBOX_TESTS=true`，沙箱地址用 `CODESANDBOX_URL`。
- 账号计数和验证码的 Redis 版（`RedisAccountCountersTest`、`RedisEmailCodeStoreTest`）连真 Redis，默认跳过；设 `RUN_REDIS_TESTS=true` 才跑，地址用 `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD`（默认 `localhost:6379`、不带密码），只动带随机前缀的键、跑完删掉。CI 另起一个 Redis 服务，每次都跑。其他测试用 mock 或本机临时端口（参考 `RemoteCodeSandboxTest`）。
- 测试类命名 `*Test`，方法名描述被测行为。
- Mockito 由 surefire 以 `-javaagent` 加载（见 pom）。在 IDE 里直接运行测试报 MockMaker 初始化失败时，给 JVM 加同样的 `-javaagent:<mockito-core jar>`。
- **压测**（`tools/loadtest/`，说明见里面的 README）：假沙箱 + 100 人同时提交并像页面一样轮询，记请求量、SQL 数、后端内存和判对判错；可以让假沙箱中途断开或返回 503。改判题调度、失败处理、限流、内存配置时前后各跑一次对比。

## 编码约定

- 四空格缩进，沿用现有的 Spring 和 Lombok 写法；类名 PascalCase，方法和字段 camelCase，常量 UPPER_SNAKE_CASE。
- 请求模型放在 `model/dto/<功能>`；接口返回统一用 `BaseResponse` / `ResultUtils`，错误抛 `BusinessException`。
- **请求日志不打印参数**：`LogInterceptor` 每个请求结束时记一行（方法、路径、耗时、请求体字节数、IP），页面每秒轮询的接口（`QUIET_PATHS`）只在慢或出错时记，超过 2 秒的记 warn。参数里有代码、用例（一次最多 16MB）、聊天内容，以前全文打进日志。
- **密码字段必须加 `@ToString.Exclude`**：请求对象难免被别处的日志打出来（见 `PasswordToStringTest`）。API Key、用户代码、对话内容、用例和标程同样排除（见 `SensitiveToStringTest`）。
- 业务异常（4xxxx）记 warn 不打堆栈，系统错误（5xxxx）记 error。参数类型不对（比如 id 传了空串）、少了必填参数、请求体不是 JSON 也是请求的问题：`GlobalExceptionHandler` 按 `PARAMS_ERROR` 回，记一行 warn。

## 安全与凭据

- 仓库里只允许出现开发专用、只能访问本机开发资源的凭据，并注释标明（见 `application-dev.yml`）。
- 生产的数据库密码、Redis 密码、沙箱签名私钥、AI Key 加密主密钥、OSS 的 AccessKey、发信的 SMTP 密码只通过服务器上的 `deploy/.env` 注入，不进仓库、镜像和日志。主密钥部署后不要更换，否则已保存的用户 Key 全部无法解密。
- 与环境有关的值放在 profile 配置中，不写进公共配置或代码。

## 部署（`deploy/` 和 `.github/workflows/`）

- **流水线**：`ci.yml` 在每次 push 和 PR 时跑 `mvn verify`；`deploy.yml` 在合进 master 后构建 jar，经 GitHub `production` 环境批准，用 SSH 把 jar、Dockerfile 和 `docker-compose.yml` 打包送到服务器。部署所需的 `DEPLOY_HOST` / `DEPLOY_PORT` / `DEPLOY_SSH_KEY` / `DEPLOY_KNOWN_HOSTS` 是 production 环境的密钥，应用的秘密不进 GitHub。
- **`server/deploy.sh`**：服务器上的部署脚本，前后端共用，装在 `/opt/my-oj-deploy/`，部署钥匙在 authorized_keys 里被限定为只能执行它（参数来自 `SSH_ORIGINAL_COMMAND`）。
  - 后端：构建 `my-oj-backend:<提交号>` → compose 里新加的服务（还没有容器的，比如第一次加 Redis）先起来、等它健康（`start_new_services`，已有容器的服务不碰，停着的也不碰；起不来就删掉这次建的容器、不切换后端，下次部署再试）→ 标成 `current` 并重建容器（新后端启动时执行表结构迁移） → 等 healthcheck 通过 → reload nginx（容器 IP 可能变）；不通过就切回上一版本。成功后删掉超出保留数的旧镜像，再按 id 删掉它们留在构建缓存里的 jar 层（`backend_cache_ids`：不和任何镜像共享、描述是 `COPY … my-oj.jar` 的记录；这个版本的 buildx 认不了 `private` / `shared` 过滤器）。服务器上**不要**用 `docker image prune -a` / `docker system prune -a`：判题的沙箱镜像平时没有容器在跑，会被当成没用的删掉。
  - 前端：放进 `oj-frontend/www/releases/<时间-提交号>/`（补上上一版本自己的 js/assets，防止开着的旧页面加载失败）→ 原子切换 `www/current` → nginx.conf 原地写入并 reload（单文件挂载，不能换 inode）。
  - 各保留最近 5 个版本，`rollback frontend|backend|sandbox` 切回上一个。改了 deploy.sh 跑 `bash deploy/server/tests/deploy-test.sh`（假 docker，只记调用，不连任何真东西）。仓库公开、Actions 日志所有人可见，所以脚本输出不含容器日志和任何配置值，容器日志只写进服务器的 `.deploy/deploy.log`。
  - 沙箱（`sandbox <提交号>`，由沙箱仓库的 deploy.yml 调用）：校验离线包的 `SHA256SUMS` → 放进 `/opt/oj-code-sandbox/releases/<时间-提交号>` → 切换 `current` → `sudo systemctl restart oj-code-sandbox`（部署账号只有这一条 sudo）→ 等 `/health`；不通过就切回上一版。
- **`server/setup-server.sh`**：服务器一次性准备（建 `deploy` 账号、钥匙、版本目录，把正在运行的后端记为 `initial`），可重复执行，`--check` 只检查不改；`--update` 只把部署脚本（deploy.sh、backup.sh、oss_put.py）换成仓库里的版本；`--backup` 更新 deploy.sh、装上数据库备份并马上备份一次（见下一条）；`--sandbox` 只更新 deploy.sh 并开通沙箱的自动部署（沙箱目录归部署账号组，sudo 规则在 `/etc/sudoers.d/my-oj-deploy-sandbox`），再给沙箱仓库生成一把自己的钥匙，authorized_keys 里限定为 `deploy.sh --only sandbox`，只能部署、回滚沙箱和看状态。
- **数据库备份**（`server/backup.sh` + `server/oss_put.py`，说明和阿里云配置步骤见 `docs/backup.md`）：systemd `my-oj-backup.timer` 每天 3:30 前后以部署账号执行 `backup.sh run`：在数据库容器里 `mysqldump --single-transaction`（root 密码用容器自己的环境变量）→ gzip → 检查完整和结束标记 → `$MY_OJ_DIR/backups` 留 3 份 → 用只能写的 RAM 子账号传 OSS 备份桶的 `mysql/`（`oss_put.py` 只用 Python 标准库，V1 签名，不覆盖同名文件，核对 ETag），桶的生命周期 30 天删除。`.env` 的 `OSS_BACKUP_*` 只给备份用、不是部署必需。`verify` 恢复进临时库逐表核对，`restore <文件> --yes` 先另存现在的库再覆盖。测试钩子 `MY_OJ_DEPLOY_CONF`、`BACKUP_DB_EXEC` 只在不是 SSH 调用时生效；`.env` 里的 `OSS_BACKUP_SCHEME=http` / `OSS_BACKUP_CONNECT` 只给测试连假 OSS，线上不写。改了脚本跑 `bash deploy/server/tests/backup-test.sh`（假 mysqldump / mysql、假 OSS，不连任何真东西）。
- `oj-backend/Dockerfile`：amazoncorretto:21-alpine，固定 `SPRING_PROFILES_ACTIVE=prod`，以非 root 用户运行。
- `docker-compose.yml`：MySQL 8.4（宿主机 127.0.0.1:3307）+ Redis 7.4（会话；不映射端口，密码 `REDIS_PASSWORD`，`maxmemory 64mb` + `allkeys-lru`，AOF 每秒落盘、不做快照，数据卷 `my-oj-redis-data`，不进每天的备份）+ 后端（127.0.0.1:8101，镜像固定 `my-oj-backend:current`，不写 build，healthcheck 打 `/api/actuator/health`）+ 前端 nginx（挂载 `oj-frontend/www`，nginx.conf 来自前端仓库）。
  - **内存预算**（整台机器 4G 内存、2G 交换，和沙箱、用户代码容器共用）：后端堆 288M、元空间 256M 等都有上限，进程最多约 700M，容器 1G，剩下的留给后端自己的文件缓存（100 人同时交时实测堆最多 124M；元空间加了 AI 陪练以后约 100M）；MySQL 缓冲池 128M、最多 30 个连接，容器 512M；Redis 最多存 64M，容器 128M（AOF 重写要 fork）；这三个都是 `oom_score_adj: -500`，内存不够时内核先杀用户代码容器（沙箱把它们设成最先被杀）。后端堆用光直接退出（`ExitOnOutOfMemoryError`），容器自动重启。
  - **MySQL 不写二进制日志**（`--skip-log-bin`）：没有从库，恢复靠每天的备份（见 `docs/backup.md`）。应用的连接里 SELECT 最多跑 10 秒（JDBC 的 `sessionVariables=max_execution_time`），连接池满时最多等 5 秒（`hikari.connection-timeout`）。
  - 部署脚本只重建后端（外加起新加的服务）；已有的数据库、Redis、nginx 的配置变化要在服务器上重建对应容器才生效（`docker compose up -d --no-deps my-oj-db`，数据库约 10～30 秒不可用）。只通过环境变量传值，变量模板见 `deploy/.env.example`。应用使用 `oj_app` 账号，root 只允许容器内登录；这两项只在首次初始化数据卷时生效。
- **限频和压缩在 nginx**（前端仓库 `nginx.conf`）：提交、排队状态、上传、AI、推送连接数按登录会话（Cookie `SESSION`，没登录按 IP）限，登录注册验证码按 IP 限，超了 HTTP 429、`code` 42950（`ErrorCode.TOO_MANY_REQUESTS`，后端自己不抛）；请求体默认 1MB，只有保存题目、标程运行 20MB，上传图片 11MB。后端 prod 关了响应压缩，由 nginx gzip。
- 健康检查：actuator 只开放 `health`，不返回组件明细（`application.yml` 的 `management.*`，见 `ActuatorEndpointTest`）；nginx 对外屏蔽 `/api/actuator/`。
- `docker-compose.dev.yml`：只用于本地开发的 MySQL，与生产无关。

## 提交与合并请求

- 提交信息用中文约定式提交：`<类型>(<范围>): <说明>`，类型如 feat、fix、docs、test、refactor、build、chore。
- 合并请求说明行为变化、配置或表结构的影响、执行过的命令；接口契约有变化时附示例，并同步更新 `docs/sandbox-contract.md` 或 `docs/frontend/` 下的文档。
