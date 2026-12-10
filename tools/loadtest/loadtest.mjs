// 精简版压测：N 个用户几乎同时各交一次代码，然后像页面一样每秒查一次排队状态，
// 判完再拉结果、（通过时）击败率、我的提交、题目，和 ProblemView 判完后做的一样（鸭鸭的反应不算）。
// 同时记录：每个接口的次数和耗时、每秒请求数、MySQL 每秒执行的语句数、后端堆内存和进程内存、假沙箱的统计。
//
// 用法（后端、假沙箱、MySQL 先起好，见同目录的 README.md）：
//   node loadtest.mjs --question <题目 id> [--users 100] [--spread 3] [--label baseline]
//                     [--outage-at 20 --outage-seconds 30 --outage-mode reset|503] [--sse 1] [--timeout 1800]
// 环境变量（都有默认值）：LT_BASE 后端（http://127.0.0.1:8102/api）、LT_SANDBOX 假沙箱（http://127.0.0.1:8100）、
//   LT_MYSQL mysql 客户端（mysql）、LT_MYSQL_PWD 开发库 root 密码（oj_dev）、LT_JSTAT jstat（jstat）、
//   LT_BACKEND_PID 后端进程号（不给时在 Windows 上按 8102 端口找）、LT_OUT 结果目录（./loadtest-results）
import { spawn, execFile, execFileSync } from "node:child_process";
import { promisify } from "node:util";
import { mkdirSync, writeFileSync } from "node:fs";
import { readFile } from "node:fs/promises";
import path from "node:path";
import { performance } from "node:perf_hooks";

const BASE = process.env.LT_BASE || "http://127.0.0.1:8102/api";
const SANDBOX = process.env.LT_SANDBOX || "http://127.0.0.1:8100";
const MYSQL = process.env.LT_MYSQL || "mysql";
const MYSQL_PWD = process.env.LT_MYSQL_PWD || "oj_dev";
const JSTAT = process.env.LT_JSTAT || "jstat";
const OUT = process.env.LT_OUT || "loadtest-results";
const PASSWORD = "12345678";
const LANG_MIX = [["cpp", 40], ["java", 25], ["python", 25], ["go", 5], ["javascript", 5]];
const VERDICT_MIX = [["AC", 70], ["WA", 20], ["RE", 10]];
const SAMPLE_MS = 2000;

const args = Object.fromEntries(
  process.argv.slice(2).reduce((pairs, value, i, all) => (value.startsWith("--") ? [...pairs, [value.slice(2), all[i + 1]]] : pairs), [])
);
const QUESTION = args.question;
const USERS = Number(args.users ?? 100);
const SPREAD = Number(args.spread ?? 3);
const LABEL = args.label ?? "baseline";
const SSE = (args.sse ?? "1") === "1";
const OUTAGE_AT = args["outage-at"] == null ? null : Number(args["outage-at"]);
const OUTAGE_SECONDS = Number(args["outage-seconds"] ?? 30);
const OUTAGE_MODE = args["outage-mode"] ?? "reset";
const TIMEOUT = Number(args.timeout ?? 1800);
if (!QUESTION) {
  console.error("缺少 --question");
  process.exit(2);
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const pick = (mix, i) => {
  // 按比例均匀分配（不随机），每次压测的组成一样
  const total = mix.reduce((s, [, w]) => s + w, 0);
  let slot = ((i * 37) % 100) * (total / 100);
  for (const [value, weight] of mix) {
    if (slot < weight) return value;
    slot -= weight;
  }
  return mix[0][0];
};
const percentile = (values, p) => {
  if (!values.length) return null;
  const sorted = [...values].sort((a, b) => a - b);
  return sorted[Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1)];
};
const round = (v, d = 0) => (v == null ? null : Math.round(v * 10 ** d) / 10 ** d);

// region 请求和记录

const t0 = performance.now();
const now = () => (performance.now() - t0) / 1000;
const requests = []; // { name, ms, at, status, code, err }
let recording = false;

