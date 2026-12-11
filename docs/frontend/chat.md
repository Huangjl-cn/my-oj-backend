# 好友和聊天前端对接说明

好友、一对一聊天和实时推送，以及表情回应、OJ 表情、举报和个人主页。除了推送通道，返回格式与其他接口一致（`{code, data, message}`），都要登录；出错时的 `message` 可以直接显示。id 都是字符串（Long）。

## 规则

- **陌生人**：不是好友时，两个人各能先发一条文字；对方回复了（在这个会话里发过消息）就能接着聊。对方设了「只有好友」就不能先发。24 小时内最多给 20 个陌生人先打招呼。
- **好友申请**：不带附言（要说的话在聊天里说）。对方也申请过我时，申请等于直接通过。申请 7 天不处理就过期；被忽略后 3 天内不能再向同一个人申请（不告诉申请人被忽略了）；24 小时内最多申请 20 次。
- **删好友 / 拉黑**：都不通知对方。两边的好友关系和待处理的申请都去掉，聊天记录留着，回到陌生人「各能先发一条」的状态；拉黑后对方加不了我、发不了消息（对方看到「对方不接收你的消息」）。
- **消息**：最多 2000 字，每人每分钟最多 30 条（超了返回 42910）；敏感词显示成 `*`。发出后 2 分钟内可以撤回，撤回后两边都只看到「撤回了一条消息」。
- **删除会话**：只删我这边，之前的消息不再显示；对方再发消息时会话重新出现。
- **被举报**：被 3 个不同的人举报、管理员还没处理时，暂时不能给陌生人发消息、回应和加好友（好友照常）；管理员可以禁止私信 7 天（谁都不能发、不能加好友）或封号。见「举报」。

## 推送通道

```http
GET /api/realtime/stream          # EventSource，带会话 Cookie
```

每个标签页一条连接。事件（`event:` 名，`data:` 是 JSON，`id:` 是「启动标识-序号」）：

| 事件 | data | 页面要做的 |
|---|---|---|
| `ready` | `{resumed}` | 刚连上（含断线重连后）。`resumed` 为 `true`：上一条连接之后的事件一个都没漏，什么都不用拉；为 `false`（第一次连、后端重启过、断线时有事件）：重新拉未读和会话，补上漏掉的消息（旧后端发 `ok`，当作 `false`） |
| `denied` | 错误码，如 `40100` | 没登录或被封号：关掉 EventSource，不再重连 |
| `message` | `ChatMessageVO` | 新消息（发给双方；发的人的其他标签页也会收到，按 `id` / `clientId` 去重） |
| `recall` | `{conversationId, messageId, removed}` | 那条消息变成「撤回了一条消息」；`removed` 为 `true` 是管理员因举报删的，显示「一条消息因违规被删除」 |
| `reaction` | `{conversationId, messageId, reactions}` | 这条消息的回应变了（`reactions` 是现在全部的，直接替换） |
| `read` | `{conversationId, lastReadId}` | 我在别的标签页读了：清掉这个会话的未读 |
| `conversation` | `{conversationId}` | 我改了置顶、免打扰、标为完成或删了会话：重新拉会话列表 |
| `friend` | `{kind}` | `request` 收到申请 / `added` 成了好友 / `removed` 删了好友 / `blocked` 拉黑或解除 / `remark` 改了备注：重新拉好友、申请和会话（和在线状态） |
| `presence` | `FriendPresenceVO` | 好友上线、下线或改了开关：按 `userId` 替换这个人的状态；`online` 为空是看不到了，去掉。`userId` 是我自己时，是我在别的标签页改了开关：重新拉 `/friend/presence` |
| `notification` | `NotificationVO` | 新通知（见「通知」）：加到通知列表最前面，未读加一，「通知」回到消息列表 |
| `notification-state` | `{unread, done}` | 我在别的标签页读了通知、标为完成或移回列表：照着改 |
| `judge` | `QuestionSubmitQueueStatusVO`（`submissionId`、`status`、`aheadCount`、`queueLength`） | 我的提交判题进度变了：开始判（1）、判完（2 / 3）、排队的位置变了（0）。正在等的是这个提交就更新排队文字；判完了取一次结果。只是提醒：页面照样慢慢轮询 `queue/status` 兜底 |

