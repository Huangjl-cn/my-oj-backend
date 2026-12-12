# AI 陪练前端对接说明

做题页上的 AI 陪练：提交后会说话，可以聊天、选中代码提问、按档位要提示、看答案，还能提出代码修改（用户预览后再应用）。同一道题可以开多段对话。模型调用的费用走用户自己的 DeepSeek API Key。

所有接口都要求登录，返回格式与其他接口一致（`{code, data, message}`，`code === 0` 为成功），只有流式接口（`chat`、`solution`、`hint/stream`、`compact/stream`）返回 SSE。

## 一、进入题目

```http
GET /api/companion/session?questionId=题目ID
```

`data` 主要字段：

| 字段 | 说明 |
|---|---|
| `conversationId` | 当前对话。`chat` / `hint` / `solution` / `compact` 都带上它。**可能为空**：这个接口只读，不建会话和对话（每打开一道题都会调），第一次来的题没有对话；要说话时先 `POST /api/companion/conversation` 开一段，用返回的 `conversationId`。调档、提交后反应会自己建 |
| `hintLevel` / `effectiveLevel` | 提示档位 0-3（3 表示看过答案）/ 实际生效档位（有问必答模式下为 3） |
| `hintMode` | `guided` 按档位 / `direct` 有问必答 |
| `thinkingEffort` | 思考强度 `none` / `low`（默认）/ `high` / `max`，输入框下面调，改用 `PUT /api/ai/setting` |
| `hintSteps` | 4 档的 `{level, title, description, codeScope}`，下标即档位：`description` 是会说到哪，`codeScope` 是能帮你改代码到哪 |
| `canCallModel` | 为 `false` 时没配 Key，引导用户去设置（提交后的反应仍可用，会返回兜底话术） |
| `mockMode` | 开发环境的模拟模式，回复是固定话术 |
| `personaName` | 陪练的名字 |
| `contextUsage` | 当前对话的 `{usedTokens, limitTokens, ratio, compactRatio, compactTokens, estimated}`：`compactTokens` 是到多少 token 自动压缩，`compactRatio` = `compactTokens / limitTokens`；用户关了自动压缩时 `compactTokens` 为空，只在 `compactRatio`（窗口的 80%）时压 |
| `messages` / `hasMoreMessages` | 当前对话最近的消息（按时间正序）；往前翻用 `GET /api/companion/messages?conversationId=&beforeId=最早一条的id` |

消息 `type`：`chat` 聊天、`hint` 提示、`reaction` 提交后反应、`solution` 参考解法、`compaction` 压缩上下文（`content` 是压缩出的摘要，可以折叠展示）。用户选中代码提问时，消息带 `quote: {startLine, endLine, code}`。鸭鸭的回答带 `thinking`（思考过程，没开思考时为 null），聊天面板里直接展示。

## 二、对话

每道题可以有多段对话，各有各的记忆和上下文占用；提示档位按题目算，不随对话变化。

```http
GET  /api/companion/conversations?questionId=      # 对话列表：{id, title, messageCount, active, createTime, updateTime}，最近活跃的在前；还没有会话时是空的（不建）
POST /api/companion/conversation         { "questionId": "..." }       # 新对话；当前对话还没有消息时沿用它
PUT  /api/companion/conversation/active  { "conversationId": "..." }   # 切回之前的对话
```

- 后两个接口都返回切换后的会话（字段同「进入题目」），直接替换前端状态。
- `title` 是第一次提问的开头，还没提问时为空，可以显示成创建时间。
- 切走时，没有任何消息的当前对话会被删掉；在某段对话里聊天、要提示也会把它设为当前对话。
- 提交后的反应记在当前对话里。

### 删除对话

```http
POST /api/companion/conversation/delete   { "conversationId": "..." }
```

物理删除：对话、消息、鸭鸭的记忆和轨迹一起删，找不回来；已经存进笔记的内容不受影响。删的是当前对话时换成本题最近的另一段，没有就开一段新的。返回删完后的会话（同 `GET /session`）。鸭鸭正在回答时返回 `42900`。

### 轨迹

```http
GET /api/companion/trace?conversationId=...
```

返回 `{conversationId, title, recordedFromStart, fromMemory, systemPrompts, toolSets, turns}`：