async function call(user, name, method, path, body) {
  const started = performance.now();
  let status = 0, code = null, data = null, err = null;
  try {
    const headers = {};
    if (user.cookie) headers.cookie = user.cookie;
    if (body !== undefined) headers["content-type"] = "application/json";
    const res = await fetch(BASE + path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(30000),
    });
    status = res.status;
    for (const cookie of res.headers.getSetCookie?.() ?? []) {
      const pair = cookie.split(";")[0];
      if (/^[A-Za-z_]*SESSION[A-Za-z_]*=/i.test(pair)) user.cookie = pair;
    }
    const text = await res.text();
    try {
      const json = JSON.parse(text);
      code = json.code;
      data = json.data;
    } catch {
      // 不是 JSON 的响应只记状态码
    }
  } catch (error) {
    err = error.name === "TimeoutError" ? "timeout" : error.cause?.code || error.name || String(error);
  }
  if (recording) requests.push({ name, ms: performance.now() - started, at: now(), status, code, err });
  return { ok: status === 200 && code === 0, status, code, data, err };
}

async function pool(items, size, task) {
  let next = 0;
  await Promise.all(
    Array.from({ length: Math.min(size, items.length) }, async () => {
      while (next < items.length) await task(items[next++]);
    })
  );
}

// endregion

// region 采样：MySQL、后端内存、假沙箱

// 采样都用异步的子进程：同步调用会卡住本脚本的事件循环，轮询就跟着变慢（第一次基线就是这样少查了一半）
const run = promisify(execFile);
const mysqlStatus = async () => {
  const { stdout: out } = await run(
    MYSQL,
    ["-uroot", "-N", "-B", "-e",
      "SHOW GLOBAL STATUS WHERE Variable_name IN ('Questions','Com_select','Com_insert','Com_update','Com_delete','Threads_connected','Threads_running','Innodb_rows_read','Innodb_rows_updated','Innodb_rows_inserted')"],
    { env: { ...process.env, MYSQL_PWD }, encoding: "utf8" }
  );
  return Object.fromEntries(out.trim().split(/\r?\n/).map((line) => {
    const [k, v] = line.split("\t");
    return [k, Number(v)];
  }));
};

const backendPid = () => {
  if (process.env.LT_BACKEND_PID) return process.env.LT_BACKEND_PID;
  if (process.platform !== "win32") return null;
  const out = execFileSync("netstat", ["-ano"], { encoding: "utf8" });
  const line = out.split(/\r?\n/).find((l) => /:8102\s/.test(l) && /LISTENING/.test(l));
  return line ? line.trim().split(/\s+/).pop() : null;
};

const workingSetMb = async (pid) => {
  if (!pid) return null;
  if (process.platform !== "win32") {
    try {
      const status = await readFile(`/proc/${pid}/status`, "utf8");
      const kb = Number((status.match(/VmRSS:\s+(\d+)/) || [])[1]);
      return kb ? kb / 1024 : null;
    } catch {
      return null;
    }
  }
  try {
    const { stdout: out } = await run("tasklist", ["/FI", `PID eq ${pid}`, "/FO", "CSV", "/NH"], { encoding: "utf8" });
    const cols = out.trim().split('","');
    return Number(cols[cols.length - 1].replace(/[^0-9]/g, "")) / 1024;
  } catch {
    return null;
  }
};

const sandboxStats = async () => {
  try {
    return await (await fetch(`${SANDBOX}/__stats`)).json();
  } catch {
    return null;
  }
};

const samples = []; // { at, mysql, heapMb, rssMb, gc }
let jstatLatest = null;
let jstatProc = null;

function startJstat(pid) {
  if (!pid) return;
  jstatProc = spawn(JSTAT, ["-gc", pid, String(SAMPLE_MS)], { stdio: ["ignore", "pipe", "ignore"] });
  // 找不到 jstat 时只是没有堆内存的数，不影响压测
  jstatProc.on("error", (error) => console.warn(`jstat 起不来（${error.code}），不采样堆内存`));
  let header = null;
  let buffer = "";
  jstatProc.stdout.on("data", (chunk) => {
    buffer += chunk.toString();
    const lines = buffer.split(/\r?\n/);
    buffer = lines.pop();
    for (const line of lines) {
      const cols = line.trim().split(/\s+/);
      if (cols[0] === "S0C") header = cols;
      else if (header && cols.length === header.length) {
        const v = Object.fromEntries(header.map((h, i) => [h, Number(cols[i])]));
        jstatLatest = {
          heapUsedMb: (v.S0U + v.S1U + v.EU + v.OU) / 1024,
          heapCommittedMb: (v.S0C + v.S1C + v.EC + v.OC) / 1024,
          oldUsedMb: v.OU / 1024,
          metaMb: v.MU / 1024,
          ygc: v.YGC, fgc: v.FGC, gcSeconds: v.GCT,
        };
      }
    }
  });
}