- 推送只是提醒：数据先写库，推丢了不丢数据。连上就有 `ready`，`resumed` 不为 `true` 时以它为准重新拉一遍。
- **漏没漏**：每个事件（含 `ready`）的 `id` 是「启动标识-序号」，序号每人一个、从后端这次启动算起，同一条连接上按顺序发。重连时带上收到的最后一个 `id`：浏览器自己重连时自动带 `Last-Event-ID` 头；页面新建 EventSource 时用参数 `GET /api/realtime/stream?lastEventId=`。启动标识没变、序号对得上，`ready` 就是 `resumed: true`。
- 后端每 25 秒发一行心跳注释，一条连接 25～35 分钟（随机，同时连上的页面不会一起到时），到时浏览器自己重连；`ready` 里的 `retry` 是 2～5 秒之间的随机数（浏览器断线后隔这么久重连）。每人最多 5 条连接，多了关掉最早的。
- 线上 nginx 的 `/api/realtime/` 不缓冲、读超时 1 小时。连接记在后端内存里，只适用于单实例部署。

## 会话

```http
GET  /api/chat/conversation/list                 # 置顶的在前，其余按最后一条消息的时间（最多 200 个）
GET  /api/chat/conversation/get?id=
POST /api/chat/conversation/open   {"userId": "2"}            # 没有就建一个；对方在我发消息前看不到
POST /api/chat/conversation/update {"conversationId": "10", "pinned": true, "muted": false, "done": true}   # 为空的项不改
POST /api/chat/conversation/delete {"id": "10"}
```

`ConversationVO`（按看的人算）：

```json
{
  "id": "10",
  "peer": { "id": "2", "userName": "小明", "userAvatar": "avatar_…", "userProfile": "…", "userRole": "user" },
  "remark": "老同学",
  "state": "friend",
  "pinned": false, "muted": false, "done": false,
  "unread": 3, "lastReadId": "…",
  "lastMessage": { "…": "ChatMessageVO" },
  "lastMessageTime": "2026-12-07T10:00:00.000+08:00",
  "requestId": null, "requestSent": false
}
```

- `state`：`friend` 好友 / `open` 不是好友、两边都发过 / `waiting` 我发了一条，等对方回（不能再发）/ `request` 对方先发的、我还没回（放进「陌生人消息」）/ `new` 都没发过 / `blocked` 我拉黑了对方 / `gone` 对方账号已删除（`peer` 为空）。
- `requestId`：对方发给我的待处理好友申请（顶部显示「通过 / 忽略」）；`requestSent`：我已经申请、对方还没处理。
- `lastMessage` 为空：还没有消息，或删除会话前的消息。`lastMessageTime` 没有消息时是会话创建时间。
- **完成**（像飞书）：`done: true` 把会话收进「已完成」，同时读完；`done: false` 移回消息列表。后端记下当时的最后一条消息，之后来了新消息（包括自己发的、系统提示）`done` 自动变回 `false`。完成的会话照样在列表接口里（`done` 为 `true`），页面分开放、搜索也搜它们；`/conversation/open`（主动去聊）把它移回列表。删除会话和完成无关。

## 消息

```http
GET  /api/chat/message/list?conversationId=&beforeId=&afterId=&limit=   # 都按时间正序；limit 默认 30，最多 50
POST /api/chat/message/send   {"conversationId": "10", "content": "你好", "clientId": "c-…"}
POST /api/chat/message/send   {"conversationId": "10", "sticker": "ac", "clientId": "c-…"}   # OJ 表情
POST /api/chat/message/send   {"conversationId": "10", "image": "/img/check/chat/…", "clientId": "c-…"}   # 图片
POST /api/chat/message/react  {"messageId": "…", "emoji": "👍"}                               # 回应；emoji 为空是取消
POST /api/chat/message/recall {"messageId": "…"}
POST /api/chat/read           {"conversationId": "10", "messageId": "…"}   # 读到这条（只往后挪）
GET  /api/chat/unread
```