- `turns[]`：每一轮 `{id, type, status, userText, context, systemPromptIndex, toolSetIndex, messageId, error, startTime, durationMs, steps}`。`type` 是 chat / hint / solution / reaction / compaction；`status` 是 running / ok / error / fallback（提交后反应用了兜底话术）；`context` 是发给模型的用户消息里除「用户说」以外的各段 `{title, text}`（场景、当前提示状态、用户当前代码……）。
- `steps[]`：按开始时间排，`kind` 为 `model`（`name` 模型名，`output` 正文，`thinking`，`toolCalls[{name, arguments}]`，`inputTokens` / `cachedTokens` / `outputTokens`，`finishReason`）或 `tool`（`name` 工具名，`input` 参数 JSON，`output` 结果）；都有 `startTime`、`durationMs`、出错时的 `error`。
- `systemPrompts`、`toolSets` 去重存放，各轮按下标引用；没调用模型的一轮下标为空。`toolSets[]` 里每个工具是 `{name, description, parameters[{name, type, description, required}]}`。
- `recordedFromStart` 为 false：对话开始于记录轨迹之前，更早的部分没有；`fromMemory` 为 true：这段对话没有记录，各轮是从鸭鸭的记忆还原的，没有时间和 token。

## 三、提示档位

档位表示陪练最多透露多少、能对代码做什么，由用户自己调；陪练判断用户是没思路还是代码有 bug，用户看不到这个方向。

| 档位 | 会说到哪 | 能改代码 |
|---|---|---|
| 0 不插手 | 理清题意、解释报错 | 不改 |
| 1 搭把手（新题默认） | 方向和关键，或问题在哪一块 | 修语法、加批注、搭框架（签名、空实现、调用、读写输入输出、调试打印） |
| 2 手把手 | 算法和步骤，或反例、出错的行 | 再加：写用户点名的那部分实现（不限行数，不能整体替换） |
| 3 看答案 | 完整参考代码 | 不限 |

- 档位选择器展示 0-2 档；「看答案」单独一个入口，点击时二次确认，走 `solution`。
- 调档：`PUT /api/companion/level`，`{questionId, level: 0-2}`，只改档位，不生成内容。
- 一处修改改的是什么由后端按内容判断（修语法 / 批注 / 框架 / 解题逻辑），不看行数，越档的不采用。
- 用户要的超出当前档位时（让鸭鸭写实现、改代码被拦下），聊天的 `done` 和提示的返回里带 `levelSuggestion: {level, title, reason}`：在回答下面放「调到 {title}」的按钮，`reason` 是要做的事（如「写解题逻辑」）。按钮调档后重发刚才那句（提示就再要一条）；`level` 为 3 时走「看答案」。只在当次回答里给，不存库。
- 要一条提示（流式，事件和聊天一样，见第五节）：

```http
POST /api/companion/hint/stream
Accept: text/event-stream, application/json
{ "conversationId": "...", "snapshot": { ...见下文 } }
```

按当前档位给一条提示，不改变档位；提示的字和聊天一样一段段推过来（`thinking`、`delta`），附带的修改在 `edits`，最后 `done` 的 `messageLevel` 是这条提示按哪一档给的（消息的 `hintLevel`）。搭把手、手把手分第一步、第二步，按这段对话里这一档给过几条提示由后端决定；这一档给过一条以后再要、或者附带的修改被档位拦下时，`done` 里带 `levelSuggestion`。

旧的一次性接口 `POST /api/companion/hint` 还在（还没刷新的旧页面用），等模型写完整条再返回 `{messageId, hintLevel, stepTitle, message, codeEdits, contextUsage, levelSuggestion}`。

## 四、提交后的反应

判题轮询拿到终态（不再是判题中）后调用：

```http
POST /api/companion/react
{ "submissionId": "..." }
```

返回 `{messageId, submissionId, mood, moodIntensity, conversationId, message, fallback}`（后端在后台线程里等模型，不占请求线程，接口照常是一次性返回）。用户在 AI 设置里关了「提交后点评」（`submitReaction` 为 `false`）时前端不要调；调了返回 `data: null`（不调用模型、不留记录）。同一次提交重复调用返回同一条结果，可以放心重试（两个标签页同时调，后来的等着用同一个结果，只调用一次模型）；全站同时等模型的太多时直接用兜底话术（`fallback` 为 true）；`conversationId` 不是前端正在展示的对话时（比如另一个标签页切过对话），不要插进当前列表；前端还没有对话（`conversationId` 为空）时，反应建的就是当前对话，用它。

