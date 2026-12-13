import { execFileSync } from 'node:child_process';
import * as path from 'node:path';
import test from 'node:test';

test('the complete infrastructure project passes the pinned TypeScript compiler', () => {
  const root = path.resolve(import.meta.dirname, '..');
  const tsc = path.join(root, 'node_modules', '.bin', process.platform === 'win32' ? 'tsc.cmd' : 'tsc');
  execFileSync(tsc, ['--noEmit'], {
    cwd: root,
    stdio: 'pipe',
    timeout: 120000,
  });
});