- 往上翻传 `beforeId`（当前最早一条的 id）；补拉传 `afterId`（当前最后一条的 id）。
- `clientId`：页面生成（最长 64），失败重发时带同一个，后端不会存两条。
- `ChatMessageVO`：`id`（按 id 排就是发送顺序）、`conversationId`、`senderId`、`type`（`text` / `system` / `card` / `sticker` / `image`，系统提示如「你们已经是好友了」显示在中间）、`content`（撤回后为空；卡片消息是附言，可以为空；OJ 表情是表情的标识；图片消息为空）、`recalled`、`removed`（管理员因举报删的，同时 `recalled` 为 `true`）、`reactions`、`clientId`、`createTime`；卡片消息另有 `cardType`、`cardId`、`card`（见「分享」），图片消息另有 `image`（见下面「图片」）。
- 撤回：文字、卡片、OJ 表情、图片都能撤（2 分钟内），回应一起去掉。
- 发送被拒的 `message`：「对方回复前只能发一条」「对方只接收好友的消息」「今天打招呼的人太多了，明天再来」「对方不接收你的消息」「你已拉黑对方」「对方的账号已注销」「你被禁止私信到 12 月 14 日 10:30」「你被多人举报，暂时不能给陌生人发消息」；OJ 表情和图片另有「第一条消息只能是文字」（规则和题目卡片一样），图片另有「图片无效」。

### 图片

- **发**：先 `POST /api/image/upload`（`purpose=chat`，见 `images.md`），拿到的 `url` 再用 `image` 发出去；一张图一条消息，不带文字。只认自己用 `chat` 传的图，否则「图片无效」。上传前页面先压缩（同笔记图：转 WebP、宽度 1600 以内，GIF 不压）。每天张数和笔记、题目图一起算，单张大小也一样；不算进图片空间。传了没发出去的图 7 天后被清理。
- **`image`**：`{ "url": "/img/check/chat/2026/12/….webp", "width": 1600, "height": 900, "expired": false }`。宽高是原图的，页面按它先留好位置。撤回、删掉后为 null。
- **谁能看**：会话里的两个人；管理员能看有人举报过的会话里的图（处理举报时看）。看不了的返回 404。
- **过期**：发出 30 天后（`chat.image-retention-days`）`expired` 为 `true`、`url` 为空，两个人都看不到了，显示「图片已过期」；文件在之后那次每天的清理里删掉。被举报、还没处理的图留到处理完。撤回、管理员删掉的图马上看不到，几天后被清理。

`/chat/unread`（侧栏红点）：

```json
{ "messages": 3, "quiet": true, "strangers": 1, "friendRequests": 2, "notifications": 1, "mutedUntil": null, "paused": false }
```

数字 = `messages + friendRequests + notifications`（`messages` 不含免打扰和陌生人消息）；为 0 但 `quiet` 时只亮小圆点。`mutedUntil`（被禁止私信到什么时候）、`paused`（被多人举报、还没处理完）用来锁输入框。

不要每来一条消息就调一次：页面在本地加减（收到 `message` 加一、读了减掉），只在 `ready`（没 `resumed`）、会话变了（`conversation`、`friend`、撤回）时重新拉。后端只数最后一条在我读到的位置之后的会话，按每个会话自己的范围数。

## 表情

- **表情面板**在页面上，后端不管：表情就是文字里的字符（库是 utf8mb4）。只放 Unicode Emoji 12 以前的（Windows 10 也能显示），不放国旗。
- **OJ 表情**：`type = sticker`，`content` 是标识：`ac`、`wa`、`tle`、`mle`、`re`、`ce`、`ak`、`orz`、`mo`（%%%）、`oneshot`（一遍过）、`steady`（稳了）、`tight`（卡常）、`zero`（爆零）、`carry`（求带）、`retry`（再交一发）、`konjac`（我是蒟蒻）；图在前端画（`services/stickers.ts`），两边的标识要一致。别的标识返回「没有这个表情」。
- **回应**：`reactions` 是 `[{userId, emoji}]`，先回应的在前。每人对一条消息只留一个：发别的表情就替换，取消传空。只收表情（`ChatEmoji`：每个字符都是表情或它的组成部分，不能是文字，最多 16 个码点），否则「只能用表情回应」。好友和已经聊起来（`open`）的陌生人才能回应，否则「聊起来之后才能回应」；取消自己的什么时候都行。系统提示、撤回的消息不能回应。每人每分钟最多 60 次（和消息分开算）。返回这条消息现在全部的回应，并推 `reaction` 给两边。回应不算未读，不改会话顺序。

## 举报