建议：判题结果一到，先立刻按结果播一个小动作（零延迟），等接口返回后再换成 `mood` 对应的动画并弹出气泡。`mood` 的取值：

| mood | 心情 | mood | 心情 |
|---|---|---|---|
| `excited` | 兴奋 | `encouraging` | 打气 |
| `proud` | 骄傲 | `playful` | 调皮 |
| `surprised` | 惊喜 | `nervous` | 紧张 |
| `thoughtful` | 若有所思 | `confused` | 困惑 |
| `sympathetic` | 心疼 | | |

`moodIntensity` 为 1-3，可以用来调动画幅度。

## 五、聊天、看答案、提示（SSE）

```http
POST /api/companion/chat
Accept: text/event-stream, application/json
{ "conversationId": "...", "message": "这里为什么超时？", "quote": { "startLine": 8, "endLine": 10, "code": "..." }, "snapshot": { ... } }

POST /api/companion/solution
Accept: text/event-stream, application/json
{ "conversationId": "...", "snapshot": { ... } }
```

`quote` 是用户选中代码后提问时引用的那一段（可省略），`code` 最多 4000 个字符。

**用 `fetch` 读取流**（`EventSource` 只能发 GET）。开始推流前就出错（没配 Key、上一条还在处理、参数错误等）时，响应是普通 JSON：先看响应头 `Content-Type`，是 `application/json` 就按普通错误处理。推流开始以后出的错都是 `error` 事件。

事件（每个事件的 `data` 都是 JSON）：

| event | data | 说明 |
|---|---|---|
| `compacting` | `{done, total}` | 回答前要先压缩上下文：一共 `total` 段，整理完了 `done` 段（开始时 `done` 为 0，每整理完一段推一次）。长对话关了自动压缩时要整理十来段，可能要好几分钟，可以显示「先整理之前的对话（2/5）」 |
| `thinking` | `{text}` | 思考过程片段：开了思考（或看答案）时先于正文推送 |
| `delta` | `{text}` | 回答正文片段，依次拼接 |
| `edits` | 代码修改建议，见下文 | 回答里提出了修改时才有，在 `done` 之前 |
| `notes` | 笔记提议（`NoteProposal` 数组），见「笔记」一节 | 只有聊天时，提议了新建或修改笔记才有，在 `done` 之前 |
| `done` | `{messageId, hintLevel, messageLevel, contextUsage, compacted, levelSuggestion}` | 结束；`hintLevel` 是回答后的档位，`messageLevel` 是这条回答按哪一档给的（提示、看答案，聊天为 null）；`compacted` 为 true 表示这次回答前自动整理过记忆；`levelSuggestion` 见「提示档位」 |
| `error` | `{code, message}` | 出错，之后流结束 |

同一个用户同一时间只能有一个进行中的 AI 请求，返回 `42900` 时提示"上一条还在处理"。页面中途断开（切题、关页面）时，后端照常把这条回答做完、存好，做完之前这个人再发会收到 `42900`。

## 六、代码快照与修改建议

每次 `chat` / `hint` / `solution` 都带上编辑器当前状态：

```json
{
  "code": "编辑器里的完整代码（原样）",
  "language": "java",
  "cursorLine": 12,
  "selectionStartLine": 10,
  "selectionEndLine": 14
}
```

行号从 1 开始，没有选中时 `selectionStartLine` / `selectionEndLine` 不传。

修改建议（`edits` 事件、`hint` 返回的 `codeEdits`、消息里的 `codeEdits`）：

```json
{
  "baseHash": "请求里那份 code 的 SHA-256（十六进制）",
  "edits": [
    {
      "kind": "replace", "oldText": "...", "newText": "...", "startLine": 8, "reason": "这里少了分号",
      "diff": {
        "added": 1, "removed": 1, "truncated": false,
        "lines": [
          { "type": "keep", "oldLine": 7, "newLine": 7, "text": "    int a = 1;" },
          { "type": "del", "oldLine": 8, "newLine": null, "text": "    int b = 2" },
          { "type": "add", "oldLine": null, "newLine": 8, "text": "    int b = 2;" }
        ]
      }
    }
  ],
  "resultCode": "依次应用全部修改后的完整代码（换行为 \\n）",
  "status": "pending"
}
```

