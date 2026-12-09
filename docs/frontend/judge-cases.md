# 判题用例和标程：前端对接说明

每道题声明一次输入参数和输出类型；用例是**原文**：输入就是程序从标准输入读到的内容（一个参数一行，每个值写成 JSON，字符串带引号），预期输出是一个 JSON 值。返回格式与其他接口一致（`{code, data, message}`），Long 字段（id、字节数、时间）序列化成字符串。

## 值类型

```http
GET /api/question/supported-judge-types
```

`data` 是数组，每项 `{value, text, category, dimensions, elementType}`，如 `{"value":"INTEGER_ARRAY","text":"整数数组","category":"ARRAY","dimensions":1,"elementType":"INTEGER"}`。提交用 `value`，展示用 `text`，前端不另外维护类型表。现有类型：`INTEGER`、`LONG`、`DOUBLE`、`BOOLEAN`、`STRING`、`INTEGER_ARRAY`、`INTEGER_MATRIX`、`STRING_ARRAY`、`LINKED_LIST`、`BINARY_TREE`。`LONG` 写成 JSON 整数或十进制字符串都行；`DOUBLE` 判题按 `1e-6` 的绝对误差比较。

链表和二叉树和 LeetCode 一样写成数组，节点的值是 int：

| 类型 | `category` | 写法 | 规则 |
|---|---|---|---|
| `LINKED_LIST` 链表 | `LIST` | `[1,2,3]`，空链表 `[]` | 和整数数组一样 |
| `BINARY_TREE` 二叉树 | `TREE` | 按层序，空位写 `null`：`[1,null,2,3]`，空树 `[]` | 元素是整数或 `null`；第一个不能是 `null`；从根开始数空位，每个非空节点带来左右两个空位，空位用完了还有非空元素就不合法（如 `[1,null,null,2]`）；末尾多写的 `null` 可以 |

判题时二叉树去掉两边末尾的 `null` 再比；程序把空链表、空树打印成 `null` 也算 `[]`。前端校验二叉树要按 `category` 走上面的规则，不能只看 `dimensions` 和 `elementType`（它们和整数数组一样，旧页面会把 `null` 报成不是整数）。

## 编辑回填

```http
GET /api/question/get?id=题目ID        （作者或管理员）
```

`data`（`QuestionManageVO`）里：

| 字段 | 说明 |
|---|---|
| `judgeCase` | `{inputDefinitions: [{name, type}], outputDefinition: {type}}` |
| `judgeCases` | 用例，按顺序。2 万字符以内的内容直接给全文（`input`、`expectedOutput`）；更长的为 `null`，只给开头 200 个字符（`inputPreview`、`outputPreview`）和字节数（`inputBytes`、`outputBytes`）。另有 `id`、`inputSource`（`manual` / `upload`）、`outputSource`（`manual` / `upload` / `standard`）、`verified`（保存时和标程核对一致） |
| `standardLanguage` / `standardCode` | 标程，没有为 `null` |

大用例的全文：

```http
GET /api/question/judge-case/get?id=用例ID   （题目作者或管理员）
```

## 保存

`POST /api/question/add`、`/edit`、`/update` 带：

```json
{
  "judgeCase": {
    "inputDefinitions": [{"name": "nums", "type": "INTEGER_ARRAY"}, {"name": "target", "type": "INTEGER"}],
    "outputDefinition": {"type": "INTEGER_ARRAY"}
  },
  "judgeCases": [
    {"id": "2127...01", "inputSource": "manual", "outputSource": "standard", "verified": true},
    {"id": "2127...02", "input": "[3,2,4]\n6", "inputSource": "manual", "outputSource": "manual", "verified": false},
    {"input": "[3,3]\n6", "expectedOutput": "[0,1]", "inputSource": "upload", "outputSource": "upload"}
  ],
  "standardLanguage": "python",
  "standardCode": "import json\n..."
}
```

- `judgeCases` 是保存后的全部用例，按顺序：已保存且没改的只带 `id`；改了的带 `id` 和改了的那一项；新的不带 `id`。列表里没有的旧用例会被删掉。
- 新建题目、或者改了参数定义 / 输出类型时必须带 `judgeCases`（旧用例会按新定义重新检查）。
- `standardLanguage` 不传表示不改，传空串表示去掉标程。
- 后端会检查每个用例：输入的行数等于参数个数，每行、预期输出都是对应类型的值。任何一个不合格，整次保存都不改，`message` 指出位置，如「第 3 个用例：nums 第 2 个元素不是整数」。
- 上限：200 个用例；单个输入 8MB，单个预期输出 1MB，全部合计 16MB。

## 用标程跑用例

```http
POST /api/question/judge-case/standard-run
```

```json
{
  "questionId": "2127...",
  "mode": "generate",
  "language": "python",
  "code": "...",
  "judgeCase": {"inputDefinitions": [...], "outputDefinition": {...}},
  "judgeConfig": {"timeLimit": 1000},
  "cases": [
    {"key": "case-1", "id": "2127...01"},
    {"key": "case-2", "input": "[3,2,4]\n6", "expectedOutput": "[1,2]"}
  ]
}
```

- `mode`：`generate` 生成预期输出，`verify` 和已有的预期输出核对。`key` 是页面上的标识，结果按它对回去。
- 已保存且没改的部分只传 `id`（从库里取）；页面上还没保存的带内容。新建题目不传 `questionId`，用例全部带内容。
- 返回任务 id（字符串）。任务在后台排队，同一时间只跑一个，和判题共用沙箱名额；后端重启或半小时后任务就没了，跑完、结果全部给了页面以后再过 1 分钟也就没了（页面拿到 `done` / `failed` 就不要再轮询）。
- 每人同时只能有一个没跑完的任务（「你还有一个标程运行没跑完，等它跑完再来」），全站排着的最多 3 个（「标程运行排队的人太多，稍后再试」），都返回 `42930`。沙箱出错时任务失败，`message` 是「沙箱出错，稍后再试」。

```http
GET /api/question/judge-case/standard-run/get?taskId=任务ID&from=已经拿到的结果个数
```

`data`：`status`（`waiting` / `running` / `done` / `failed`）、`message`（整体失败的原因，如编译错误）、`total`、`finished`、`maxTime`（最长 CPU 时间，毫秒）、`results`（从第 `from` 个开始的新结果，每个 `{key, ok, output, same, message}`：`output` 是整理成紧凑 JSON 的标程输出；`same` 只在核对时有，没有预期输出时为 `null`；没跑成时 `ok` 为 `false`，`message` 是原因，如「超时：…」）。

## 展示与安全

公开的题目详情（`QuestionVO`）不带用例和标程；只有作者和管理员能拿到。
