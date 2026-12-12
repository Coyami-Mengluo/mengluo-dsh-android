import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { test } from 'node:test';
import { assets, compact, filename, releases, verify } from './prepare-install-locks.mjs';

for (const release of releases) {
  const [name] = release;
  test(filename(release) + ' is a portable, pinned npm graph', () => {
    const text = readFileSync(join(assets, filename(release)), 'utf8');
    const lock = JSON.parse(text);
    assert.equal(compact(lock, release), text.replace(/\r\n/g, '\n'));
    assert.doesNotMatch(text, /file:|_authToken|"[a-z]:[\\/]|\/Users\/|\/home\/|\.tools\//i);
    if (name === 'pnpm') {
      assert.deepEqual(Object.keys(lock.packages), ['', 'node_modules/pnpm']);
      return;
    }
    const work = resolve(import.meta.dirname, '../.tools/install-locks');
    mkdirSync(work, { recursive: true });
    const directory = mkdtempSync(join(work, 'verify-'));
    writeFileSync(join(directory, 'package-lock.json'), text);
    verify(directory, release);
    for (const cpu of ['arm64', 'x64']) {
      assert.ok(Object.values(lock.packages).some(pkg => pkg.os?.includes('linux')
        && pkg.cpu?.includes(cpu) && pkg.libc?.includes('glibc')), 'missing Linux ' + cpu);
    }
  });
}

test('lock generation rejects changed pins, links, foreign registries and path traversal', () => {
  const release = releases.at(-1);
  const text = readFileSync(join(assets, filename(release)), 'utf8');
  for (const change of [{ version: '11.7.1' }, { integrity: 'sha512-' + 'A'.repeat(86) + '==' },
    { link: true }, { resolved: 'https://mirror.invalid/pnpm.tgz' }]) {
    const lock = JSON.parse(text);
    Object.assign(lock.packages['node_modules/pnpm'], change);
    assert.throws(() => compact(lock, release));
  }
  const lock = JSON.parse(text);
  lock.packages['node_modules/../other'] = lock.packages['node_modules/pnpm'];
  assert.throws(() => compact(lock, release));
});