- `diff`：这处修改按整行比较的结果，改动前后各带 3 行没变的作上下文；两处改动之间没变的行超过 6 行时，中间用一行 `{"type": "gap"}` 代替。`replace` 比较的是原文所在的整行，`rewrite` 比较的是整份代码。逐行改动最多 400 行，超出时 `truncated` 为 true（`added` / `removed` 仍是全部的）。旧消息没有 `diff`。
- `status`：`pending` 还没处理 / `accepted` 已接受 / `rejected` 已拒绝。旧消息没有（为 null）。

应用方式：

1. 用 Monaco 的对比编辑器展示 `当前代码` 与 `resultCode` 的差异，顶部放「拒绝 / 接受」，每处的 `reason` 作为说明展示。
2. 点「接受」前，对编辑器当前内容算 SHA-256 与 `baseHash` 比较：
   - 一致：用 `executeEdits` 把整段替换为 `resultCode`（进入撤销栈，Ctrl+Z 可以撤销）。
   - 不一致：说明用户在模型思考期间改过代码。逐处在当前代码里查找 `oldText`（唯一时替换为 `newText`），找不到的跳过，全都找不到就不能应用。`kind` 为 `rewrite` 时是整体替换，提示用户会覆盖之后的改动。
3. 接受或拒绝后告诉后端，消息上的 `status` 随之改变，刷新后照样显示：

```http
POST /api/companion/code-edit/decide   { "messageId": "...", "decision": "accepted" }
```

`decision` 是 `accepted` 或 `rejected`，返回改完的建议。已拒绝的还可以改成接受；已接受的不再变（撤回用编辑器的 Ctrl+Z），重复调用直接返回。

### 笔记

聊天时鸭鸭可以查看用户的笔记（本题的、按关键词搜全部的、读某一篇），也可以提议新建或修改。提议不会直接写进笔记：随回答一起推送（`notes` 事件），也保存在消息的 `noteEdits` 里，用户预览后点「接受」才写入，点「拒绝」只做个标记。

```json
{
  "kind": "update",
  "noteId": "...",
  "baseVersion": 3,
  "title": "应用后的标题",
  "previousTitle": "修改前的标题",
  "questionId": "...",
  "questionTitle": "两数之和",
  "changes": [{ "kind": "replace", "oldText": "...", "newText": "...", "reason": "..." }],
  "content": "提议时算好的全文",
  "reason": "一句话说明",
  "diff": { "added": 3, "removed": 1, "truncated": false, "lines": [] },
  "applied": false,
  "rejected": false
}
```

- `kind` 为 `create` 时是新建：没有 `noteId`（应用后填上）、`baseVersion` 和 `changes`，`questionId` 为空表示自由笔记。
- `changes[].kind`：`replace` 替换一段原文、`append` 追加到末尾、`rewrite` 整篇改写。
- `diff`：提议前后的正文按行比较，格式和代码修改的 `diff` 一样；新建的全是加上的行。旧消息没有。
- `rejected`：用户点过「拒绝」。之后再应用会清掉。

预览和应用（下标 `index` 是这条提议在 `noteEdits` 里的位置）：

```http
GET  /api/companion/note/preview?messageId=...&index=0
POST /api/companion/note/apply   { "messageId": "...", "index": 0, "overwrite": false }
POST /api/companion/note/reject  { "messageId": "...", "index": 0 }
```

预览按笔记现在的内容算出应用后的样子，返回 `{status, proposal, title, content, currentContent, skipped, noteId}`。笔记在提议之后又被改过时（版本号对不上），后端按 `changes` 在新内容上重新应用：

