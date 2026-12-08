# 账号：注册、登录、找回密码、绑定邮箱

规则见 AGENTS.md「账号」。管理员新建用户、重置密码见 `user-management.md`。

## 一、人机校验（工作量证明）

发邮箱验证码、找回密码时要带；登录只有在这个账号最近输错太多次时才要。用户看不到，浏览器在后台算一下。

```http
GET /api/user/challenge?purpose=email|login
```

返回 `PowChallengeVO`：

```json
{ "challenge": "v1.email.18.1733650000.xxxx.yyyy", "difficulty": 18 }
```

找一个由数字组成的 `nonce`（从 `0` 开始往上试），让 `SHA-256(challenge + nonce)`（UTF-8，直接拼字符串）的开头有 `difficulty` 个 0 比特。平均要试 2^difficulty 次：发验证码 18（电脑上不到 1 秒），登录输错多了以后 20。题目 5 分钟内有效，只能用一次（失败后重新拿题）。答案和题目一起放进请求体的 `challenge`、`nonce`。

不对、过期、用过、用途不对时返回 40000「验证没通过，请重试」。

## 二、注册

### 1. 发验证码

```http
POST /api/user/email/code
```

```json
{ "purpose": "register", "email": "alice@qq.com", "challenge": "…", "nonce": "123456" }
```

- 邮箱已经绑定了别的账号：40000「这个邮箱已经绑定了别的账号」。
- 频率（`42920`）：同一邮箱同一用途 60 秒一次（「验证码已经发了，N 秒后可以重发」）；一个邮箱一天 10 封、一个 IP 一天 20 封、全站一天 200 封。
- 邮件发不出去：50001「邮件没发出去，稍后再试」。

验证码 6 位数字，10 分钟有效，最多试 5 次，用过就作废；同一邮箱重发后只有最新的那个有效。开发环境不真的发邮件，验证码打在后端日志里（「【开发，没有真的发】给 … 的邮件」）。

### 2. 注册

```http
POST /api/user/register
```

```json
{
  "userAccount": "alice_01",
  "userName": "小A",
  "userPassword": "password-1",
  "checkPassword": "password-1",
  "email": "alice@qq.com",
  "emailCode": "123456"
}
```

- 账号 4 到 20 位字母、数字、下划线；昵称 1 到 20 个字；密码 8 到 64 位。
- 账号被占用：「账号已被使用」；验证码不对：「验证码不对」，过期、试太多次：「验证码已失效，请重新获取」。
- 一个 IP 一天最多注册 5 个账号（42920）。
- 返回新用户 id，不自动登录。

## 三、登录

```http
POST /api/user/login
```

```json
{ "userAccount": "alice_01", "userPassword": "password-1" }
```

- 账号或密码不对：40000「账号或密码错误」（不区分哪个不对）。
- 15 分钟内这个账号输错 5 次、或这个 IP 输错 20 次以后，返回 **42800**「密码输错太多次了，先完成验证」：拿一道 `purpose=login` 的题，带上 `challenge`、`nonce` 再登一次。登录成功后这个账号的次数清零。
- 成功后换一个新的会话 id（登录前的会话 id 作废），返回 `LoginUserVO`，其中 `lastLoginTime` / `lastLoginIp` 是**这次之前**那一次登录（第一次为空），`/user/get/login` 也一样。
- 以前的老密码（MD5）照常能登，登录成功时后端换成 BCrypt。

## 四、找回密码

### 1. 发验证码

```http
POST /api/user/password/forgot
```

```json
{ "account": "alice_01", "challenge": "…", "nonce": "…" }
```

`account` 填账号或绑定的邮箱（带 `@` 的当邮箱）。返回 `PasswordForgotVO`：`{ "email": "al***@qq.com" }`，验证码发到了这个邮箱。

- 账号不存在：「账号不存在」；账号没绑邮箱：「这个账号没有绑定邮箱，请联系管理员重置密码」。
- 填的是邮箱、但没有账号绑它：照样返回成功（打码的邮箱），不发邮件，不告诉别人这个邮箱注册过没有。
- 频率同注册。

### 2. 设新密码

```http
POST /api/user/password/reset
```

```json
{ "account": "alice_01", "code": "123456", "newPassword": "password-2", "checkPassword": "password-2" }
```

`account` 和发验证码时填的一样。成功后这个人所有登录着的会话失效（下次请求返回 40100），推送连接断开；之后用新密码登录。

## 五、绑定或更换邮箱（要登录）

先发验证码到**新**邮箱：`POST /api/user/email/code`，`purpose` 为 `bind`（新邮箱就是现在绑的：「已经绑定了这个邮箱」；被别人绑了：「这个邮箱已经绑定了别的账号」）。再：

```http
POST /api/user/email/bind
```

```json
{ "email": "new@qq.com", "code": "123456", "password": "现在的密码" }
```

现在的密码不对：「密码不对」。邮箱存小写，`LoginUserVO.email` 随之更新。

## 六、会话失效

密码变了（自己改、找回、管理员重置）以后，这个人别处登录着的会话在下一次请求时返回 40100（自己改密码的那个会话照常登录着）。前端照常按「未登录」处理即可。