```http
POST /api/chat/report  {"messageId": "…", "reason": "ad", "detail": "…", "block": true}   # 举报一条消息
POST /api/chat/report  {"userId": "2", "reason": "improper"}                             # 举报一个人的昵称、头像、简介
```

- `reason`：`harass` 骚扰 / `ad` 广告 / `improper` 不当内容 / `other` 其他；`detail` 选填，最多 200 字；`block` 为 `true` 时同时拉黑。
- 只能举报别人发给我、还没撤回的消息（不能是系统提示）；同一条只能举报一次（「你已经举报过这条消息了」）；同一个人的资料在处理完之前不重复举报。每人 24 小时内最多举报 20 次。
- 举报时存下当时的内容（消息、卡片快照、资料），对方之后撤回、改资料，管理员照样看得到。

管理员：

```http
POST /api/chat/admin/report/list    {"status": 0, "current": 1, "pageSize": 20}   # 0 待处理（先来的在前）/ 1 已处理 / 2 驳回（新处理的在前）
GET  /api/chat/admin/report/get?id=                                              # 带前后各 5 条聊天、被举报人的近况
POST /api/chat/admin/report/handle  {"id": "…", "reject": false, "deleteMessage": true, "penalty": "mute", "includeOthers": true}
GET  /api/chat/admin/report/count                                                # 待处理数
```

- `ChatReportVO`：`targetType`（`message` / `user`）、`reason` / `reasonText`、`detail`、`status`、`result`、`reporter` / `target`（`ChatUserVO`，账号删了为空）、`targetUserId`、`message`（举报时的消息）或 `profile`（举报时的资料）、`targetPending` / `targetReporters`（这个人还没处理的举报有几条、几个人）、`handlerName`、`handleTime`、`createTime`；单独取一条时另有 `context`（被举报的消息和前后各 5 条，撤回的没有正文）、`targetTotal`（一共被举报过几次）、`targetMutedUntil`。
- 处理：`reject` 为 `true` 是驳回；否则可以删掉这条消息（`deleteMessage`，两边显示「一条消息因违规被删除」，推 `recall`）或清空昵称、头像和简介（`clearProfile`，举报资料时），再加处罚 `penalty`：`none` / `mute`（禁止私信 7 天）/ `ban`（封号）；至少选一样。管理员不能被处罚。`includeOthers` 把这个人其他待处理的举报一起结掉（`result` 记 `together`）。
- `result`：做了哪些，逗号分隔：`delete`、`clear`、`mute`、`ban`；驳回是 `reject`。已经处理过的返回「这条举报已经处理过了」。
- 处理完举报的人收到通知（见「通知」）：只说已处理还是没有违规，不说怎么处罚的；`includeOthers` 一起结掉的，那些举报的人也收到，同一个人只收一条。管理员自己举报的不发。

## 通知

举报、题目反馈、题目审核有了结果，发给当事人；只能看，不能回复。

```http
GET  /api/notification/list?beforeId=&limit=     # 新的在前；limit 默认 20，最多 50；beforeId 往前翻
POST /api/notification/read                       # 全部标为已读
POST /api/notification/done  {"done": true}       # 「通知」收进「已完成」（同时全部已读）/ false 移回消息列表
```

`/notification/list` 返回：

```json
{
  "records": [
    {
      "id": "…", "type": "feedback", "result": "fixed", "refId": "…",
      "questionId": "…", "subType": "case", "title": "两数之和", "content": "改好了，谢谢",
      "read": false, "createTime": "2026-12-09T10:36:00.000+08:00"
    }
  ],
  "hasMore": false,
  "unread": 1,
  "done": false
}
```

| `type` | `result` | `questionId` / `subType` / `title` / `content` |
|---|---|---|
| `feedback` 我反馈的题目问题 | `fixed` 已修复 / `declined` 不用改 | 题目 / 反馈的类型（`statement` 等）/ 题目名 / 管理员的回复 |
| `report` 我的举报 | `handled` 已处理 / `rejected` 没有违规 | 空 / 举报的是 `message` 消息还是 `user` 资料 / 被举报人的名字 / 空 |
| `review` 我出的题 | `approved` 通过 / `rejected` 没通过 / `removed` 下架（通过后又被驳回）| 题目 / 空 / 题目名 / 没通过的理由 |

