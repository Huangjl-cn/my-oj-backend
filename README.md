<div align="center">

# MyOJ 在线判题系统 · 后端

**一个像 LeetCode 一样的在线编程判题平台的后端**

用户提交代码，后端排队派发到远程沙箱隔离执行，按题目声明的类型比较输出；还有题单、笔记、学习统计和一只用你自己的 API Key 陪你做题的 AI 鸭鸭。

[![CI](https://github.com/Huangjl-cn/my-oj-backend/actions/workflows/ci.yml/badge.svg)](https://github.com/Huangjl-cn/my-oj-backend/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-21-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-6db33f)
![MyBatis-Plus](https://img.shields.io/badge/MyBatis--Plus-3.5.17-blue)
![MySQL](https://img.shields.io/badge/MySQL-8.4-4479a1)
![LangChain4j](https://img.shields.io/badge/LangChain4j-1.24.0-8a2be2)
[![License](https://img.shields.io/badge/License-MIT-lightgrey)](./LICENSE)

[功能](#功能) · [快速开始](#快速开始) · [题目怎么写](#题目和用例怎么写) · [判题流程](#判题流程) · [部署](#部署) · [文档](#更多文档)

</div>

---

## 目录

- [系统组成](#系统组成)
- [功能](#功能)
- [题目和用例怎么写](#题目和用例怎么写)
- [判题流程](#判题流程)
- [技术栈](#技术栈)
- [快速开始](#快速开始)
- [测试](#测试)
- [部署](#部署)
- [项目结构](#项目结构)
- [相关仓库](#相关仓库)
- [更多文档](#更多文档)

## 系统组成

```mermaid
flowchart LR
    U["浏览器"] --> F["my-oj-frontend<br/>Vue 3 + Monaco"]
    F -- "/api" --> B["my-oj-backend（本仓库）<br/>题目、判题调度、AI 陪练"]
    B -- "ECDSA 签名请求" --> S["my-oj-sandbox<br/>Docker 里编译、运行代码"]
    B --> D[("MySQL 8.4")]
    B --> R[("Redis 7.4<br/>登录会话")]
    B -. "用户自己的 Key" .-> L["DeepSeek"]
```

后端不运行用户代码：编译和执行都交给[代码沙箱](https://github.com/Huangjl-cn/my-oj-sandbox)，后端只负责排队、比较结果和记录。

## 功能

**判题**

- **五种语言**：Java、C++、Go、Python、JavaScript，各有自己的时间、内存补偿（例如 Java、Python 多给 2 秒）。
- **排队判题**：提交后立即返回；提交表就是队列，调度器按提交顺序派发，限制同时判题的数量保护沙箱；进程重启后自动续判，卡住的提交会被回收重判。
- **只判一次**：`WAITING → RUNNING → SUCCEED | FAILED` 状态机加条件更新，多实例、重复派发也不会重复判题。
- **类型化比较**：按题目声明的输出类型比较（小数按 1e-6 的误差、二叉树比结构），不受空格、换行等格式影响。
- **说清楚错在哪**：没通过时写明第几个用例、它的输入、预期和实际输出；大用例可以下载全文，用例之后改过会提示。
- **排名**：通过后给出同题同语言里时间、内存超过了多少人。
- **安全**：调用沙箱用 ECDSA 请求签名，防伪造、防重放。

**出题**

- 题目声明输入参数和输出类型，用例存原文（就是程序的标准输入），一道题最多 200 个用例。
- 支持整数、长整数、小数、布尔值、字符串、各种数组，以及**链表**和**二叉树**（和 LeetCode 一样写成数组）。
- 按参数定义自动生成五种语言的初始代码；标程可以一键生成或核对预期输出。
- 普通用户发的题要管理员审核；改了题面或用例的已通过题目会回到待审核。

**学习**

- 题库按专题、难度筛选，做题进度；题单（我的收藏、自建、官方）；笔记（挂在题上或自由的，可搜索）。
- 学习统计：做题日历、各专题进度、一次通过的题、提交结果分布、最常卡住的专题。

**AI 陪练（LangChain4j + DeepSeek，用户自带 API Key）**

- 提示分档：不插手、搭把手、手把手、看答案，按档位决定说到哪、能改代码到哪；改代码按内容判断是不是解题逻辑，不数行数。
- 能看用户代码、查提交记录、读写笔记；改代码和改笔记都先给用户预览，接受了才生效。
- 提交后结合进步、退步说话；记忆按上下文占用自动压缩；每一轮的模型和工具调用都记录成轨迹。

## 题目和用例怎么写

每个参数在标准输入里占一行，值写成 JSON；预期输出是一个 JSON 值。初始代码按参数定义自动生成，例如「两数之和」的 C++ 模板：

```cpp
#include <oj/io.hpp>

using namespace std;

int main() {
    // Input: one value per line (JSON)
    vector<int> numsInput0 = oj::read<vector<int>>();
    int targetInput1 = oj::read<int>();

    // Write your solution here.
    vector<int> answer = {};
    oj::write(answer);
    return 0;
}
```

| 类型 | 用例里的写法 | C++ | Java | Python | Go | JavaScript |
|---|---|---|---|---|---|---|
| 整数 `INTEGER` | `9` | `int` | `int` | `int` | `int` | `number` |
| 长整数 `LONG` | `10000000000` | `long long` | `long` | `int` | `int64` | `bigint` |
| 小数 `DOUBLE` | `3.14` | `double` | `double` | `float` | `float64` | `number` |
| 布尔值 `BOOLEAN` | `true` | `bool` | `boolean` | `bool` | `bool` | `boolean` |
| 字符串 `STRING` | `"abc"` | `string` | `String` | `str` | `string` | `string` |
| 整数数组 `INTEGER_ARRAY` | `[2,7,11,15]` | `vector<int>` | `int[]` | `list` | `[]int` | 数组 |
| 二维整数数组 `INTEGER_MATRIX` | `[[1,2],[3,4]]` | `vector<vector<int>>` | `int[][]` | `list` | `[][]int` | 数组 |
| 字符串数组 `STRING_ARRAY` | `["a","b"]` | `vector<string>` | `String[]` | `list` | `[]string` | 数组 |
| 链表 `LINKED_LIST` | `[1,2,3]` | `ListNode*` | `ListNode` | `ListNode` | `*ListNode` | `ListNode` |
| 二叉树 `BINARY_TREE` | `[1,null,2,3]`（层序，空位写 `null`） | `TreeNode*` | `TreeNode` | `TreeNode` | `*TreeNode` | `TreeNode` |

链表和二叉树的节点和 LeetCode 一样（`val`、`next` / `left`、`right`），由沙箱镜像里的判题读写库和数组互相转换；空链表、空树写 `[]`。保存用例时会检查每个值的类型（二叉树还检查层序是否合法），任何一个不对整次保存都不动。

## 判题流程

```mermaid
flowchart LR
    A["用户提交代码<br/>QuestionSubmitService"] --> B["存储 WAITING 提交<br/>（提交表即队列）"]
    B --> C["调度器按序领取<br/>JudgeTaskDispatcher"]
    C --> D{"原子抢占<br/>WAITING → RUNNING"}
    D -- "抢占失败" --> X["丢弃任务<br/>防止重复判题"]
    D -- "抢占成功" --> E["CodeSandboxFactory<br/>remote / example"]
    E --> F["沙箱编译执行<br/>用例原文作标准输入"]
    F --> G["JudgeManager<br/>按语言选择策略"]
    G --> H["AbstractJudgeStrategy<br/>执行错误 / 资源限制检查"]
    H --> I["JudgeOutputComparator<br/>JSON 输出类型化比较"]
    I --> J{"终态更新<br/>RUNNING → SUCCEED / FAILED"}
```

- **代码沙箱**：`CodeSandbox` 接口 + 工厂模式按配置切换实现（`remote` 调真实沙箱，`example` 本地模拟）+ 代理模式做日志。
- **判题策略**：策略模式管理各语言的资源补偿，`AbstractJudgeStrategy` 统一处理执行错误和超限。
- **结果语义**：提交状态 `SUCCEED` 表示判题流程完成，不代表通过；最终结论、第一个没通过的用例或沙箱诊断在 `judgeInfo.message`。
- **超时**：调用沙箱的读取超时按用例数和时间上限算，不超过卡住回收的时间，见[代码沙箱接口契约](./docs/sandbox-contract.md)。

## 技术栈

| 技术 | 版本 | 用途 |
|------|------|------|
| Java | 21 | 开发语言（判题任务跑在虚拟线程上） |
| Spring Boot | 3.5.16 | 基础框架 |
| MyBatis-Plus | 3.5.17 | ORM |
| MySQL + Flyway | 8.4 | 数据库；表结构由 Flyway 迁移管理，启动时自动执行 |
| Redis + Spring Session | 7.4 | 登录会话（发版不掉线）；开发和测试默认不连 |
| LangChain4j | 1.24.0 | AI 陪练（DeepSeek，OpenAI 兼容接口） |
| Knife4j | 4.4.0 | 接口文档（OpenAPI 3） |
| Hutool | 5.8.47 | 工具库 |
| Docker Compose | - | 部署（MySQL + Redis + 后端 + 前端 nginx） |

## 快速开始

**前置条件**：JDK 21、Maven 3.6.3+；开发数据库用 Docker 一键启动（或自备 MySQL 8）。clone 后不需要创建任何配置文件。

```bash
# 1. 启动开发数据库（MySQL 8.4，账号 root / oj_dev；首次启动只建空库 oj_db）。
#    同时起一个 Redis，默认用不上：会话在进程里，加 redis profile 才连它（见下面）
docker compose -f deploy/docker-compose.dev.yml up -d

# 2. 启动后端（自动激活 dev profile，默认使用模拟沙箱，监听 127.0.0.1:8102）
#    启动时 Flyway 自动建表；全新的开发库里还会建一个管理员 admin / 12345678
mvn spring-boot:run
```

再按 [my-oj-frontend](https://github.com/Huangjl-cn/my-oj-frontend) 的 README 启动前端（`npm ci && npm run serve`，http://localhost:8080），用 `admin` 登录就能出题、做题。

- **没有 Docker**：自行安装 MySQL 8，建一个空库 `create database oj_db;`，表由后端启动时建；root 密码不是 `oj_dev` 时，用环境变量 `MYSQL_PASSWORD` 覆盖。
- **改表结构**：在 `src/main/resources/db/migration/` 加一个新版本（版本号接着往后排，如 `V10__xxx.sql`），后端启动时自动执行；执行过的版本不能再改。见 [AGENTS.md](./AGENTS.md) 的「数据库结构」。
- **在 IDE 里运行** `MainApplication`：加 VM 参数 `-Dspring.profiles.active=dev`。
- **联调真实沙箱**（[my-oj-sandbox](https://github.com/Huangjl-cn/my-oj-sandbox)）：`CODESANDBOX_TYPE=remote CODESANDBOX_URL=http://<沙箱地址>:8100 mvn spring-boot:run`。开发用的签名密钥对已内置，与沙箱的 dev 配置配对。
- **会话放 Redis**（和线上一样，发版不掉线）：`mvn spring-boot:run -Dspring-boot.run.profiles=dev,redis`，连本机 `localhost:6379`。不加时不需要 Redis。
- **AI 陪练**默认用模拟模型（不需要任何 Key，回复是固定话术）；要联调真实模型，用 `AI_MODE=live mvn spring-boot:run` 启动，再在页面的 AI 设置里保存自己的 DeepSeek Key。
- **其他开发配置**都可以用环境变量覆盖，见 `src/main/resources/application-dev.yml`；也可以在项目根目录建 `config/application-dev.yml`（已被 gitignore）。

接口文档：http://localhost:8102/api/doc.html

## 测试

```bash
mvn test   # 不依赖数据库和沙箱

# 调用真实沙箱的集成测试默认跳过，需要时：
RUN_SANDBOX_TESTS=true CODESANDBOX_URL=http://<沙箱地址>:8100 mvn test -Dtest=CodeSandboxTest
```

## 部署

### 自动部署（日常上线）

由 GitHub Actions 完成，流水线在 `.github/workflows/`：

- **每次 push 和 PR**：`ci.yml` 跑 `mvn verify`。
- **合进 master**：`deploy.yml` 构建 jar，在 GitHub 的 `production` 环境里批准后，通过 SSH 把 jar、Dockerfile 和 `docker-compose.yml` 送到服务器。服务器上的 `deploy/server/deploy.sh` 接手：
  1. 构建镜像 `my-oj-backend:<提交号>`；`docker-compose.yml` 里新加的服务（比如 Redis）还没有容器的，先把它起来、等健康，起不来就停在这里，线上不动；
  2. 把镜像标成 `current` 并重建后端容器，新后端启动时 Flyway 执行还没执行过的表结构迁移（不用再手动执行 SQL）；
  3. 等健康检查 `/api/actuator/health` 通过，不通过就切回上一版本。
- **重新部署旧提交**：Actions → Deploy → Run workflow，填提交号。
- **在服务器上立即切回上一版**：`sudo -u deploy /opt/my-oj-deploy/deploy.sh rollback backend`；`status` 查看当前版本。

前端仓库的部署走同一个 `deploy.sh`（`frontend` 命令）。部署钥匙在服务器上被限定为只能执行这个脚本。

服务器第一次接入自动部署时，用 root 运行一次 `deploy/server/setup-server.sh`（先加 `--check` 只看不改）；以后部署脚本改了，用 `--update` 只换脚本。它会：
- 建部署账号 `deploy` 和部署钥匙；
- 把前端改成版本目录结构；
- 把正在运行的后端记成第一个版本。

### 服务器目录

```
my-oj/
├── docker-compose.yml        # 来自本仓库 deploy/，部署时自动同步
├── .env                      # 秘密，只在服务器上，见下表
├── oj-backend/               # Dockerfile（手动部署用）
├── oj-frontend/
│   ├── nginx.conf            # 来自前端仓库，部署时自动同步
│   ├── www/releases/<时间-提交号>/   # 前端各版本，保留最近 5 个
│   ├── www/current -> releases/...    # 正在用的版本
│   └── certs/、acme-challenge/
└── .deploy/                  # 部署记录和日志（deploy.log）
```

- 启动 MySQL（宿主机 127.0.0.1:3307）、Redis（不映射端口，只有后端连得上）、后端（127.0.0.1:8101）和前端 nginx（80/443）。
- 镜像固定使用 prod profile，接口文档和 SQL 日志关闭。
- 应用使用只授权 `oj_db` 的 `oj_app` 账号；root 只能在容器内登录：`docker exec -it my-oj-db mysql -uroot -p`。账号在首次初始化数据卷时创建。

部署所需的环境变量（写在 `deploy/.env`，不入库）：

| 变量 | 说明 | 秘密 |
|---|---|---|
| `MYSQL_ROOT_PASSWORD` | MySQL root 密码，只用于运维 | 是 |
| `MYSQL_PASSWORD` | 应用账号 `oj_app` 的密码 | 是 |
| `REDIS_PASSWORD` | Redis 的密码，`openssl rand -hex 32` 生成 | 是 |
| `CODESANDBOX_URL` | 沙箱地址，不带 `/executeCode`，如 `http://10.0.0.2:8100` | 否 |
| `CODESANDBOX_AUTH_KEY_ID` | 签名 key-id，与沙箱生产配置一致 | 否 |
| `CODESANDBOX_AUTH_PRIVATE_KEY` | 签名私钥（Base64 PKCS#8），生成方法见[沙箱调用鉴权](./docs/sandbox-auth/README.md) | 是 |
| `AI_KEY_ENCRYPTION_KEY` | 加密用户 AI API Key 的主密钥，`openssl rand -base64 32` 生成；部署后不要更换 | 是 |

### 手动部署（自动部署不可用时）

```bash
mvn clean package
# 把 target/my-oj.jar 和 deploy/oj-backend/Dockerfile 上传到服务器的同一个目录，在那里执行：
docker build -t my-oj-backend:manual .
docker tag my-oj-backend:manual my-oj-backend:current
# 在服务器的 my-oj 目录执行（表结构迁移在后端启动时自动执行）。compose 里新加了服务时先把它起来：docker compose up -d --wait <服务名>
docker compose up -d --no-deps --force-recreate my-oj-backend
docker exec my-oj-frontend nginx -s reload   # 后端换了容器，让 nginx 重新解析地址
```

全新服务器首次部署：上传本仓库的 `deploy/` 目录，复制 `.env.example` 为 `.env` 并填写，按上面的方法构建 `my-oj-backend:current`，执行 `docker compose up -d`（后端启动时建表），再运行 `setup-server.sh` 接入自动部署。线上没有默认管理员：在网站上注册一个账号，再把它设为管理员：

```bash
docker exec -it my-oj-db mysql -uroot -p oj_db -e "update user set userRole = 'admin' where userAccount = '<账号>';"
```

## 项目结构

```
src/main/java/com/hjl/oj/
├── controller/        # HTTP 接口层
├── service/           # 业务逻辑层
├── ai/                # 通用 AI 基础设施：配置、模型创建、Key 加密与校验、调用许可
├── companion/         # AI 陪练：AI Service、分级提示、工具、护栏、记忆、提示词
├── judge/             # 判题模块（核心）
│   ├── codesandbox/   # 代码沙箱：工厂 + 代理模式、请求签名
│   ├── queue/         # 判题调度器：按序派发、并发限制、卡死恢复
│   └── strategy/      # 判题策略：策略模式
├── mapper/            # MyBatis-Plus 数据访问层
├── model/             # dto / entity / enums / vo
├── aop/               # 请求日志、权限校验切面（@AuthCheck）
├── annotation/        # 自定义注解
├── config/            # 配置类（JSON、MyBatis-Plus、沙箱签名等）
├── common/            # 统一返回、错误码
├── constant/          # 常量
├── exception/         # 业务异常与全局异常处理
└── utils/             # 工具类
```

## 相关仓库

| 仓库 | 说明 |
|---|---|
| [my-oj-frontend](https://github.com/Huangjl-cn/my-oj-frontend) | 前端：Vue 3 + Monaco，有自己的 CI 和部署流水线，部署时同样调用服务器上的 `deploy.sh` |
| [my-oj-sandbox](https://github.com/Huangjl-cn/my-oj-sandbox) | 代码沙箱：在 Docker 容器里隔离编译、运行用户代码，每种语言的镜像里有判题读写库。本地联调见上面的「联调真实沙箱」 |

## 更多文档

- [代码沙箱接口契约](./docs/sandbox-contract.md)（请求和响应、各语言的判题读写库、超时）
- [判题用例和标程](./docs/frontend/judge-cases.md)（值类型、链表和二叉树的写法与校验规则）
- [沙箱调用鉴权](./docs/sandbox-auth/README.md)（ECDSA 签名、密钥生成与轮换）
- [前端对接说明](./docs/frontend/)（含 [AI 陪练](./docs/frontend/ai-companion.md)）
- [开发约定](./AGENTS.md)（架构、配置、测试、提交规范）
- [数据库表结构迁移](./src/main/resources/db/migration/)

## License

[MIT](./LICENSE)
