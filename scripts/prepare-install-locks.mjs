// Node 24 + npm 11. Regenerate with --refresh to re-resolve transitive ranges.
// Without --refresh, preserve existing pins and check both Android guest CPUs.
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';

const root = resolve(import.meta.dirname, '..');
export const assets = join(root, 'app/src/main/assets/install-locks');
const registry = 'https://registry.npmjs.org/';
// Top-level SHA-512 values from the corresponding official registry releases.
export const releases = [
  ['@deepseek-ai/dsh', '0.1.7-rc.2', 'sha512-SQFhriLvza8GnFApnC5/32AgpcyKxrWnYXhvwDOLJdgWpkCX2EexyR9c8kCkMITJXnFLEN3Qb2CEh0W36vkLyw=='],
  ['@deepseek-ai/dsh', '0.2.2-rc.5', 'sha512-cNbp12tLYLUTXaVli7zwwMjzmmEVCD1PRldg4oKtXM4+lFYckcaliMS2PU/FoThB4iAN/fKOSID0nrtRZU4Gjw=='],
  ['@deepseek-ai/dsh', '0.3.0-alpha.1', 'sha512-qP2c/OmG7lcDSorLEEegSpOmoHqdGMRdhjAV72BeW32e8u5hI2dHiO2Hy6L2SahTsvVT4QK6x9vmWruiUmj97g=='],
  ['pnpm', '11.7.0', 'sha512-GcyFLBIMcSV2DyRD7mvgyltA+fUFmN4aCaHxd1A+AQ5Xwjx3ZG4B52HeWb+HT7IqM5jDOrlpH8E+uUa28PTWIA=='],
];

export const filename = ([name, version]) => name.split('/').at(-1) + '-' + version + '.json';

export function compact(lock, [name, version, integrity]) {
  assert.equal(lock.lockfileVersion, 3);
  const packages = lock.packages;
  assert.deepEqual(packages[''], { dependencies: { [name]: version } });
  const top = packages['node_modules/' + name];
  assert.equal(top.version, version);
  assert.equal(top.integrity, integrity);
  for (const [path, pkg] of Object.entries(packages)) {
    if (!path) continue;
    assert.match(path, /^node_modules\/[a-zA-Z0-9@_.\/-]+$/);
    assert.ok(!path.split('/').some(part => ['', '.', '..'].includes(part)) && !pkg.link);
    assert.match(pkg.integrity ?? '', /^sha512-[A-Za-z0-9+/]{86}==$/);
    assert.match(pkg.resolved ?? '', /^https:\/\/registry\.npmjs\.org\/[a-zA-Z0-9@_.\/-]+\.tgz$/);
    // Preserve dependency edges, peers, engines, bin entries and platform filters.
    delete pkg.license;
    delete pkg.funding;
  }
  // npm names the top-level lock after its temporary working directory.
  const text = JSON.stringify({ lockfileVersion: 3, requires: true, packages }) + '\n';
  assert.ok(Buffer.byteLength(text) < 400_000);
  return text;
}

export function verify(directory, [name, version, integrity]) {
  if (name === '@deepseek-ai/dsh') {
    execFileSync(process.execPath, [join(assets, '../runtime-verify.mjs'), directory, version, integrity]);
  }
}

function prepare() {
  const node = dirname(process.execPath);
  const npm = [process.env.NPM_CLI, process.env.npm_execpath, join(node, 'node_modules/npm/bin/npm-cli.js'),
    join(node, '../lib/node_modules/npm/bin/npm-cli.js')].find(file => file && existsSync(file));
  if (!npm) throw Error('Set NPM_CLI to the npm 11 npm-cli.js path');
  const work = join(root, '.tools/install-locks');
  mkdirSync(work, { recursive: true });
  mkdirSync(assets, { recursive: true });
  const refresh = process.argv.includes('--refresh');
  for (const release of releases) {
    const [name, version] = release;
    const target = join(assets, filename(release));
    const directory = mkdtempSync(join(work, 'candidate-'));
    const lock = join(directory, 'package-lock.json');
    writeFileSync(join(directory, 'package.json'), JSON.stringify({ dependencies: { [name]: version } }));
    for (const file of ['npmrc', 'npmrc.global']) writeFileSync(join(directory, file), '');
    const run = (...args) => execFileSync(process.execPath, [npm, ...args, '--os=linux', '--libc=glibc',
      '--omit=dev', '--ignore-scripts', '--engine-strict', '--save-exact', '--no-audit', '--no-fund',
      '--no-update-notifier', '--registry=' + registry, '--cache=' + join(work, 'cache'),
      '--userconfig=' + join(directory, 'npmrc'), '--globalconfig=' + join(directory, 'npmrc.global')],
      { cwd: directory, stdio: ['ignore', 'ignore', 'inherit'] });
    if (refresh || !existsSync(target)) run('install', '--package-lock-only', '--cpu=arm64');
    else writeFileSync(lock, readFileSync(target));
    const text = compact(JSON.parse(readFileSync(lock, 'utf8')), release);
    writeFileSync(lock, text);
    verify(directory, release);
    for (const cpu of ['arm64', 'x64']) run('ci', '--offline', '--dry-run', '--cpu=' + cpu);
    assert.equal(readFileSync(lock, 'utf8'), text);
    writeFileSync(target, text);
    console.log(filename(release), Buffer.byteLength(text), 'bytes, Linux arm64/x64 dry runs passed');
  }
}

if (import.meta.main) prepare();
