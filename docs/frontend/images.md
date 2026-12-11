# 图片前端对接说明

题面、题解、笔记里可以插图片：上传拿到一个站内地址，写进 Markdown 就行。返回格式与其他接口一致（`{code, data, message}`）。

## 图片地址

上传返回的地址形如：

```text
/img/pub/question/2026/12/0123456789abcdef0123456789abcdef.webp     管理员传的题目图：谁都能看
/img/check/question/2026/12/….png                                 其他人传的题目图：跟着题目走
/img/check/note/2026/12/….webp                                    笔记图：跟着笔记走
/img/pub/avatar/2026/12/….webp                                    头像：谁都能看
/img/check/feedback/2026/12/….png                                 题目反馈的截图：反馈的人和管理员
/img/check/chat/2026/12/….webp                                    聊天里的图：会话里的两个人，30 天后过期
```

- 直接写进 Markdown：`![说明](/img/check/note/2026/12/….webp)`。保存题目、笔记时后端从正文里认出这些地址，记下这篇内容用了哪些图；带不带域名都认。
- `/img/check/` 下的图每次读取都检查：上传的人能看；其他人要能看到用着这张图的笔记（作者和分享给了的好友）或题目（审核通过后所有人，之前只有作者和管理员）；反馈截图只有管理员还能看（`question-feedback.md`）；聊天图会话里的另一个人也能看，发出 30 天后谁都看不到（`chat.md`「图片」）。看不了和不存在一样返回 404，浏览器里就是一张裂图。靠会话 Cookie 认人，所以 Cookie 的路径是 `/`（不是 `/api`）。
- 线上由 nginx 直接从 OSS 取图；本地开发时 Vite 把 `/img/` 转给后端的 `/api/image/raw/`，地址不用改。
- 没有任何内容在用的图，上传 7 天后会被删掉（删掉 Markdown 里的图、删笔记、粘贴了没保存都算）。

## 上传

```http
POST /api/image/upload
Content-Type: multipart/form-data

file=<图片文件>
purpose=note        # note 笔记 / question 题面、题解 / avatar 头像 / feedback 题目反馈的截图 / chat 聊天
```

需要登录。只收 PNG、JPEG、GIF、WebP（按文件内容认，不看扩展名；SVG 不收），单边不超过 16384 像素、总共不超过 2500 万像素，单个文件不超过 10MB。浏览器里先压缩再传（转 WebP、宽度缩到 1600 以内），GIF 不压缩，以保留动画。

聊天图（`purpose=chat`）传完再用 `/chat/message/send` 的 `image` 发出去（`chat.md`「图片」）；算每天张数，不算空间（会自己过期）；写进笔记、题目里不算在用，照常被清理。

头像（`purpose=avatar`）在页面上裁成正方形、缩成 512×512 的 WebP 再传（编不了 WebP 的浏览器出 PNG，超过 512KB 时缩成 256×256）；后端只收不超过 1024×1024、512KB 的图，不收 GIF（管理员也一样），同样算每天张数和空间。传完把地址填进 `userAvatar`，保存资料才生效（`user-management.md`）；没保存的照常 7 天后清理。

```json
{ "url": "/img/check/note/2026/12/0123456789abcdef0123456789abcdef.webp", "width": 1600, "height": 900, "size": 183204 }
```

出错时的 `message` 可以直接显示：

| code | message 举例 |
|---|---|
| 40000 | 只支持 PNG、JPEG、GIF、WebP 图片 / 图片尺寸过大 / 文件过大 / 头像图片过大 / 头像不支持 GIF |
| 40030 | 图片超过 2MB / GIF 超过 3MB / 今日上传已达 50 张 / 图片空间已满（200MB）/ 图片上传已关闭 |
| 50000 | 图片保存失败 |

## 我的用量

```http
GET /api/image/usage
```

需要登录。

