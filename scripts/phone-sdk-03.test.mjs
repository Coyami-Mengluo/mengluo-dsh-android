import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { once } from 'node:events';
import { mkdirSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { join, resolve } from 'node:path';
import { createInterface } from 'node:readline';
import { pathToFileURL } from 'node:url';

// Opt in with an isolated npm prefix containing @deepseek-ai/dsh@0.3.0-alpha.1.
// The newer SDK assembles its registries in the official Web profile.
const sdk = process.env.MENG_LUO_HARNESS_WEB_SDK;
test('Harness 0.3.0-alpha.1 Web loads the phone tools and enforces Stop across real session turns',
  { skip: !sdk, timeout: 60_000 }, async () => {
    const cli = resolve(sdk, 'node_modules/@deepseek-ai/dsh');
    assert.equal(JSON.parse(readFileSync(join(cli, 'package.json'), 'utf8')).version, '0.3.0-alpha.1');
    const tests = resolve('.tools/phone-probe/tests');
    mkdirSync(tests, { recursive: true });
    const root = mkdtempSync(join(tests, 'sdk-03-'));
    const home = join(root, 'home'), workspace = join(root, 'workspace');
    mkdirSync(home); mkdirSync(workspace);
    const patch = join(root, 'patch.yml');
    const shipped = readFileSync(resolve('app/src/main/assets/phone/patch.yml'), 'utf8');
    const plugin = pathToFileURL(resolve('app/src/main/assets/phone/plugin.mjs')).href;
    const hook = new URL('./fixtures/phone-sdk-03-probe.mjs', import.meta.url).href;
    writeFileSync(patch, shipped.replace('/opt/mengluo-phone/plugin.mjs', plugin).trimEnd()
      + '\n    - id: android-phone-test\n      name: ' + hook + '\n');

    const token = randomBytes(32).toString('hex'), calls = [];
    const bridge = createServer(async (request, response) => {
      if (request.method !== 'POST' || request.url !== '/v1' || request.headers.authorization !== 'Bearer ' + token) {
        response.writeHead(403).end(); return;
      }
      let body = '';
      for await (const chunk of request) body += chunk;
      const message = JSON.parse(body);
      calls.push(message);
      const result = message.op === 'begin' ? { status: 'active', lease: 'fixture-lease' }
        : message.op === 'ask' ? { status: 'answered', selected: ['A', 'B'], text: 'Other', answer: 'A、B\nOther' }
        : { status: 'user_cancelled' };
      response.setHeader('Content-Type', 'application/json');
      response.end(JSON.stringify(result));
    });
    bridge.listen(0, '127.0.0.1');
    await once(bridge, 'listening');
    // No user credentials, existing profiles, real native bridge, or external model calls.
    const env = {
      PATH: process.env.PATH, SystemRoot: process.env.SystemRoot, HOME: home, USERPROFILE: home,
      APPDATA: home, LOCALAPPDATA: home, TEMP: home, TMP: home, TMPDIR: home,
      DSH_HOME: join(home, '.dsh'), DSH_TELEMETRY_DISABLED: '1', MENG_LUO_HARNESS_WEB_SDK: resolve(sdk),
      ML_PHONE_URL: 'http://127.0.0.1:' + bridge.address().port + '/v1', ML_PHONE_TOKEN: token,
    };
    const child = spawn(process.execPath, [
      '--expose-internals', join(cli, 'lib/bin.js'), 'web', '--patch', patch,
      '--host', '127.0.0.1', '--port', '0', '--no-open',
    ], { env, cwd: workspace, windowsHide: true, stdio: ['ignore', 'pipe', 'pipe', 'ipc'] });
    const exited = once(child, 'exit');
    try {
      const signal = AbortSignal.timeout(50_000);
      const checked = new Promise((done, fail) => {
        signal.addEventListener('abort', () => fail(new Error('Timed out waiting for the Web phone probe')), { once: true });
        child.once('error', fail);
        child.once('exit', code => fail(new Error('Harness exited before the phone probe completed: ' + code)));
        child.on('message', message => {
          if (message?.phoneProbe === 'passed') done();
          if (message?.phoneProbe === 'failed') fail(new Error(message.error));
        });
        child.stderr.resume();
        // Wait until the official loader has activated all services. Never print the login URL.
        createInterface({ input: child.stdout }).on('line', line => {
          if (/^dsh web:\s*http:\/\/127\.0\.0\.1:\d+\/?\?token=/.test(line)) child.send({ phoneProbe: 'start' });
        });
      });
      await checked;
      const operations = calls.filter(call => call.op !== 'status');
      assert.deepEqual(operations.map(call => call.op), ['begin', 'ask', 'observe', 'begin']);
      const [first, ask, observe, next] = operations;
      assert.deepEqual(ask.options, ['A', 'B']); assert.equal(ask.multiple, true);
      assert.equal(ask.lease, 'fixture-lease'); assert.equal(observe.lease, 'fixture-lease');
      assert.ok(first.session); assert.equal(next.session, first.session);
      assert.equal(ask.owner, first.owner); assert.equal(observe.owner, first.owner);
      assert.notEqual(next.owner, first.owner);
    } finally {
      if (child.exitCode === null && child.signalCode === null) child.kill('SIGKILL');
      bridge.closeAllConnections(); bridge.close();
      await exited;
    }
  });
