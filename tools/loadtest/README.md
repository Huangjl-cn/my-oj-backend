# 精简版压测

在本机模拟「很多人同时交代码、像页面一样等结果」，看后端扛不扛得住、判题是不是公平，以及沙箱出故障时提交会不会被判坏。不碰线上，也不需要真沙箱（Windows 上没有 Docker 也能跑）。

| 文件 | 作用 |
|---|---|
| `fake-sandbox.mjs` | 假沙箱：不跑代码，按语言和用例数等一会儿再返回（建容器 0.7 秒，C++ / Java / Go 编译 2.5 / 2 / 1.5 秒、同时最多编译 2 个，每个用例几十到几百毫秒）。代码里的标记决定结果：`//LT:AC`（默认，照答案输出）、`//LT:WA`、`//LT:RE`、`//LT:CE`。`POST /__mode {"fail":"reset"|"503","seconds":30}` 让它接下来一段时间断开连接或返回 503，探活 `/health` 也一样（和沙箱重启时一样） |
| `loadtest.mjs` | 压测：N 个用户登录、开着推送连接，几秒内各交一次，每秒查一次排队状态，判完再拉结果、击败率、我的提交、题目（和题目页一样）。同时采样 MySQL 的语句数、后端的堆和进程内存、假沙箱的统计，结果写成 JSON |
| `seed.sql` | 压测库的数据：从开发库复制一道题，建 100 个压测用户 |

假沙箱的耗时是估的，所以「多久判完」只适合前后对比，不代表线上；后端的请求量、SQL 数、内存、判对判错是真的。

## 跑一次

1. **建一个空的压测库**（和开发库 `oj_db` 分开，每次重建）：`DROP DATABASE IF EXISTS oj_lt; CREATE DATABASE oj_lt CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;`
2. **启动后端连压测库**，尽量照线上：

   ```bash
   MYSQL_URL=jdbc:mysql://localhost:3306/oj_lt CODESANDBOX_TYPE=remote CODESANDBOX_URL=http://127.0.0.1:8100 AI_MODE=mock \
   java -Xms128m -Xmx288m -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=48m -XX:MaxDirectMemorySize=32m \
        -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -jar target/my-oj.jar --spring.profiles.active=dev \
        --logging.level.com.hjl.oj=INFO \
        --mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl
   ```

   JVM 参数和 `deploy/docker-compose.yml` 一样（`ActiveProcessorCount=2`：线上 2 核）；日志级别照线上（dev 默认打 SQL，会拖慢很多）。
3. **造数据**（后端启动过一次、表建好以后）：`mysql -uroot -p oj_lt -e "SET @question_id = 题目id; SOURCE tools/loadtest/seed.sql;"`
4. **导出答案、启动假沙箱**：

   ```bash
   mysql -uroot -p -N -B -r oj_lt -e "SELECT JSON_ARRAYAGG(JSON_OBJECT('input', input, 'output', expectedOutput)) FROM question_judge_case WHERE questionId = 题目id" > answers.json
   node tools/loadtest/fake-sandbox.mjs answers.json
   ```

5. **压测**：

   ```bash
   node tools/loadtest/loadtest.mjs --question 题目id --label baseline                                  # 100 人在 3 秒内各交一次
   node tools/loadtest/loadtest.mjs --question 题目id --label outage --outage-at 20 --outage-seconds 30    # 第 20 秒起沙箱断开 30 秒
   node tools/loadtest/loadtest.mjs --question 题目id --label outage503 --outage-at 20 --outage-mode 503  # 沙箱返回 503
   ```

   环境变量见 `loadtest.mjs` 开头（mysql 客户端、jstat 的路径，后端进程号等）。每次比较前重建压测库、重启后端，结果才可比。

## 看结果

结果 JSON 的 `summary`：

- `judging`：全部判完用了多久、每分钟判几个、每人等结果的中位数 / P95 / 最长、判题结论的分布，`notAsExpected` 是和代码里的标记对不上的个数（判坏了的）。
- `http`：总请求数、平均和峰值每秒请求数、每个接口的次数和耗时分位数。
- `mysql`：空闲时、压测时每秒执行的语句数（`Questions`），读了多少行，最多几个连接。
- `backend`：堆用到多少、进程内存、GC 次数。
- `sandbox`：假沙箱收到多少请求、同时最多几个、故障时拒了几个。
- `client.eventLoopLagMsP99`：压测脚本自己的延迟，大了说明压测端忙不过来、数字不准。

## 记录

2026-12-10，Windows 本机（后端 JVM 参数同线上；一道 5 个用例的题，100 个用户在 3 秒内各交一次）。判完用了多久只适合前后对比。

| 场景 | 沙箱并发 | 全部判完 | 判错 | 后端堆最高 / 进程内存最高 |
|---|---|---|---|---|
| 改之前（dd8c001，堆上限 1200m） | 4 | 109 秒 | 0 | 124 / 447 MB |
| 改之前 + 沙箱断开 30 秒 | 4 | 112 秒 | 29 个系统错误 | 126 / 437 MB |
| 改之前 + 沙箱 503 30 秒 | 4 | 108 秒 | 30 个答案错误 | 125 / 438 MB |
| 判题阶段 1（dafa613） | 2 | 145 秒 | 0 | 100 / 356 MB |
| 判题阶段 1，`--judge.queue.concurrency=4` | 4 | 87 秒 | 0 | 95 / 354 MB |
| 判题阶段 1 + 沙箱断开 30 秒 | 2 | 178 秒 | 0（99 个只派 1 次，1 个派 2 次） | 98 / 354 MB |
| 判题阶段 1 + 沙箱 503 30 秒 | 2 | 174 秒 | 0（同上） | 89 / 341 MB |

所有场景接口都没有报错，数据库连接最多 11 个。并发 2 的两行和并发 4 只比判错和内存；故障场景下每个提交派了几次用 `SELECT judgeAttempts, COUNT(*) FROM question_submit GROUP BY judgeAttempts` 看。