- 文字由页面按 `type` + `result` 拼；`title` 是发通知时的快照（题目改名、对方改昵称不变），可能为空（题目删了、对方资料被清空）。
- `read`：读过了。`unread` 是没读的条数（也在 `/chat/unread` 的 `notifications`）；打开通知列表时调 `/read`。
- `done`：「通知」标为完成以后没有新通知。来了新通知自动变回 `false`。没有任何通知时为 `false`。
- 有新通知时推 `notification`（`NotificationVO`）；读了、完成、移回时推 `notification-state` 给我的其他标签页。

## 个人主页

```http
GET /api/user/home?id=2                                            # UserHomeVO
GET /api/user/home/compare?id=2&kind=theirs&current=1&pageSize=20  # 和我比：both 都通过 / theirs 他过了我还没过 / mine 我过了他还没过
```

- `UserHomeVO`：`banned`（被封了就只有这一项）、`card`（同用户卡片）、`createTime`、`recordPublic`（他公开了做题记录）、`authoredCount`（他出的、审核通过的题数）、`record`、`bothSolved` / `theirsOnly` / `mineOnly`（看别人、他公开了记录时才有）。
- `record`（`SolvedRecordVO`，没公开、又不是自己时为空）：`total` / `solved`（按难度）、`calendar`（近一年每天的提交次数）、`activeDays`、`streak`、`tags`（通过最多的 5 个标签，`solved` 是通过数）、`languages`（通过题数最多的 3 种，只有 `solvedCount`）、`recentSolved`（最近第一次通过的 20 道，没有第几次才过）。只放通过了什么，不放错误统计、几点做题。
- 「出的题」用题库接口：`POST /api/question/list/page/vo {"userId": "2", ...}`。
- `compare` 只算题库里的题，从易到难、同难度按题号；`myStatus`：`passed` / `failed`（做过没过）/ `judging` / 空。他没公开做题记录时返回「他没有公开做题记录」。

## 分享

题目、题解、提交、笔记、题单、战绩发到聊天里是一张卡片（`type = card`）。

```http
POST /api/share/send    {"type": "note", "id": "9", "userIds": ["2", "3"], "message": "看看这个"}
POST /api/share/revoke  {"type": "note", "id": "9", "userId": "2"}     # 收回笔记、题单：对方不能再看
GET  /api/share/list?type=note&id=9                                    # 分享给了谁（还是好友的）
GET  /api/chat/shared?conversationId=&type=&beforeId=&limit=           # 「分享过的」：新的在前，type 为空是全部
GET  /api/note/shared                                                  # 好友分享给我的笔记
GET  /api/question_list/shared                                         # 好友分享给我的题单
POST /api/question_list/copy    {"id": "30"}                           # 复制成我的题单，返回新 id
```

- `type`：`question` 题目 / `solution` 题解（`id` 填题目 id）/ `submission` 提交 / `note` 笔记 / `list` 题单 / `stats` 战绩（不填 `id`）。一次最多 20 人，附言最多 200 字。在聊天里用「+」或粘贴链接发卡片，也走这个接口（`userIds` 只有对方一个）。
- 规则：好友什么都能发；不是好友时只能发题目、题解、提交、战绩，而且要已经聊起来（或者对方先发来、我这是回复），第一条只能是文字；笔记、题单只能发给好友。只能分享自己的笔记和题单（官方题单谁都能分享）、审核通过的题、判完的提交。
- 返回每个人的结果 `[{userId, success, error, message}]`：一个人发不了（被拒的原因在 `error`，如「笔记和题单只能发给好友」「第一条消息只能是文字」，以及发消息的那些）不影响其他人；`message` 是发出的卡片消息。
- 笔记、自己的题单发给好友时同时开只读：对方在 `/note/get` 拿到 `readOnly = true` 和作者（`ownerId`、`ownerName`、`ownerAvatar`），题单的 `editable = false`、带作者；别人的「我的收藏」叫「某某的收藏」。删好友、拉黑、删掉笔记或题单、收回、撤回最后一张这样的卡片时权限就没了。

`card`（`ChatCardVO`）是分享时存下的快照加上按看的人现算的信息，不同类型用到的字段不同：

