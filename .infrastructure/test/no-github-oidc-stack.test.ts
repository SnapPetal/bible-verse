import assert from 'node:assert/strict';
import * as fs from 'node:fs';
import * as path from 'node:path';
import test from 'node:test';

test('the released GitHub deploy role is not synthesized by this app', () => {
  const root = path.resolve(import.meta.dirname, '..');
  assert.equal(fs.existsSync(path.join(root, 'lib/github-oidc-stack.ts')), false);

  for (const rel of ['bin/bibleverse.ts', 'bin/operator-oidc.ts']) {
    const source = fs.readFileSync(path.join(root, rel), 'utf8');
    assert.doesNotMatch(source, /new\s+GithubOidcStack/);
    assert.ok(!source.includes("roleName: 'GitHubActionsBibleVerseProdDeploy'"));
    assert.ok(!source.includes('roleName: "GitHubActionsBibleVerseProdDeploy"'));
  }
});
