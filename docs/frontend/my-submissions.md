# 我的题目提交记录前端联调说明

题目详情页使用两个接口实现“查看已提交”：列表只返回摘要，用户点击某条记录后再读取包含代码的详情。两个接口都从登录会话确定用户身份，前端不要传递或缓存 `userId` 作为权限条件。

## 提交列表

```http
POST /api/question/question_submit/my/list/page
Content-Type: application/json

{
  "questionId": 2013621883695575042,
  "current": 1,
  "pageSize": 10
}
```

`questionId` 必填，`current` 必须大于 0，`pageSize` 范围为 1-20。后端固定按 `createTime` 倒序，并强制使用当前登录用户 ID。响应 `data.records` 的每项包含：

- `id`、`questionId`、`language`
- `status`、`judgeInfo`
- `createTime`、`updateTime`

列表摘要不返回 `code`。`status = 2` 只表示判题流程结束，最终结果必须使用 `judgeInfo.message`。

## 提交详情

```http
GET /api/question/question_submit/my/get?id=提交ID
```

成功时 `data` 为 `QuestionSubmitVO`，包含提交代码、语言、状态、时间以及对象形式的 `judgeInfo`。提交不属于当前用户时统一返回 `40400`，不要区分记录不存在与无权访问。

## 没通过时出错的用例

答案错误、运行出错、超时、内存超限、输出超限时，`judgeInfo.message` 第一行是结论，接着是「用例: N」和这个用例的输入（答案错误还有预期输出和实际输出），内容超过 1000 个字符只给开头。`judgeInfo` 里另有：

| 字段 | 说明 |
|---|---|
| `caseIndex` | 判题时是第几个用例（从 1 开始） |
| `caseId` | 用例 id |
| `caseHash` | 用例当时的内容指纹 |
| `caseTruncated` | 输入或预期输出只显示了开头，可以下载全文 |

```http
GET /api/question/question_submit/case?id=提交ID
```

登录即可，题目要看得到。`data`：`caseIndex`、`currentIndex`（现在是第几个）、`changed`（提交之后用例内容改过，下载的是现在的版本）、`input`、`expectedOutput`。用例删了返回 `40400`，`message` 为「这个用例已经删掉了」；这个功能之前的提交没有记下用例，也返回 `40400`。一个用例最大有 8MB，所以每人每分钟最多取 20 次、全站同时只取两个，超了返回 `42930`（`message` 是「取得太频繁，歇一会儿再取」或「取用例的人太多，稍后再试」），提示用户稍后再点。

## 提交的上限

`POST /api/question/question_submit/do` 返回 `42930` 时不要重试，直接把 `message` 显示出来（现在的「提交失败，……」就行）：

- 每人同时最多 2 个提交在排队或判题：「你还有 2 个提交在排队或判题，判完再交」；
- 每人每分钟最多交 10 次：「一分钟内最多提交 10 次，歇一会儿再交」。

`POST /api/question/question_submit/list/page`（全部提交）每页最多 50 条，超了返回 `40000`。

沙箱出问题时（重启、出错）提交会退回排队，等沙箱好了自动接着判，页面看到的只是排队久了一点；同一个提交试了 3 次都没结果才判系统错误（`judgeInfo.message` 第一行 `System Error`，第二行是原因）。

## 前端交互

1. 进入题目详情后请求第一页提交摘要。
2. 分页或刷新时继续调用列表接口，不需要先请求当前用户 ID。
3. 点击某条摘要后，用该条 `id` 请求详情，再展示代码和完整判题诊断。
4. `status` 为 `0` 或 `1` 的记录可沿用现有轮询逻辑；达到 `2` 或 `3` 后停止轮询并刷新列表。

另有面向所有登录用户的提交归档接口：`POST /api/question/question_submit/list/page`（全部提交）、`group/page`（按题聚合）和 `GET /api/question/question_submit/get`（任意提交详情）。按“公开代码促进学习”的产品决策，这些接口对登录用户返回提交代码，只隐藏 `userAccount`。查看自己的提交时优先使用上面两个只限当前用户的接口。