// 本脚本自己的事件循环延迟：大了说明压测端忙不过来，轮询间隔和耗时都不准
const loopLag = [];
let lagTimer = performance.now();
setInterval(() => {
  const t = performance.now();
  loopLag.push(Math.max(0, t - lagTimer - 100));
  lagTimer = t;
}, 100).unref();

let sampling = false;
async function sampler(pid) {
  sampling = true;
  while (sampling) {
    const at = now();
    const [mysql, rssMb] = await Promise.all([mysqlStatus().catch(() => null), workingSetMb(pid)]);
    samples.push({ at, mysql, jvm: jstatLatest, rssMb });
    await sleep(Math.max(0, SAMPLE_MS - (now() - at) * 1000));
  }
}

// endregion

// region 场景

const users = Array.from({ length: USERS }, (_, i) => ({
  account: `lt${String(i + 1).padStart(3, "0")}`,
  index: i,
  language: pick(LANG_MIX, i),
  verdict: pick(VERDICT_MIX, i * 7 + 3),
  cookie: null,
}));

async function login(user) {
  const r = await call(user, "user/login", "POST", "/user/login", { userAccount: user.account, userPassword: PASSWORD });
  if (!r.ok) throw new Error(`${user.account} 登录失败：HTTP ${r.status} code ${r.code} ${r.err ?? ""}`);
}

const sseStreams = [];
function openSse(user) {
  const controller = new AbortController();
  sseStreams.push(controller);
  const state = { user: user.account, ready: false, ended: false, error: null };
  (async () => {
    try {
      const res = await fetch(`${BASE}/realtime/stream`, { headers: { cookie: user.cookie, accept: "text/event-stream" }, signal: controller.signal });
      const reader = res.body.getReader();
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        if (!state.ready && new TextDecoder().decode(value).includes("event:ready")) state.ready = true;
      }
      state.ended = true;
    } catch (error) {
      if (error.name !== "AbortError") state.error = error.cause?.code || error.name;
    }
  })();
  return state;
}

const results = []; // 每个提交一条
async function submitAndWatch(user) {
  await sleep(Math.random() * SPREAD * 1000);
  const record = { user: user.account, language: user.language, expect: user.verdict, submittedAt: now() };
  results.push(record);
  const code = `// 压测提交 ${user.account}\n//LT:${user.verdict}\nint main() { return 0; }\n`;
  const submit = await call(user, "submit/do", "POST", "/question/question_submit/do", { questionId: QUESTION, language: user.language, code });
  if (!submit.ok) {
    record.error = `提交失败：HTTP ${submit.status} code ${submit.code} ${submit.err ?? ""}`;
    return;
  }
  const id = submit.data;
  record.id = id;
  record.acceptedAt = now();
  let polls = 0;
  for (;;) {
    if (now() - record.submittedAt > TIMEOUT) {
      record.error = "超时还没判完";
      return;
    }
    const queue = await call(user, "queue/status", "GET", `/question/question_submit/queue/status?id=${id}`);
    polls++;
    if (queue.ok && queue.data && (queue.data.status === 0 || queue.data.status === 1)) {
      if (queue.data.status === 1 && record.runningAt == null) record.runningAt = now();
      record.maxAhead = Math.max(record.maxAhead ?? 0, Number(queue.data.aheadCount ?? 0));
      await sleep(1000);
      continue;
    }
    const detail = await call(user, "submit/get", "GET", `/question/question_submit/get?id=${id}`);
    if (!detail.ok || !detail.data || detail.data.status === 0 || detail.data.status === 1) {
      await sleep(1000);
      continue;
    }
    record.doneAt = now();
    record.polls = polls;
    record.status = detail.data.status;
    let message = "";
    try {
      message = JSON.parse(detail.data.judgeInfo || "{}").message || "";
    } catch {
      message = "";
    }
    record.verdict = String(message).split("\n")[0] || (record.status === 3 ? "（FAILED，无结论）" : "");
    break;
  }
  // 页面判完后：通过了取击败率；刷新我的提交；刷新题目（提交数、通过数）
  if (/^(Accepted|通过|答案正确)/i.test(record.verdict)) {
    await call(user, "submit/rank", "GET", `/question/question_submit/rank?id=${id}`);
  }
  await call(user, "submit/my/list", "POST", "/question/question_submit/my/list/page", { questionId: QUESTION, current: 1, pageSize: 10 });
  await call(user, "question/get/vo", "GET", `/question/get/vo?id=${QUESTION}`);
}

