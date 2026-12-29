import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

import { maestroSections } from './maestro-sections.mjs';

function folder(t, ...paths) {
  const root = mkdtempSync(join(tmpdir(), 'maestro-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  for (const path of paths) {
    mkdirSync(join(root, path.endsWith('/') ? path : dirname(path)), { recursive: true });
    if (!path.endsWith('/')) writeFileSync(join(root, path), '');
  }
  return root;
}

test('lists each section folder once, sorted', (t) => {
  const root = folder(t, 'flows/gyms/b.yaml', 'flows/core/smoke.yaml', 'flows/gyms/a.yaml');
  assert.deepEqual(maestroSections(root), ['core', 'gyms']);
});

test('accepts the configuration, subflows, install-replace flows and fixtures', (t) => {
  const root = folder(
    t,
    'flows/core/smoke.yaml',
    'config.yaml',
    'subflows/sign-in.yaml',
    'install-replace/seed.yaml',
    'fixtures/a.denz.json',
  );
  assert.deepEqual(maestroSections(root), ['core']);
});

for (const path of ['new.yaml', 'flows/new.yaml', 'flows/gyms/deeper/new.yaml', 'other/new.yml', 'fixtures/new.yaml']) {
  test(`names a flow outside a section folder: ${path}`, (t) => {
    const root = folder(t, 'flows/core/smoke.yaml', 'flows/gyms/gyms.yaml', path);
    assert.throws(() => maestroSections(root), new RegExp(`^Error: ${path}: a flow must be in flows/<section>/`));
  });
}

test('names an empty section', (t) => {
  const root = folder(t, 'flows/core/smoke.yaml', 'flows/gyms/');
  assert.throws(() => maestroSections(root), /flows\/gyms: a section needs at least one flow/);
});

test('refuses a section name that does not fit a job or artifact name', (t) => {
  const root = folder(t, 'flows/core/smoke.yaml', 'flows/My Gyms/gyms.yaml');
  assert.throws(() => maestroSections(root), /flows\/My Gyms: a section name/);
});

test('requires the section that verifies install-replace', (t) => {
  assert.throws(() => maestroSections(folder(t, 'flows/gyms/gyms.yaml')), /flows\/core: missing/);
});

test('the command prints the sections of the committed flows as JSON', () => {
  const script = fileURLToPath(new URL('./maestro-sections.mjs', import.meta.url));
  const maestro = fileURLToPath(new URL('../maestro', import.meta.url));
  const result = spawnSync(process.execPath, [script, maestro], { encoding: 'utf8' });
  assert.equal(result.status, 0, result.stderr);
  assert.deepEqual(JSON.parse(result.stdout), maestroSections(maestro));
});