| status | 含义 | 应用 |
|---|---|---|
| `ready` | 可以直接应用 | 直接应用 |
| `rebased` | 笔记在这之后改过，修改都重新对上了 | 直接应用 |
| `partial` | 有 `skipped` 处原文对不上了 | 跳过对不上的，应用其余的 |
| `overwrite` | 笔记在这之后改过，而提议要整篇改写 | 要用户确认，带 `overwrite: true` |
| `stale` | 修改都对不上了 | 不能应用（40900），让鸭鸭重新改 |
| `missing` | 笔记已经删了 | 不能应用（40400） |
| `applied` | 已经应用过 | 重复应用直接返回那篇笔记，不会再建一篇 |

应用返回 `{note, proposal, skipped}`：`note` 是写好的笔记（`NoteVO`），`proposal` 已标记 `applied`。拒绝返回标记了 `rejected` 的提议，已经应用过的不变。还没到「看答案」档位时，后端会拒绝把解题逻辑写进提议的代码块（框架和照抄用户自己的代码不算）。

## 七、记忆与上下文占用

- 上下文占用到了 `compactTokens`（默认 6.4 万 token；窗口小的模型是窗口的 80%，取先到的）时，后端在下一次回答（聊天、提示、看答案）前自动压缩上下文，流里先推 `compacting` 进度；至少攒够 4 轮新对话才压，最近几轮本身就很长时不会每轮都压。全站同时等模型的太多时这一轮先不压，下一轮再说。
- 用户在 AI 设置里关了自动压缩（`autoCompact: false`）时只在快满（窗口的 80%）时压：到了窗口上限模型会直接拒绝请求。
- 压缩后的笔记（`compaction` 消息的正文）最后一节是「用户问过的问题（原文）」：上一次压缩以来用户问的全部原文附上（不截断、不限条数，保留换行）；更早的在 2 万字以内从最近的往前附，再早的只在笔记里。
- 记忆和上下文占用按对话算，新对话从零开始。
- 手动整理：`POST /api/companion/compact/stream`，`{conversationId}`，SSE：先推 `compacting` 进度，最后 `done` 的 `data` 是 `{compacted, messageId, note, contextUsage}`；对话太短时 `compacted` 为 false。出错是 `error` 事件（全站同时等模型的太多时是 `42902`）。旧的一次性接口 `POST /api/companion/compact` 还在，直接返回同样的结果，但整理很久时会被 nginx 的 300 秒超时断开。

## 八、AI 设置

```http
GET    /api/ai/setting
PUT    /api/ai/setting      { "apiKey": "sk-...", "model": "deepseek-flash", "hintMode": "guided", "thinkingEffort": "low", "submitReaction": true, "autoCompact": true }
DELETE /api/ai/setting/key
```

- 字段都可以只传一部分；带 `apiKey` 时后端先校验再保存，失败返回具体原因。
- 返回 `{provider, keyConfigured, keyHint, model, models, hintMode, thinkingEffort, submitReaction, autoCompact, mockMode}`，`keyHint` 形如 `****a1b2`，任何接口都不会返回完整 Key。
- `thinkingEffort`：聊天、提示、压缩上下文按它思考（DeepSeek 的 `reasoning_effort`）；提交后的反应不思考，看答案一直思考（选了 `none` 时用 `high`）。
- `hintMode`：`guided` 按档位 / `direct` 有问必答（不限档位，可以直接改代码）。
- `submitReaction`：提交后点评，默认 `true`。关了以后判完题不调 `/companion/react`（鸭鸭只按结果做一下本地的表情），对话里也没有点评；用户主动发消息（聊天、提示）时，后端把上次之后判完的提交结果（只有结果）随消息带给模型。
- `autoCompact`：自动压缩上下文，默认 `true`（到 6.4 万 token 就压）。关了只在快满（窗口的 80%）时压，上下文长了每次回答更贵、更慢；改了以后 `contextUsage` 跟着变（见第七节）。

## 九、错误码

| code | 含义 | 建议处理 |
|---|---|---|
| 40020 | 没配 API Key | 打开 AI 设置 |
| 40021 | Key 无效 | 提示重新填写 |
| 40022 | DeepSeek 余额不足 | 提示去 DeepSeek 充值 |
| 42900 | 上一条还在处理 | 稍候再发 |
| 42901 | DeepSeek 限流 | 稍后再试 |
| 42902 | 全站同时等模型的太多（手动压缩、旧的一次性提示接口） | 稍后再试 |
| 50020 | AI 服务调用失败（含超时） | 稍后再试 |
