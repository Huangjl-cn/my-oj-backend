# 题目反馈前端对接说明

做题的人发现题目有问题（题面写错、用例不对、初始代码跑不起来、题解有误），在题目页反馈，可以带截图；管理员在后台处理，回一句。返回格式与其他接口一致（`{code, data, message}`）。

## 反馈

`POST /question/feedback/add`（要登录）

```json
{
  "questionId": "2087098032809971713",
  "type": "case",
  "content": "用例 3 的预期输出应该是 [1,2]",
  "images": ["/img/check/feedback/2026/12/0123456789abcdef0123456789abcdef.png"],
  "language": "java"
}
```

- `type`：`statement` 题面 / `case` 用例 / `starter` 初始代码 / `solution` 题解 / `other` 其他。
- `content` 必填，最多 500 字；`language` 可选，是编辑器里正在用的语言。
- `images` 可选，最多 3 张：先用 `POST /image/upload?purpose=feedback` 传（`images.md`，算进每天张数和空间），再把返回的 `url` 放进来。只认自己传的反馈截图，别的地址返回「截图无效」。
- 只能反馈看得到的题，看不到的返回 `40400`。每人 24 小时最多 10 次（「今天反馈太多了，明天再来」）。
- 返回新反馈的 id。

## 我的反馈

`GET /question/feedback/my?questionId=`（要登录）：我对这道题的反馈，新的在前，最多 20 条。每条：

| 字段 | 说明 |
|---|---|
| `id`、`questionId` | |
| `type`、`typeText` | 类型和它的中文（题面、用例、初始代码、题解、其他） |
| `content`、`images`、`language` | 反馈时写的 |
| `status` | `0` 待处理 / `1` 已修复 / `2` 不用改 |
| `reply` | 管理员的回复（可能为空） |
| `createTime`、`handleTime` | |

处理后反馈的人收到通知（`chat.md`「通知」，`type: feedback`），带结果和回复。

## 截图谁能看

`/img/check/feedback/…`：反馈的人自己，和管理员。其他人看是 404。

## 管理员

都要管理员。

- `POST /question/feedback/admin/list`：`{ "status": 0, "questionId": null, "current": 1, "pageSize": 20 }`。`status` 不传是待处理；待处理的先来的在前，处理过的新处理的在前。每条除了上表的字段，还有 `questionTitle`（题目删了为空）、`user`（反馈的人：`id`、`userName`、`userAvatar`；账号删了为空）、`handlerName`、`questionPending`（这道题一共几条待处理）。
- `POST /question/feedback/admin/handle`：`{ "id": "…", "status": 1, "reply": "改好了，谢谢", "includeSameQuestion": false }`。`status` 是 `1` 已修复或 `2` 不用改，`reply` 可选、最多 200 字。`includeSameQuestion: true` 把这道题其他待处理的反馈一起结掉（同样的结果和回复）。已经处理过的返回「这条反馈已经处理过了」。结掉的每个人收到一条通知（同一个人只收一条；管理员自己的反馈不发）。
- `GET /question/feedback/admin/count`：待处理的条数（侧边栏的数字）。
