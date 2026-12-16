import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { comparisonFor, findOpenIssue, issueCommands, parseOpenIssueNumber } from './report-benchmark-issue.mjs';

const script = fileURLToPath(new URL('./report-benchmark-issue.mjs', import.meta.url));

const runUrl = 'https://github.com/aronrohden/Denz/actions/runs/1';
const missedTarget = { kind: 'target', metric: 'startupMedianMs', measured: 801, limit: 800 };

test('plans nothing when the comparison has no failures', () => {
  assert.deepEqual(issueCommands({ comparison: { failures: [] }, runUrl }), []);
});

test('opens a labelled issue that lists the missed target and links the run when no issue is open', () => {
  const commands = issueCommands({ comparison: { failures: [missedTarget] }, runUrl });

  assert.deepEqual(commands.map(({ args }) => args.slice(0, 3)), [
    ['label', 'create', 'benchmark-regression'],
    ['issue', 'create', '--title'],
  ]);
  const create = commands[1];
  assert.ok(create.args.includes('benchmark-regression'));
  assert.match(create.input, /startupMedianMs.*801.*800/);
  assert.ok(create.input.includes(runUrl));
});

test('comments on the open issue instead of opening another when one exists', () => {
  const commands = issueCommands({ comparison: { failures: [missedTarget] }, runUrl, existingIssue: 42 });

  assert.equal(commands.length, 1);
  assert.deepEqual(commands[0].args, ['issue', 'comment', '42', '--body-file', '-']);
  assert.match(commands[0].input, /startupMedianMs.*801.*800/);
});

test('describes a regression against the baseline and too few iterations', () => {
  const comparison = {
    failures: [
      { kind: 'regression', metric: 'frameDurationP99Ms', measured: 9, baseline: 8 },
      { kind: 'iterations', benchmark: 'frames', measured: 4, minimum: 5 },
    ],
  };

  const { input } = issueCommands({ comparison, runUrl, existingIssue: 7 })[0];

  assert.match(input, /frameDurationP99Ms.*9.*baseline 8.*more than 10% worse/);
  assert.match(input, /frames.*4 iterations.*at least 5/);
});

test('reads an open issue number and treats empty or null output as no open issue', () => {
  assert.equal(parseOpenIssueNumber('42\n'), 42);
  assert.equal(parseOpenIssueNumber(''), undefined);
  assert.equal(parseOpenIssueNumber('\n'), undefined);
  assert.equal(parseOpenIssueNumber('null\n'), undefined);
});
test('rejects output that is not an issue number instead of commenting on NaN', () => {
  for (const garbage of ['NaN', 'abc', '0', '-3', '4.5', '12 13']) {
    assert.throws(() => parseOpenIssueNumber(garbage), /Unexpected output from gh issue list/, garbage);
  }
});
test('looks up the open issue through the gh runner and never comments on NaN', () => {
  const asked = [];
  const runGh = (output) => (args) => {
    asked.push(args);
    return output;
  };

  assert.equal(findOpenIssue(runGh('null\n')), undefined);
  assert.equal(findOpenIssue(runGh('')), undefined);
  assert.equal(findOpenIssue(runGh('17\n')), 17);
  assert.throws(() => findOpenIssue(runGh('garbage')), /Unexpected output/);
  assert.ok(asked[0].includes('.[0].number // empty'));
});
test('raises the same issue with a clear message when the benchmark run failed and produced no result', () => {
  const commands = issueCommands({ comparison: { failures: [{ kind: 'run-failed' }] }, runUrl });

  assert.deepEqual(commands.map(({ args }) => args.slice(0, 2)), [['label', 'create'], ['issue', 'create']]);
  assert.match(commands[1].input, /benchmark run failed/i);
  assert.match(commands[1].input, /no result was produced/i);
  assert.ok(commands[1].input.includes(runUrl));
});
test('describes unusable measurements and baselines', () => {
  const comparison = {
    failures: [
      { kind: 'invalid-measurement', metric: 'startupMedianMs', measured: NaN },
      { kind: 'baseline-unusable', metric: 'frameDurationP99Ms', baseline: 0 },
    ],
  };

  const { input } = issueCommands({ comparison, runUrl, existingIssue: 7 })[0];

  assert.match(input, /startupMedianMs.*no usable measurement.*NaN/);
  assert.match(input, /baseline for frameDurationP99Ms is unusable \(0\)/);
  assert.ok(
    input.includes('node ci/compare-benchmarks.mjs --results <json> --baseline benchmark/baseline.json --write-baseline'),
  );
});
test('alerts on the comparison after a successful run, on a failed run, and never on a cancelled or skipped one', () => {
  const comparison = { failures: [missedTarget] };

  assert.deepEqual(comparisonFor({ jobResult: 'success', comparison }), comparison);
  assert.deepEqual(comparisonFor({ jobResult: 'failure', comparison: undefined }), { failures: [{ kind: 'run-failed' }] });
  assert.deepEqual(comparisonFor({ jobResult: 'cancelled', comparison }), { failures: [] });
  assert.deepEqual(comparisonFor({ jobResult: 'skipped', comparison }), { failures: [] });
});

test('refuses a successful run that has no comparison to read', () => {
  assert.throws(() => comparisonFor({ jobResult: 'success', comparison: undefined }), /no comparison/i);
});
const workspaces = [];
afterEach(() => workspaces.splice(0).forEach((directory) => rmSync(directory, { recursive: true, force: true })));

const dryRun = (comparison, ...extraArguments) => {
  const directory = mkdtempSync(join(tmpdir(), 'report-benchmark-issue-'));
  workspaces.push(directory);
  writeFileSync(join(directory, 'comparison.json'), JSON.stringify(comparison));
  return spawnSync(
    process.execPath,
    [script, '--comparison', join(directory, 'comparison.json'), '--run-url', runUrl, '--dry-run', ...extraArguments],
    { env: { PATH: '' }, encoding: 'utf8' },
  );
};

test('dry run prints the gh commands and the issue body without calling gh', () => {
  const run = dryRun({ failures: [missedTarget] });

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.stdout, /gh issue list --label benchmark-regression/);
  assert.match(run.stdout, /gh issue create --title/);
  assert.match(run.stdout, /startupMedianMs.*801.*800/);
});

test('dry run prints the comment command when told an issue is already open', () => {
  const run = dryRun({ failures: [missedTarget] }, '--existing-issue', '42');

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.stdout, /gh issue comment 42/);
  assert.doesNotMatch(run.stdout, /gh issue create/);
});

test('dry run reports that nothing needs raising when every target is met', () => {
  const run = dryRun({ failures: [] });

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.stdout, /No benchmark alert to raise/);
  assert.doesNotMatch(run.stdout, /gh issue/);
});
const runScript = (...scriptArguments) =>
  spawnSync(process.execPath, [script, '--run-url', runUrl, '--dry-run', ...scriptArguments], {
    env: { PATH: '' },
    encoding: 'utf8',
  });

test('exits with a clear error when the comparison path is empty, as when the artifact is missing', () => {
  const run = runScript('--comparison', '');

  assert.equal(run.status, 1);
  assert.match(run.stderr, /--comparison/);
});
test('a failed benchmark job prints the issue commands even though it left no comparison', () => {
  const run = runScript('--job-result', 'failure');

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.stdout, /gh issue create --title/);
  assert.match(run.stdout, /no result was produced/);
});

test('a cancelled benchmark job raises no alert', () => {
  const run = runScript('--job-result', 'cancelled');

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.stdout, /No benchmark alert to raise/);
  assert.doesNotMatch(run.stdout, /gh issue/);
});