// endregion

async function main() {
  const pid = backendPid();
  console.log(`[${round(now(), 1)}s] 后端 PID ${pid ?? "未知（不采样后端内存，可以设 LT_BACKEND_PID）"}；${USERS} 个用户登录`);
  await pool(users, 10, login);

  const sse = SSE ? users.map(openSse) : [];
  if (SSE) {
    await sleep(3000);
    console.log(`[${round(now(), 1)}s] 推送连接：${sse.filter((s) => s.ready).length}/${USERS} 收到 ready`);
  }

  startJstat(pid);
  void sampler(pid);
  console.log(`[${round(now(), 1)}s] 空闲采样 10 秒（只有判题调度在轮询、推送连接在心跳）`);
  await sleep(10000);
  const idleEnd = now();

  await fetch(`${SANDBOX}/__reset`, { method: "POST" });
  recording = true;
  const burstStart = now();
  console.log(`[${round(now(), 1)}s] 开始：${USERS} 人在 ${SPREAD} 秒内各交一次`);
  let outage = null;
  if (OUTAGE_AT != null) {
    outage = (async () => {
      await sleep(OUTAGE_AT * 1000);
      await fetch(`${SANDBOX}/__mode`, { method: "POST", body: JSON.stringify({ fail: OUTAGE_MODE, seconds: OUTAGE_SECONDS }) });
      console.log(`[${round(now(), 1)}s] 假沙箱开始出故障（${OUTAGE_MODE}，${OUTAGE_SECONDS} 秒）`);
    })();
  }
  const progress = setInterval(() => {
    const done = results.filter((r) => r.doneAt != null || r.error).length;
    console.log(`[${round(now(), 1)}s] 已判完 ${done}/${USERS}`);
  }, 15000);
  await Promise.all(users.map(submitAndWatch));
  clearInterval(progress);
  await outage;
  const burstEnd = now();
  recording = false;
  console.log(`[${round(now(), 1)}s] 全部结束，再采样 6 秒`);
  await sleep(6000);
  sampling = false;
  jstatProc?.kill();
  const sandbox = await sandboxStats();
  for (const c of sseStreams) c.abort();

  // region 汇总
  const burstSamples = samples.filter((s) => s.at >= burstStart && s.at <= burstEnd + SAMPLE_MS / 1000);
  const idleSamples = samples.filter((s) => s.at <= idleEnd);
  const rate = (list, key) => {
    const out = [];
    for (let i = 1; i < list.length; i++) {
      const a = list[i - 1], b = list[i];
      if (a.mysql && b.mysql) out.push((b.mysql[key] - a.mysql[key]) / (b.at - a.at));
    }
    return out;
  };
  const delta = (list, key) => (list.length > 1 && list[0].mysql && list.at(-1).mysql ? list.at(-1).mysql[key] - list[0].mysql[key] : null);
  const duration = burstEnd - burstStart;
  const finished = results.filter((r) => r.doneAt != null);
  const waits = finished.map((r) => r.doneAt - r.submittedAt);
  const queueWaits = finished.filter((r) => r.runningAt != null).map((r) => r.runningAt - r.submittedAt);
  const byName = {};
  for (const r of requests) (byName[r.name] ??= []).push(r);
  const endpoints = Object.entries(byName).map(([name, list]) => ({
    name,
    count: list.length,
    perSecond: round(list.length / duration, 1),
    p50: round(percentile(list.map((r) => r.ms), 50)),
    p95: round(percentile(list.map((r) => r.ms), 95)),
    p99: round(percentile(list.map((r) => r.ms), 99)),
    max: round(Math.max(...list.map((r) => r.ms))),
    errors: list.filter((r) => r.status !== 200 || r.code !== 0).length,
  }));
  const perSecond = {};
  for (const r of requests) perSecond[Math.floor(r.at)] = (perSecond[Math.floor(r.at)] ?? 0) + 1;
  const verdicts = {};
  for (const r of results) {
    const key = r.error ? `错误：${r.error}` : `${r.status === 2 ? "SUCCEED" : r.status === 3 ? "FAILED" : r.status} ${r.verdict}`;
    verdicts[key] = (verdicts[key] ?? 0) + 1;
  }
  const expectMap = { AC: /^(Accepted|通过|答案正确)/i, WA: /^(Wrong Answer|答案错误)/i, RE: /^(Runtime Error|运行错误)/i };
  const mismatched = finished.filter((r) => !expectMap[r.expect].test(r.verdict)).length;
  const jvm = burstSamples.map((s) => s.jvm).filter(Boolean);
  const firstJvm = samples.find((s) => s.jvm)?.jvm;
  const lastJvm = samples.findLast((s) => s.jvm)?.jvm;
  const summary = {
    label: LABEL,
    at: new Date().toISOString(),
    scenario: { users: USERS, spreadSeconds: SPREAD, question: QUESTION, sse: SSE, languages: LANG_MIX, verdicts: VERDICT_MIX,
      outage: OUTAGE_AT == null ? null : { at: OUTAGE_AT, seconds: OUTAGE_SECONDS, mode: OUTAGE_MODE } },
    judging: {
      durationSeconds: round(duration, 1),
      finished: finished.length,
      errors: results.filter((r) => r.error).length,
      throughputPerMinute: round((finished.length / duration) * 60, 1),
      waitSeconds: { p50: round(percentile(waits, 50), 1), p95: round(percentile(waits, 95), 1), max: round(Math.max(...waits), 1) },
      queueWaitSeconds: { p50: round(percentile(queueWaits, 50), 1), p95: round(percentile(queueWaits, 95), 1), max: round(Math.max(...queueWaits), 1) },
      pollsPerSubmission: { p50: percentile(finished.map((r) => r.polls), 50), max: Math.max(...finished.map((r) => r.polls)) },
      verdicts,
      notAsExpected: mismatched,
    },
    http: {
      total: requests.length,
      perSecondAvg: round(requests.length / duration, 1),
      perSecondPeak: Math.max(...Object.values(perSecond)),
      endpoints,
    },
    mysql: {
      idleQueriesPerSecond: round(percentile(rate(idleSamples, "Questions"), 50), 1),
      queriesPerSecondAvg: round(delta(burstSamples, "Questions") / (burstSamples.at(-1)?.at - burstSamples[0]?.at), 1),
      queriesPerSecondPeak: round(Math.max(...rate(burstSamples, "Questions")), 1),
      selects: delta(burstSamples, "Com_select"),
      inserts: delta(burstSamples, "Com_insert"),
      updates: delta(burstSamples, "Com_update"),
      rowsReadPerSecondPeak: round(Math.max(...rate(burstSamples, "Innodb_rows_read")), 0),
      threadsConnectedMax: Math.max(...burstSamples.filter((s) => s.mysql).map((s) => s.mysql.Threads_connected)),
      threadsRunningMax: Math.max(...burstSamples.filter((s) => s.mysql).map((s) => s.mysql.Threads_running)),
    },
    backend: {
      heapUsedMbMax: round(Math.max(...jvm.map((j) => j.heapUsedMb)), 1),
      heapCommittedMbMax: round(Math.max(...jvm.map((j) => j.heapCommittedMb)), 1),
      oldGenMbMax: round(Math.max(...jvm.map((j) => j.oldUsedMb)), 1),
      workingSetMbMax: round(Math.max(...burstSamples.map((s) => s.rssMb).filter((v) => v != null)), 1),
      workingSetMbIdle: round(idleSamples.at(-1)?.rssMb, 1),
      youngGcs: lastJvm && firstJvm ? lastJvm.ygc - firstJvm.ygc : null,
      fullGcs: lastJvm && firstJvm ? lastJvm.fgc - firstJvm.fgc : null,
      gcSeconds: lastJvm && firstJvm ? round(lastJvm.gcSeconds - firstJvm.gcSeconds, 2) : null,
    },
    sandbox,
    client: { eventLoopLagMsP99: round(percentile(loopLag, 99)), eventLoopLagMsMax: round(Math.max(...loopLag)) },
    sse: SSE ? { ready: sse.filter((s) => s.ready).length, endedEarly: sse.filter((s) => s.ended).length, errors: sse.filter((s) => s.error).length } : null,
  };
  // endregion

  mkdirSync(OUT, { recursive: true });
  const stamp = new Date().toISOString().replace(/[-:]/g, "").slice(0, 15);
  const file = path.join(OUT, `${LABEL}-${stamp}.json`);
  writeFileSync(file, JSON.stringify({ summary, samples, results, perSecond }, null, 1));
  console.log(JSON.stringify(summary, null, 1));
  console.log(`结果：${file}`);
}

main().then(
  () => process.exit(0),
  (error) => {
    console.error("压测出错：", error);
    process.exit(1);
  }
);