| 字段 | 说明 |
|---|---|
| `unlimited` | 管理员为 `true`：不限张数和空间 |
| `usedBytes` | 正在被内容用着的图一共多少字节（传了没用上的、聊天图不算） |
| `quotaBytes` | 空间上限；管理员为 null |
| `todayCount` / `dailyCount` | 今天传了几张 / 每天最多几张（管理员为 null） |
| `maxBytes` / `gifMaxBytes` | 单张上限 / 单张 GIF 上限（管理员都是系统上限） |
| `hardMaxBytes` | 系统上限 10MB，任何人都不能超过 |

## 图片管理（管理员）

### 默认限额

```http
GET  /api/setting/image-limits
POST /api/setting/image-limits/update
```

只管普通用户，管理员不受限额。字段：`maxBytes`、`gifMaxBytes`（100KB～10MB）、`dailyCount`（0～10000）、`quotaBytes`（0～100GB），单位字节；每天张数或空间为 0 时普通用户不能上传。更新时没传的字段不变，改完立刻生效，返回改后的全部值；超出范围返回 40000，比如「单张图片上限：100KB～10MB」。

### 单独限额

给某个人单独设，没设的项照样用默认限额。

```http
GET  /api/image/admin/limit/list
POST /api/image/admin/limit/update
POST /api/image/admin/limit/delete
```

`list` 返回单独设了限额的人，最近改的在前：

| 字段 | 说明 |
|---|---|
| `userId` / `userName` / `userAccount` / `userAvatar` | 是谁 |
| `maxBytes` / `gifMaxBytes` / `dailyCount` / `quotaBytes` | 单独设的值；null 表示这一项用默认限额 |
| `usedBytes` | 现在用了多少空间（同「我的用量」） |
| `updateTime` | 最后改的时间 |

`update` 传 `{ "userId": "…", "maxBytes": …, "gifMaxBytes": …, "dailyCount": …, "quotaBytes": … }`：传的就是这个人现在的全部单独值，没传或 null 的项用默认限额，全部为 null 等于恢复默认。范围和默认限额一样，超出返回 40000；用户不存在返回 40400「用户不存在」，给管理员设返回 40000「管理员不受限额」。`delete` 传 `{ "id": "<用户 id>" }`，恢复默认。删用户时他的单独限额一起删掉。

### 概览

```http
GET /api/image/admin/overview
```

| 字段 | 说明 |
|---|---|
| `totalCount` / `totalBytes` | 还在存储里的图 |
| `inUseCount` / `inUseBytes` | 正在被内容用着的 |
| `pendingCount` / `pendingBytes` | 没人用、已经过了保留期：下次清理会删 |
| `waitingCount` / `waitingBytes` | 没人用、还在保留期里 |
| `graceDays` | 保留期（天） |
| `cleanupEnabled` / `nextRunTime` | 每天的定时清理开没开、下次什么时候 |
| `running` | 现在正在清理 |

### 清理记录和立即清理

```http
GET  /api/image/admin/cleanup/list
POST /api/image/admin/cleanup/run
```

`list` 返回最近 30 次，新的在前：

| 字段 | 说明 |
|---|---|
| `triggerType` | `schedule` 每天定时 / `manual` 管理员手动（`operatorName` 是谁点的） |
| `status` | `running` 进行中 / `done` 完成 / `failed` 出错 / `interrupted` 服务重启时中断了 |
| `deletedCount` / `freedBytes` | 删了几张、腾出多少字节 |
| `failedCount` | 删失败的张数（下次再删），原因在 `message` |
| `moreLeft` | 一次最多删 500 张，没删完的下次删 |
| `startTime` / `endTime` | 开始、结束时间 |

`run` 在后台开始一次清理并马上返回 `true`；页面轮询 `list` 和 `overview` 看结果。已经在清理时返回 40000「正在清理中」。

### 删除一张图

```http
POST /api/image/admin/delete
{ "url": "https://myoj.space/img/check/note/2026/12/….webp" }
```

立刻从存储里删掉（违规图片等），不等清理；用过它的内容里会变成一张裂图，删的是头像时用户换回默认头像。不是本站图片地址返回 40000「不是本站的图片地址」，已经删了返回 40400「图片不存在」。