| 类型 | 字段 |
|---|---|
| 公共 | `type`、`id`、`available`（`false` 显示「已失效」：删了、收回了、不再是好友、题目下架）、`title`（失效时是分享时的标题） |
| 题目、题解 | `tags`、`submitNum`、`acceptedNum`、`viewerStatus` / `senderStatus`（看的人、发的人：`passed` / `failed` / `judging`，没做过为空）。题解卡片不显示内容，点开先确认 |
| 提交 | `questionId`、`questionTitle`、`judgeResult`（`accepted` / `wrong_answer` / `time_limit` / `memory_limit` / `runtime_error` / `compile_error` / `other`）、`judgeText`、`language`、`time`（ms）、`memory`（KB）、`beatPercent`（通过的才有，0～100）、`authorId` / `authorName` |
| 笔记 | `excerpt`（能打开时才有）、`updateTime`、`questionId`、`questionTitle`、`authorName` |
| 题单 | `listType`、`questionCount`、`solvedCount`（看的人通过了几道）、`authorName`（官方题单为空） |
| 战绩 | `solved`、`streak`、`weekSolved`、`weekSubmits`、`weekDays`（最近 7 天每天的提交次数，从 6 天前到今天）、`authorId`、`authorName`，都是分享那一刻的；2026-12 之后分享的还有 `solvedByDifficulty`（按难度的通过数：`all` / `easy` / `medium` / `hard`）、`statsDate`（分享那天，`yyyy-MM-dd`）、`calendarDays`（84 个数：最近 12 周每天的提交次数，从 83 天前到 `statsDate`），旧卡片没有这几项 |

- 消息列表、`/chat/shared` 和推送的 `message` 事件里的卡片都是按看的人算好的；会话列表里最后一条消息的 `card` 只有快照（够显示摘要「[题目] 两数之和」）。

## 好友

```http
POST /api/friend/request/send   {"userId": "2"}        # 返回 "sent" 或 "friends"
GET  /api/friend/request/list                          # 别人发给我的待处理申请：[{id, user: ChatUserVO, createTime}]
POST /api/friend/request/handle {"requestId": "7", "accept": true}
GET  /api/friend/list                                  # [{userId, userName, userAvatar, userProfile, remark, solvedCount, createTime}]，按显示名排
POST /api/friend/remark   {"userId": "2", "remark": "老同学"}   # 最多 20 个字，空就去掉
POST /api/friend/delete   {"userId": "2"}
POST /api/friend/block    {"userId": "2"}
POST /api/friend/unblock  {"userId": "2"}
GET  /api/friend/block/list                            # [ChatUserVO]
GET  /api/friend/search?account=xiaoming               # 按完整账号找人，没找到 data 为空
GET  /api/user/card?id=2                               # 用户卡片（卡片上「主页」去 /u/:id）
GET  /api/friend/presence                              # 好友的在线状态：[FriendPresenceVO]
```

### 在线状态

`FriendPresenceVO`：`userId`、`online`（开着网站）、`lastSeenDays`（不在线时最近哪天来过：`0` 今天、`1` 昨天、`N` 是 N 天前）。

- 开着网站（有推送连接）就算在线；最后一个标签页关掉 60 秒后还没连回来才算下线，刷新页面不会闪。
- 只有好友看得到，而且两个人都要开着「显示在线状态」：我关了就一个都看不到（列表为空）；对方关了就不列出他。
- 不给具体时间，只说到哪天。不在线、30 天内也没来过的人不列出来，页面什么都不显示。
- 列表在 `ready`、`friend` 事件和改了开关以后重新拉，中间的变化走 `presence` 事件。

`UserCardVO`：`id`、`userName`、`userAvatar`、`userProfile`、`userRole`、`solvedCount`（通过的题库题数）、`self`、`friend`、`remark`、`blocked`（我拉黑了他）、`requestSent`、`requestId`。不含账号。

## 设置

「谁能给我发消息」随 `/api/user/update/my` 改：`{"messagePermission": "friends"}`（`all` 所有人 / `friends` 只有好友）；「主页显示做题记录」是 `{"showSolved": false}`（默认显示）；「显示在线状态」是 `{"showOnline": false}`（默认显示，关了也看不到好友的）。`/api/user/get/login` 返回当前值。

`/api/user/list/page/vo` 现在要登录，也不能再按账号、第三方 id 查（按账号找人用 `/friend/search`）。
