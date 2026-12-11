'use strict';
/*
 * myBox 的 Node 源宿主脚本（由 components/node 的 NodeComponent 用 nodejs-mobile 启动）。
 *
 * 用法：node host.js <controlPort> <defaultSourcePort>
 *
 * 一个进程只跑一条源，控制通道（只监听 127.0.0.1）：
 *   GET  /health           → {"ok":true,"port":<当前源端口>}
 *   GET  /status           → {"ok":true,"dir":...,"port":...}
 *   POST /load   {dir,port} → 停掉旧源，切到 dir/index.js，调用它导出的 start()，返回实际端口
 *   POST /stop              → 停掉当前源（Node 进程保留）
 *
 * 源依赖 process.cwd()（缓存目录）和 process.env.PORT（监听端口），所以切源时先 chdir/改 env 再 require。
 * 不 import 任何第三方包，nodejs-mobile 自带的内置模块就够。
 */
const http = require('http');
const path = require('path');
const fs = require('fs');

const controlPort = Number(process.argv[2] || 0);
const defaultSourcePort = Number(process.argv[3] || 9988);
const logFile = process.argv[4] || '';

function log(message) {
  if (!logFile) return;
  try {
    fs.appendFileSync(logFile, new Date().toISOString() + ' ' + message + '\n');
  } catch (e) {
    // 日志写不进去不影响源
  }
}

process.on('uncaughtException', function (e) {
  log('uncaught: ' + ((e && e.stack) || e));
  process.exit(1);
});

log('host start, argv=' + JSON.stringify(process.argv));

let current = null;
let currentDir = null;
let currentPort = 0;
let queue = Promise.resolve();

// CatVodOpen 源在 require 时不应自己启动（官方宿主同样设置这个变量）
process.env.CATVOD_DISABLE_AUTOSTART = '1';

// 官方 Node 宿主（FongMi nodejs/bootstrap.js）注入的两个全局：
// 源用 catServerFactory 建 Nitro/Fastify 服务，用 catDartServerPort 给 messageToDart 用。
// 我们不转发消息，catDartServerPort 返回 0，源里的 messageToDart 会直接变成 no-op。
globalThis.catDartServerPort = function () {
  return 0;
};

let factoryUsed = false;
let factoryListening = null;

globalThis.catServerFactory = function (handler) {
  factoryUsed = true;
  const server = http.createServer(handler);
  const listen = server.listen.bind(server);
  server.listen = function () {
    const callback = typeof arguments[arguments.length - 1] === 'function'
      ? arguments[arguments.length - 1] : undefined;
    // 源自己会传 0.0.0.0 和固定端口；只监听本机、端口交给系统分配，避免暴露到局域网和端口冲突
    return listen({ host: '127.0.0.1', port: 0, exclusive: true }, callback);
  };
  server.once('listening', function () {
    const address = server.address();
    if (address && typeof address === 'object' && address.port) {
      currentPort = address.port;
      if (factoryListening) {
        const resolve = factoryListening;
        factoryListening = null;
        resolve();
      }
    }
  });
  return server;
};

/** 有的源（Nitro/Fastify）的 start() 在 listen 完成前就 resolve，等真正监听后再返回端口。 */
function waitListening(timeoutMs) {
  if (currentPort > 0) return Promise.resolve();
  return new Promise(function (resolve) {
    const timer = setTimeout(function () {
      factoryListening = null;
      resolve();
    }, timeoutMs);
    factoryListening = function () {
      clearTimeout(timer);
      resolve();
    };
  });
}

function describe(e) {
  return e && e.message ? e.message : String(e);
}

async function stopCurrent() {
  const mod = current;
  current = null;
  currentDir = null;
  currentPort = 0;
  factoryUsed = false;
  factoryListening = null;
  if (mod && typeof mod.stop === 'function') {
    try {
      await mod.stop();
    } catch (e) {
      console.error('[mybox] 停止旧源失败：' + describe(e));
    }
  }
}

async function startSource(dir, port) {
  await stopCurrent();
  process.env.HOST = '127.0.0.1';
  process.env.PORT = String(port);
  // 新版 CatVodOpen 源读 DEV_HTTP_PORT；有的源把缓存写到 HOME
  process.env.DEV_HTTP_PORT = String(port);
  process.env.HOME = dir;
  process.chdir(dir);
  const file = path.join(dir, 'index.js');
  delete require.cache[require.resolve(file)];
  // CatVodOpen 的 index.config.js 是源的配置模块（账号、开关等），导出对象传给 start(config)
  const configFile = path.join(dir, 'index.config.js');
  let config;
  if (fs.existsSync(configFile)) {
    delete require.cache[require.resolve(configFile)];
    const loaded = require(configFile);
    config = loaded && loaded.default ? loaded.default : loaded;
  }
  const mod = require(file);
  const runtime = mod && mod.default ? mod.default : mod;
  if (!runtime || typeof runtime.start !== 'function') throw new Error('index.js 没有导出 start()');
  current = runtime;
  currentDir = dir;
  const info = await runtime.start(config);
  if (factoryUsed && currentPort <= 0) await waitListening(20000);
  if (currentPort <= 0) currentPort = info && typeof info === 'object' && info.port ? Number(info.port) : port;
  console.log('[mybox] 源已启动：' + currentDir + ' @ ' + currentPort);
  return currentPort;
}

function reply(res, code, payload) {
  const body = JSON.stringify(payload == null ? {} : payload);
  res.writeHead(code, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(body),
  });
  res.end(body);
}

function readJson(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on('data', function (chunk) {
      size += chunk.length;
      if (size > 1024 * 1024) {
        reject(new Error('请求体太大'));
        req.destroy();
      } else {
        chunks.push(chunk);
      }
    });
    req.on('end', function () {
      if (!chunks.length) return resolve({});
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
      } catch (e) {
        reject(e);
      }
    });
    req.on('error', reject);
  });
}

const server = http.createServer(function (req, res) {
  const url = (req.url || '').split('?')[0];
  const done = function (promise) {
    promise.then(
      function (value) {
        reply(res, 200, value);
      },
      function (e) {
        reply(res, 500, { ok: false, error: describe(e) });
      },
    );
  };

  if (req.method === 'GET' && url === '/health') {
    return reply(res, 200, { ok: true, port: currentPort });
  }
  if (req.method === 'GET' && url === '/status') {
    return reply(res, 200, { ok: true, dir: currentDir, port: currentPort });
  }
  if (req.method === 'POST' && url === '/load') {
    return readJson(req).then(
      function (body) {
        const dir = String(body.dir || '');
        const port = Number(body.port || defaultSourcePort);
        if (!dir) return reply(res, 400, { ok: false, error: '缺少 sourceDir' });
        queue = queue.catch(function () {}).then(function () {
          return startSource(dir, port);
        });
        done(queue.then(function (p) {
          return { ok: true, port: p };
        }));
      },
      function (e) {
        reply(res, 400, { ok: false, error: describe(e) });
      },
    );
  }
  if (req.method === 'POST' && url === '/stop') {
    queue = queue.catch(function () {}).then(stopCurrent);
    return done(queue.then(function () {
      return { ok: true };
    }));
  }
  reply(res, 404, { ok: false, error: 'not found' });
});

server.on('error', function (e) {
  console.error('[mybox] 控制通道启动失败：' + describe(e));
});

server.listen(controlPort, '127.0.0.1', function () {
  log('control listening on 127.0.0.1:' + controlPort);
  console.log('[mybox] 控制通道监听 127.0.0.1:' + controlPort);
});
