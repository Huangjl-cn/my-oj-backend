// 压测用的假沙箱：不跑代码，按语言和用例数等一会儿再返回，只监听 127.0.0.1。
// 用法：node fake-sandbox.mjs <answers.json>
//   answers.json：[{ "input": 用例输入, "output": 预期输出 }]，由 lt-up.sh 从压测库导出
//
// 结果由提交的代码里的标记决定：//LT:AC 照答案输出（默认），//LT:WA 输出错的，//LT:RE 运行错误，//LT:CE 编译错误。
// 耗时模型（毫秒，可用环境变量 LT_SANDBOX_SPEED 整体放大缩小）：
//   每次请求先建容器 CONTAINER_MS，再编译（同时最多 2 个，和真沙箱一样），再逐个用例运行。
// 控制：
//   POST /__mode {"fail":"reset"|"503","seconds":30}  接下来若干秒所有请求（探活 /health 也一样）断开连接或返回 503
//   （模拟沙箱重启、出故障：重启时进程不在，探活也不通）
//   POST /__reset  清零统计；GET /__stats  看统计
import http from "node:http";
import { readFileSync } from "node:fs";

const PORT = Number(process.env.LT_SANDBOX_PORT || 8100);
const SPEED = Number(process.env.LT_SANDBOX_SPEED || 1);
const CONTAINER_MS = 700;
const COMPILE_MS = { cpp: 2500, java: 2000, go: 1500, python: 0, javascript: 0 };
const RUN_MS = { cpp: 40, java: 250, go: 40, python: 120, javascript: 100 };
const COMPILE_SLOTS = 2;

const strip = (text) => String(text ?? "").replace(/\r/g, "").replace(/\n+$/, "");
const answers = new Map(
  JSON.parse(readFileSync(process.argv[2], "utf8")).map((c) => [strip(c.input), String(c.output)])
);

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const jitter = (ms) => Math.round(ms * SPEED * (0.7 + Math.random() * 0.6));

let compiling = 0;
const compileQueue = [];
const acquireCompile = () =>
  compiling < COMPILE_SLOTS
    ? (compiling++, Promise.resolve())
    : new Promise((resolve) => compileQueue.push(resolve));
const releaseCompile = () => {
  const next = compileQueue.shift();
  if (next) next();
  else compiling--;
};

const fresh = () => ({
  requests: 0, ok: 0, failedByMode: 0, active: 0, maxActive: 0, totalMs: 0, maxMs: 0,
  maxCompileWaiting: 0, unknownInputs: 0, bodyBytesMax: 0, health: 0, healthFailed: 0,
});
let stats = fresh();
let failMode = null;
let failUntil = 0;

const send = (res, status, body) => {
  const text = JSON.stringify(body);
  res.writeHead(status, { "content-type": "application/json", "content-length": Buffer.byteLength(text) });
  res.end(text);
};

const readBody = (req) =>
  new Promise((resolve, reject) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => resolve(Buffer.concat(chunks)));
    req.on("error", reject);
  });

const execute = async (request) => {
  const language = String(request.language || "");
  const cases = Array.isArray(request.cases) ? request.cases : [];
  const code = String(request.code || "");
  const marker = (code.match(/\/\/LT:(AC|WA|RE|CE)/) || [])[1] || "AC";
  await sleep(jitter(CONTAINER_MS));
  if (COMPILE_MS[language]) {
    stats.maxCompileWaiting = Math.max(stats.maxCompileWaiting, compileQueue.length + 1);
    await acquireCompile();
    try {
      await sleep(jitter(COMPILE_MS[language]));
    } finally {
      releaseCompile();
    }
  }
  if (marker === "CE") {
    return { status: 2, message: "编译错误", outputList: [], judgeInfo: { message: "Compile Error\nmain.cpp:1: error: fake", time: 0, memory: 0 } };
  }
  const outputList = [];
  let time = 0;
  for (let i = 0; i < cases.length; i++) {
    const ms = jitter(RUN_MS[language] ?? 100);
    await sleep(ms);
    time = Math.max(time, Math.round(ms / 3));
    if (marker === "RE" && i === Math.min(2, cases.length - 1)) {
      return { status: 3, message: "运行错误", outputList, judgeInfo: { message: "Runtime Error\nfake: segmentation fault", time, memory: 20480 } };
    }
    const expected = answers.get(strip(cases[i].input));
    if (expected === undefined) stats.unknownInputs++;
    outputList.push(marker === "WA" ? "\"__wrong__\"" : (expected ?? "null"));
  }
  return { status: 1, message: "执行成功", outputList, judgeInfo: { message: null, time, memory: 10240 + Math.round(Math.random() * 40960) } };
};

const server = http.createServer(async (req, res) => {
  try {
    if (req.method === "GET" && req.url === "/health") {
      stats.health++;
      if (failMode && Date.now() < failUntil) {
        stats.healthFailed++;
        if (failMode === "reset") return req.socket.destroy();
        return send(res, 503, { code: 503, message: "service unavailable (fake)" });
      }
      return send(res, 200, { status: "UP" });
    }
    if (req.method === "GET" && req.url === "/__stats") return send(res, 200, { ...stats, failMode, failUntil, compiling });
    if (req.method === "POST" && req.url === "/__reset") {
      stats = fresh();
      return send(res, 200, { ok: true });
    }
    if (req.method === "POST" && req.url === "/__mode") {
      const body = JSON.parse((await readBody(req)).toString("utf8") || "{}");
      failMode = body.fail === "503" ? "503" : body.fail === "reset" ? "reset" : null;
      failUntil = failMode ? Date.now() + Number(body.seconds || 30) * 1000 : 0;
      return send(res, 200, { failMode, failUntil });
    }
    if (req.method === "POST" && req.url === "/executeCode") {
      stats.requests++;
      if (failMode && Date.now() < failUntil) {
        stats.failedByMode++;
        if (failMode === "reset") return req.socket.destroy();
        return send(res, 503, { code: 503, message: "service unavailable (fake)" });
      }
      const started = Date.now();
      stats.active++;
      stats.maxActive = Math.max(stats.maxActive, stats.active);
      try {
        const raw = await readBody(req);
        stats.bodyBytesMax = Math.max(stats.bodyBytesMax, raw.length);
        const result = await execute(JSON.parse(raw.toString("utf8")));
        stats.ok++;
        return send(res, 200, result);
      } finally {
        stats.active--;
        const ms = Date.now() - started;
        stats.totalMs += ms;
        stats.maxMs = Math.max(stats.maxMs, ms);
      }
    }
    send(res, 404, { code: 404, message: "not found" });
  } catch (error) {
    send(res, 200, { status: 4, message: "系统错误", outputList: [], judgeInfo: { message: "System Error\n" + error.message } });
  }
});

server.listen(PORT, "127.0.0.1", () => {
  console.log(`fake sandbox on 127.0.0.1:${PORT}, ${answers.size} answers, speed x${SPEED}`);
});
