# 题目审核前端对接说明

普通用户发的题先「待审核」，管理员通过后才进题库；管理员发的题直接通过。返回格式与其他接口一致（`{code, data, message}`）。

## 审核状态

题目上多了两个字段（`QuestionVO`、`QuestionManageVO`、管理员列表的 `Question` 都有）：

| 字段 | 说明 |
|---|---|
| `reviewStatus` | `0` 待审核 / `1` 已通过 / `2` 未通过 |
| `reviewMessage` | 没通过的理由（管理员驳回时写的） |

## 谁看得到

已通过的题所有人都看得到；待审核、没通过的只有作者和管理员看得到，其他人（包括没登录的）打开题目、看题解、取初始代码、提交、问鸭鸭、加进题单、挂笔记，一律当作题目不存在（`40400`）。

- 题库列表 `POST /question/list/page/vo`、标签 `GET /question/tags`、做题进度和学习统计里的题目总数只算已通过的。
- 公开的提交列表（`/question_submit/list/page`、`group/page`）不列没通过审核的题的提交。
- 题单里别人没通过审核的题不显示、不计数；作者自己的照常显示。

## 发题和改题

- `POST /question/add`：管理员发的直接通过，其他人发的待审核。接口不变。
- `POST /question/edit`：作者（非管理员）改已通过的题，改了标题、题面、答案、判题配置、用例或初始代码就回到待审核，只改标签不用；待审核、没通过的题改了就（重新）提交审核。管理员改不影响审核状态。接口不变，改完要知道状态就重新取一下题目（`GET /question/get`）。

## 列表筛选

`POST /question/list/page`（管理员）和 `POST /question/my/list/page/vo`（我的题目）的请求体多了 `reviewStatus`，不传就是全部。

## 审核（管理员）

```http
POST /api/question/review   { "id": "...", "approved": false, "message": "用例太少，补几组边界" }
GET  /api/question/review/count
```

- `approved: true` 通过；`false` 驳回，`message` 必填，最多 200 字。已通过的题也可以驳回，相当于从题库下架。
- 审核不改题目的 `updateTime`。
- 审核后作者收到通知（`chat.md`「通知」，`type: review`）：通过、没通过（带理由）、下架（通过后又驳回）。管理员审自己的题、再通过一道已经通过的题不发。
- `review/count` 返回待审核的题数，用来在「管理」入口上显示数字。
