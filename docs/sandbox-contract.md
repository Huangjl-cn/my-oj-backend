# 代码沙箱接口契约

本文是后端调用 [my-oj-sandbox](https://github.com/Huangjl-cn/my-oj-sandbox) 的接口约定。沙箱只负责编译、执行和收集原始输出，不理解 OJ 的值类型，也不接收预期答案；判题（类型化比较、时间和内存判定）全部在后端完成。

改动接口时两个仓库要同时修改本文和沙箱的对应实现。

## 调用方式

| 项 | 值 |
|---|---|
| 地址 | `POST {codesandbox.url}/executeCode`（判题用 v2：`POST {codesandbox.url}/v2/executeCode`，见下面「v2：只带输入的指纹」），`codesandbox.url` 不带 `/executeCode` 后缀 |
| 请求体 | JSON，UTF-8 |
| 鉴权 | 四个签名请求头，见 [沙箱调用鉴权](./sandbox-auth/README.md) |
| 超时 | 连接超时是 `codesandbox.timeout`（毫秒）；读取超时是它再加上用例数 ×（单用例墙钟上限 + 1 秒），见下面的「资源限制」 |
| 探活 | `GET /health`，不需要鉴权；进程能接请求就返回 200。判题因为沙箱出错暂停以后，后端用它看沙箱回来了没有（2 秒没回当作连不上，不通就每 2 秒再探），通了才接着派提交 |

后端实现：`judge/codesandbox/impl/RemoteCodeSandbox`；沙箱实现：`controller/MainController` → `sandbox/dispatch/DockerCodeSandboxDispatcher`。

## 请求

```json
{
  "code": "用户提交的完整代码",
  "language": "java",
  "timeLimit": 3000,
  "memoryLimit": 262144,
  "cases": [
    { "input": "[2,7,11,15]\n9\n" },
    { "input": "[3,2,4]\n6\n" }
  ]
}
```

- `language`：`java`、`cpp`、`go`、`python`、`javascript`。两边各有一份语言枚举，增减语言时要同时修改。
- `cases`：每个元素是一次程序运行，`input` 原样作为程序的标准输入。后端把用例表里存的输入原文（一个参数一行、每个值写成 JSON，字符串带引号转义，数组、矩阵是 JSON 数组）加上末尾换行放进来，各语言的初始代码模板（`QuestionStarterCodeDefaults`）按行读。出题时用标程生成预期输出也走这个接口。
- `timeLimit`：每个用例的 CPU 时间上限，毫秒，已经加上语言补偿（`JudgeStrategy.timeLimitWithAllowance`）。不传时沙箱用 8000，最大 10000。
- `memoryLimit`：用户代码容器的内存上限，KB：题目的内存限制加上语言补偿，夹在 64MB 到 256MB 之间（`JudgeManager.sandboxMemoryLimit`）。不传时沙箱用默认值 256MB，超过 256MB 按 256MB，低于 64MB 按 64MB，不是正数时返回 `status = 4`。判内存超限仍由后端按沙箱测到的峰值判；容器上限只是保护整台机器：沙箱和后端、MySQL 在同一台 1.6G 内存的机器上，两个判题容器一起吃满也不能把它们挤掉，所以内存不够时内核先杀编译器和用户程序（编译容器 `oom_score_adj` 1000；运行容器里用户程序是 1000，runner 和容器的 1 号进程是 -1000，不会被杀）。
- 旧字段 `cases[].args`（追加在运行命令后的参数）沙箱仍然接受，后端已不再发送。

沙箱必须遵守：

1. 一次请求只编译一次，按 `cases` 顺序逐条运行，一个用例没通过就停下。
2. 标准输入原样交给程序：空格、换行、引号、`$(command)` 这类文本和中文都不变；空输入就是直接读到 EOF。
3. CPU 时间超过 `timeLimit` 就结束程序；墙钟时间（`timeLimit × 2 + 1` 秒）兜住只睡眠、不占 CPU 的程序。

## v2：只带输入的指纹

一道题的用例输入最多 16MB，每次判题都整份发过去，后端读库、写 JSON，沙箱读请求体验签、解析成字符串，再写成文件，内存一下子涨几十 MB。v2 接口让用例只带标准输入的指纹，沙箱按指纹在磁盘上缓存输入：

```json
{
  "code": "…", "language": "java", "timeLimit": 3000, "memoryLimit": 262144,
  "cases": [
    { "inputHash": "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08" },
    { "input": "[3,2,4]\n6\n", "inputHash": "…" },
    { "input": "1\n" }
  ]
}
```

- `inputHash`：标准输入（UTF-8 字节）的 SHA-256，小写十六进制。后端用的是用例表的生成列 `stdinHash`（`input` 加末尾换行，MySQL 自动算，见 `V25__judge_case_stdin_hash.sql`），补发原文时按原文重算。
- 只带 `inputHash`：沙箱缓存里有就用（复制成用例的输入文件，不读进内存），没有就**整个请求不执行**，回 HTTP 409 和缺的指纹：`{"missing": ["…", "…"]}`。后端带上这些的原文（和指纹）再发一次；补发时又碰上缺的（刚被挤出缓存）就全部带上原文再发。
- 带 `input` 和 `inputHash`：沙箱核对指纹，对不上回 HTTP 400；对上了存进缓存，照常执行。
- 只带 `input`：和 v1 一样，不缓存。
- 缓存在沙箱的磁盘上（`codesandbox.case-cache.dir`，默认沙箱工作目录下的 `case-cache`，服务器上是 `/var/lib/oj-code-sandbox/case-cache`），总量超过 `codesandbox.case-cache.max-bytes`（默认 256MB）时按最后用到的时间删最旧的；删了只是下次要补发。
- 后端（`RemoteCodeSandbox`）：有只带指纹的用例才走 v2；沙箱回 404（还不认 v2 的旧版本）就带上全部原文走 v1，之后 10 分钟内都直接走 v1。所以先上后端、先上沙箱都行，旧沙箱不会拿空输入跑。v2 的其余规则（签名、限流、响应、错误）和 v1 一样。
- 标程运行仍然带原文走 v1（用例可能还没保存）。

## 响应

```json
{
  "outputList": ["[0,1]", "[1,2]"],
  "message": "执行成功",
  "status": 1,
  "judgeInfo": {
    "message": null,
    "time": 12,
    "memory": 20480
  }
}
```

| 字段 | 含义 |
|---|---|
| `status` | `1` 执行成功、`2` 编译错误、`3` 运行错误（含超时和输出超限）、`4` 系统错误 |
| `outputList` | 每条用例的原始标准输出，顺序与 `cases` 一致；沙箱不得修改空格、换行或格式 |
| `message` | 执行流程的简短说明，不用于判题 |
| `judgeInfo.message` | 失败时第一行是结论，后面是诊断（已清洗掉宿主机路径）：`Compile Error`、`Runtime Error`、`Time Limit Exceeded`、`Memory Limit Exceeded`、`Output Limit Exceeded`、`System Error` |
| `judgeInfo.time` | 所有用例中最大的 CPU 时间（用户态加内核态），单位毫秒；不含睡眠和等待 |
| `judgeInfo.memory` | 所有用例中最大的常驻内存峰值，单位 KB；不含页缓存 |

请求参数不合法（如语言不支持、`cases` 为空）时，沙箱同样返回 HTTP 200 和 `status = 4`。

## 错误响应

鉴权失败时沙箱返回 HTTP 401：

```json
{"code":401,"message":"unauthorized: <原因>"}
```

请求体超过 40MB 时返回 HTTP 413；沙箱同时在处理的执行请求已经有 4 个时返回 HTTP 503（`codesandbox.max-concurrent-requests`）。503 在验签之前判断，不读请求体；413 在查过请求头之后判断（带了 Content-Length 就不用读请求体）：

```json
{"code":413,"message":"request body too large"}
{"code":503,"message":"sandbox busy"}
```

后端一次最多发 16MB 用例输入（JSON 转义后最多翻倍），碰不到 413；同时最多发 2 个请求（判题和标程运行共用 2 个名额），只有后端等超时了、沙箱那边还在跑的时候才可能碰到 503。

后端只把 HTTP 200、`status` 为 1～3 的响应当执行结果；401、413、5xx（包括 503）、连不上、超时、响应读不懂、`status = 4` 都算「沙箱没给出结果」（`SandboxUnavailableException`）：判题时提交退回排队、暂停派发一会儿再试，派满 `judge.queue.max-attempts` 次才判系统错误。所以沙箱重启、短暂出错时排队的提交只是等一会儿。

## 执行环境中的 JSON 库

初始代码模板用 JSON 解析每行输入、输出答案。Python、JavaScript、Go 使用标准库；Java 和 C++ 依赖沙箱镜像内置的库：

| 语言 | 库 | 位置 |
|---|---|---|
| Java | Gson | `/opt/libs/gson.jar`，编译和运行时都在 classpath 中 |
| C++ | 判题读写库 | `#include <oj/io.hpp>`，`oj::read<类型>()` 读一行、`oj::write(答案)` 打印；JSON 的解析和生成预先编译在镜像里 |
| 五种语言 | 判题读写库：链表、二叉树 | 和 LeetCode 一样的 `ListNode` / `TreeNode`，和用例里的数组互相转换。C++ `oj/list.hpp`、`oj/tree.hpp`；Java `oj.io.*`（`Json.gson()`）；Python `from oj import ...`；JavaScript `require("oj")`；Go `import "oj"` |

C++ 读写库输出的格式和 nlohmann/json 一样，支持基本类型和由它们组合出来的数组（任意层）、可空值、对象，另有链表和二叉树；加新的值类型时 C++ 一般只要在 `QuestionStarterCodeDefaults.cppType` 里写类型名。C++ 模板写了 `using namespace std;`，类型写成 `vector<int>`、`string`。镜像里也还有 nlohmann/json（`#include <nlohmann/json.hpp>`），以前的代码照常能编译，只是慢。所有 C++ 代码编译时都强制带上 `bits/stdc++.h`（预编译好的），不写 include 也能用标准库。

库的版本、支持的类型和镜像构建方式以沙箱仓库的 `docs/sandbox-images.md` 为准。镜像在构建时安装依赖，运行用户代码时禁止联网。

## 资源限制

CPU 时间上限由请求的 `timeLimit` 决定，运行容器的内存上限由 `memoryLimit` 决定（默认 256MB，用光时判内存超限），编译容器固定 512MB；进程数、编译超时（30 秒）、输出大小（每个用例 1MB）等由沙箱统一设定，具体数值见沙箱仓库。沙箱同一时间最多编译 2 份代码（直接 include nlohmann/json 的 C++ 代码单独编译），等编译名额最多 30 秒，等不到返回系统错误。

沙箱处理一次请求最长要「等编译名额 30 秒 + 编译超时 30 秒 + 用例数 ×（单用例墙钟上限 + 1 秒）」，墙钟上限是 CPU 时间上限的两倍加 1 秒。后端的读取超时按这个算（`RemoteCodeSandbox.readTimeoutMillis`）：和用例数无关的部分配在 `codesandbox.timeout`（70 秒，比 60 秒多出建删容器的余量），再按请求的用例数和时间上限加上后一项；但不超过判题卡死回收的时间（`judge.queue.stale-running-minutes` 减 1 分钟），否则同一个提交会被重新排队判两次。沙箱的这些数值改了，要一起改这里和 `readTimeoutMillis`。
