import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { compareBenchmarks } from './compare-benchmarks.mjs';

const script = fileURLToPath(new URL('./compare-benchmarks.mjs', import.meta.url));

const benchmarkData = ({
  startupMedianMs = 300,
  startupIterations = 10,
  frameOverrunP95Ms = -10,
  frameDurationP99Ms = 8,
  frameIterations = 5,
  freshStartupMedianMs = 600,
  freshStartupIterations = 10,
  largeProgramFrameOverrunP95Ms = -5,
  largeProgramFrameDurationP99Ms = 12,
  largeProgramFrameIterations = 5,
  calendarFrameOverrunP95Ms = -6,
  calendarFrameDurationP99Ms = 10,
  calendarFrameIterations = 5,
  calendarFirstContentMedianMs = 150,
  calendarFirstContentIterations = 10,
} = {}) => ({
  benchmarks: [
    {
      name: 'coldStartToFirstHomeFrame',
      className: 'dk.rohden.denz.benchmark.StartupBenchmark',
      repeatIterations: startupIterations,
      metrics: { timeToInitialDisplayMs: { median: startupMedianMs } },
      sampledMetrics: {},
    },
    {
      name: 'coldStartOfAFreshInstallToFirstHomeFrame',
      className: 'dk.rohden.denz.benchmark.FreshInstallStartupBenchmark',
      repeatIterations: freshStartupIterations,
      metrics: { timeToInitialDisplayMs: { median: freshStartupMedianMs } },
      sampledMetrics: {},
    },
    {
      name: 'navigationAndScrolling',
      className: 'dk.rohden.denz.benchmark.FrameTimingBenchmark',
      repeatIterations: frameIterations,
      metrics: {},
      sampledMetrics: {
        frameOverrunMs: { P95: frameOverrunP95Ms },
        frameDurationCpuMs: { P99: frameDurationP99Ms },
      },
    },
    {
      name: 'openScrollAndDragALargeProgram',
      className: 'dk.rohden.denz.benchmark.LargeProgramFrameTimingBenchmark',
      repeatIterations: largeProgramFrameIterations,
      metrics: {},
      sampledMetrics: {
        frameOverrunMs: { P95: largeProgramFrameOverrunP95Ms },
        frameDurationCpuMs: { P99: largeProgramFrameDurationP99Ms },
      },
    },
    {
      name: 'swipeMonthsScrollTheListAndPreviewASession',
      className: 'dk.rohden.denz.benchmark.CalendarFrameTimingBenchmark',
      repeatIterations: calendarFrameIterations,
      metrics: {},
      sampledMetrics: {
        frameOverrunMs: { P95: calendarFrameOverrunP95Ms },
        frameDurationCpuMs: { P99: calendarFrameDurationP99Ms },
      },
    },
    {
      name: 'openTheCalendarForTheFirstTimeAfterAStart',
      className: 'dk.rohden.denz.benchmark.CalendarFirstContentBenchmark',
      repeatIterations: calendarFirstContentIterations,
      metrics: { calendarFirstContentFirstMs: { median: calendarFirstContentMedianMs } },
      sampledMetrics: {},
    },
  ],
});

const baseline = {
  startupMedianMs: 300,
  frameOverrunP95Ms: -10,
  frameDurationP99Ms: 8,
  freshStartupMedianMs: 600,
  largeProgramFrameOverrunP95Ms: -5,
  largeProgramFrameDurationP99Ms: 12,
  calendarFrameOverrunP95Ms: -6,
  calendarFrameDurationP99Ms: 10,
  calendarFirstContentMedianMs: 150,
};
const targets = { checkTargets: true };

test('does not check absolute targets by default, so the CI emulator only monitors the trend', () => {
  const slow = { startupMedianMs: 2100, frameOverrunP95Ms: 300, frameDurationP99Ms: 250 };

  const { failures } = compareBenchmarks(benchmarkData(slow), slow);

  assert.deepEqual(failures, []);
});

test('reports no failures when every target is met and nothing regressed against the baseline', () => {
  const { failures } = compareBenchmarks(benchmarkData(), baseline);

  assert.deepEqual(failures, []);
});

test('fails the startup target when the cold start median is above 500 ms', () => {
  const { failures } = compareBenchmarks(benchmarkData({ startupMedianMs: 501 }), { ...baseline, startupMedianMs: 501 }, targets);

  assert.deepEqual(failures, [
    { kind: 'target', metric: 'startupMedianMs', measured: 501, limit: 500 },
  ]);
});

test('fails the frame deadline target when more than 5% of frames overrun it', () => {
  const { failures } = compareBenchmarks(benchmarkData({ frameOverrunP95Ms: 0.5 }), { ...baseline, frameOverrunP95Ms: 0.5 }, targets);

  assert.deepEqual(failures, [
    { kind: 'target', metric: 'frameOverrunP95Ms', measured: 0.5, limit: 0 },
  ]);
});

test('fails the frame duration target when the 99th-percentile frame takes more than 50 ms', () => {
  const { failures } = compareBenchmarks(benchmarkData({ frameDurationP99Ms: 50.1 }), { ...baseline, frameDurationP99Ms: 50.1 }, targets);

  assert.deepEqual(failures, [
    { kind: 'target', metric: 'frameDurationP99Ms', measured: 50.1, limit: 50 },
  ]);
});

test('reports a regression when a result is more than 10% worse than the baseline', () => {
  const { failures } = compareBenchmarks(benchmarkData({ startupMedianMs: 331 }), baseline);

  assert.deepEqual(failures, [
    { kind: 'regression', metric: 'startupMedianMs', measured: 331, baseline: 300 },
  ]);
});

test('does not report a regression when a result is exactly 10% worse than the baseline', () => {
  const { failures } = compareBenchmarks(benchmarkData({ startupMedianMs: 330 }), baseline);

  assert.deepEqual(failures, []);
});

test('reports a frame timing regression when the 99th-percentile frame is more than 10% slower than the baseline', () => {
  const { failures } = compareBenchmarks(benchmarkData({ frameDurationP99Ms: 9 }), baseline);

  assert.deepEqual(failures, [
    { kind: 'regression', metric: 'frameDurationP99Ms', measured: 9, baseline: 8 },
  ]);
});

test('still checks the targets and flags the missing baseline when there is no baseline yet', () => {
  const result = compareBenchmarks(benchmarkData({ startupMedianMs: 501 }), undefined, targets);

  assert.equal(result.baselineMissing, true);
  assert.deepEqual(result.failures, [
    { kind: 'target', metric: 'startupMedianMs', measured: 501, limit: 500 },
  ]);
});

test('does not flag a missing baseline when one exists', () => {
  assert.equal(compareBenchmarks(benchmarkData(), baseline).baselineMissing, false);
});

test('fails when the cold start benchmark ran fewer than 10 iterations', () => {
  const { failures } = compareBenchmarks(benchmarkData({ startupIterations: 9 }), baseline);

  assert.deepEqual(failures, [{ kind: 'iterations', benchmark: 'startup', measured: 9, minimum: 10 }]);
});

test('fails when the frame timing benchmark ran fewer than 5 iterations', () => {
  const { failures } = compareBenchmarks(benchmarkData({ frameIterations: 4 }), baseline);

  assert.deepEqual(failures, [{ kind: 'iterations', benchmark: 'frames', measured: 4, minimum: 5 }]);
});

test('throws when the results lack one of the two benchmarks, so a wrong results file cannot pass', () => {
  assert.throws(() => compareBenchmarks({ benchmarks: [] }, baseline), /StartupBenchmark/);
});

test('fails when a measurement is not a finite number instead of passing silently', () => {
  const { failures } = compareBenchmarks(benchmarkData({ startupMedianMs: NaN }), baseline);

  assert.deepEqual(failures, [{ kind: 'invalid-measurement', metric: 'startupMedianMs', measured: NaN }]);
});
test('fails with a clear failure when a metric is missing from the results instead of a TypeError', () => {
  const data = benchmarkData();
  delete data.benchmarks[2].sampledMetrics.frameOverrunMs;
  delete data.benchmarks[0].metrics;

  const { failures } = compareBenchmarks(data, baseline);

  assert.deepEqual(failures, [
    { kind: 'invalid-measurement', metric: 'startupMedianMs', measured: undefined },
    { kind: 'invalid-measurement', metric: 'frameOverrunP95Ms', measured: undefined },
  ]);
});
test('fails the iteration check when the iteration count is missing or not a whole number', () => {
  const data = benchmarkData({ frameIterations: 5.5 });
  delete data.benchmarks[0].repeatIterations;

  const { failures } = compareBenchmarks(data, baseline);

  assert.deepEqual(failures, [
    { kind: 'iterations', benchmark: 'startup', measured: undefined, minimum: 10 },
    { kind: 'iterations', benchmark: 'frames', measured: 5.5, minimum: 5 },
  ]);
});
test('reports an unusable baseline instead of a NaN regression when a baseline value is 0 or missing', () => {
  const { failures } = compareBenchmarks(benchmarkData(), { startupMedianMs: 0, frameOverrunP95Ms: -10 });

  assert.deepEqual(failures, [
    { kind: 'baseline-unusable', metric: 'startupMedianMs', baseline: 0 },
    { kind: 'baseline-unusable', metric: 'frameDurationP99Ms', baseline: undefined },
  ]);
});
test('does not report a regression when frame overrun is worse than the baseline but still within the deadline', () => {
  const { failures } = compareBenchmarks(benchmarkData({ frameOverrunP95Ms: -5 }), baseline);

  assert.deepEqual(failures, []);
});

test('fails only the deadline target when frame overrun is above 0 and the baseline was well within it', () => {
  const { failures } = compareBenchmarks(benchmarkData({ frameOverrunP95Ms: 0.5 }), baseline, targets);

  assert.deepEqual(failures, [{ kind: 'target', metric: 'frameOverrunP95Ms', measured: 0.5, limit: 0 }]);
});
test('does not need a frame overrun baseline, because that metric is gated by its target alone', () => {
  const { failures } = compareBenchmarks(benchmarkData(), { startupMedianMs: 300, frameDurationP99Ms: 8 });

  assert.deepEqual(failures, []);
});
test('reports a regression when the fresh install cold start is more than 10% slower than its baseline', () => {
  const { failures } = compareBenchmarks(benchmarkData({ freshStartupMedianMs: 661 }), baseline);

  assert.deepEqual(failures, [
    { kind: 'regression', metric: 'freshStartupMedianMs', measured: 661, baseline: 600 },
  ]);
});

test('does not fail while the baseline holds no fresh install cold start yet', () => {
  const { freshStartupMedianMs, ...older } = baseline;

  const { failures } = compareBenchmarks(benchmarkData({ freshStartupMedianMs: 5000 }), older, targets);

  assert.deepEqual(failures, []);
});

test('fails when the fresh install cold start measured nothing or ran too few iterations', () => {
  const data = benchmarkData({ freshStartupIterations: 9 });
  delete data.benchmarks[1].metrics;

  const { failures } = compareBenchmarks(data, baseline);

  assert.deepEqual(failures, [
    { kind: 'invalid-measurement', metric: 'freshStartupMedianMs', measured: undefined },
    { kind: 'iterations', benchmark: 'freshStartup', measured: 9, minimum: 10 },
  ]);
});

const workspaces = [];
afterEach(() => workspaces.splice(0).forEach((directory) => rmSync(directory, { recursive: true, force: true })));

const workspace = () => {
  const directory = mkdtempSync(join(tmpdir(), 'compare-benchmarks-'));
  workspaces.push(directory);
  return directory;
};

const writeJson = (path, value) => writeFileSync(path, JSON.stringify(value));

test('writes the comparison to the output file and exits with 1 when a target is missed with --targets', () => {
  const directory = workspace();
  writeJson(join(directory, 'results.json'), benchmarkData({ startupMedianMs: 501 }));
  writeJson(join(directory, 'baseline.json'), { ...baseline, startupMedianMs: 501 });

  const run = spawnSync(process.execPath, [
    script,
    '--results', join(directory, 'results.json'),
    '--baseline', join(directory, 'baseline.json'),
    '--output', join(directory, 'comparison.json'),
    '--targets',
  ]);

  assert.equal(run.status, 1, run.stderr.toString());
  const comparison = JSON.parse(readFileSync(join(directory, 'comparison.json'), 'utf8'));
  assert.deepEqual(comparison.failures, [
    { kind: 'target', metric: 'startupMedianMs', measured: 501, limit: 500 },
  ]);
  assert.equal(comparison.baselineMissing, false);
});

test('treats a baseline path that does not exist as a missing baseline', () => {
  const directory = workspace();
  writeJson(join(directory, 'results.json'), benchmarkData());

  const run = spawnSync(process.execPath, [
    script,
    '--results', join(directory, 'results.json'),
    '--baseline', join(directory, 'absent.json'),
    '--output', join(directory, 'comparison.json'),
  ]);

  assert.equal(run.status, 0, run.stderr.toString());
  assert.equal(JSON.parse(readFileSync(join(directory, 'comparison.json'), 'utf8')).baselineMissing, true);
});

test('records the measured medians and percentiles as the baseline when asked to', () => {
  const directory = workspace();
  writeJson(join(directory, 'results.json'), benchmarkData());

  const run = spawnSync(process.execPath, [
    script,
    '--results', join(directory, 'results.json'),
    '--baseline', join(directory, 'baseline.json'),
    '--write-baseline',
  ]);

  assert.equal(run.status, 0, run.stderr.toString());
  assert.deepEqual(JSON.parse(readFileSync(join(directory, 'baseline.json'), 'utf8')), baseline);
});
test('exits with a clear error when no results file is given', () => {
  const directory = workspace();

  const run = spawnSync(process.execPath, [script, '--baseline', join(directory, 'baseline.json')]);

  assert.equal(run.status, 1);
  assert.match(run.stderr.toString(), /--results/);
});

test('exits with a clear error when a results file holds no benchmarks list', () => {
  const directory = workspace();
  writeJson(join(directory, 'results.json'), {});

  const run = spawnSync(process.execPath, [
    script,
    '--results', join(directory, 'results.json'),
    '--baseline', join(directory, 'baseline.json'),
  ]);

  assert.equal(run.status, 1);
  assert.match(run.stderr.toString(), /results\.json.*no benchmarks/);
});
test('gates the large program frames by the same targets and baseline rule as the navigation frames', () => {
  const slow = { largeProgramFrameOverrunP95Ms: 0.5, largeProgramFrameDurationP99Ms: 50.1 };
  const { failures } = compareBenchmarks(benchmarkData(slow), baseline, targets);
  assert.deepEqual(failures, [
    { kind: 'target', metric: 'largeProgramFrameOverrunP95Ms', measured: 0.5, limit: 0 },
    { kind: 'target', metric: 'largeProgramFrameDurationP99Ms', measured: 50.1, limit: 50 },
    { kind: 'regression', metric: 'largeProgramFrameDurationP99Ms', measured: 50.1, baseline: 12 },
  ]);
});

test('does not fail while the baseline holds no large program frames yet', () => {
  const { largeProgramFrameDurationP99Ms, ...older } = baseline;
  const { failures } = compareBenchmarks(benchmarkData({ largeProgramFrameDurationP99Ms: 40 }), older, targets);
  assert.deepEqual(failures, []);
});

test('fails when the large program frame benchmark ran fewer than 5 iterations', () => {
  const { failures } = compareBenchmarks(benchmarkData({ largeProgramFrameIterations: 4 }), baseline);
  assert.deepEqual(failures, [{ kind: 'iterations', benchmark: 'largeProgramFrames', measured: 4, minimum: 5 }]);
});

test('gates the calendar by its frame and first content targets and the baseline rule', () => {
  const slow = { calendarFrameOverrunP95Ms: 0.5, calendarFrameDurationP99Ms: 50.1, calendarFirstContentMedianMs: 301 };
  const { failures } = compareBenchmarks(benchmarkData(slow), baseline, targets);
  assert.deepEqual(failures, [
    { kind: 'target', metric: 'calendarFrameOverrunP95Ms', measured: 0.5, limit: 0 },
    { kind: 'target', metric: 'calendarFrameDurationP99Ms', measured: 50.1, limit: 50 },
    { kind: 'target', metric: 'calendarFirstContentMedianMs', measured: 301, limit: 300 },
    { kind: 'regression', metric: 'calendarFrameDurationP99Ms', measured: 50.1, baseline: 10 },
    { kind: 'regression', metric: 'calendarFirstContentMedianMs', measured: 301, baseline: 150 },
  ]);
});

test('does not fail while the baseline holds no calendar results yet', () => {
  const { calendarFrameDurationP99Ms, calendarFirstContentMedianMs, ...older } = baseline;
  const { failures } = compareBenchmarks(benchmarkData({ calendarFrameDurationP99Ms: 40, calendarFirstContentMedianMs: 290 }), older, targets);
  assert.deepEqual(failures, []);
});

test('fails when a calendar benchmark ran too few iterations', () => {
  const { failures } = compareBenchmarks(benchmarkData({ calendarFrameIterations: 4, calendarFirstContentIterations: 9 }), baseline);
  assert.deepEqual(failures, [
    { kind: 'iterations', benchmark: 'calendarFrames', measured: 4, minimum: 5 },
    { kind: 'iterations', benchmark: 'calendarFirstContent', measured: 9, minimum: 10 },
  ]);
});

const runWith = (data, ...options) => {
  const directory = workspace();
  writeJson(join(directory, 'results.json'), data);
  writeJson(join(directory, 'baseline.json'), baseline);
  const run = spawnSync(process.execPath, [script, '--results', 'results.json', ...options], { cwd: directory });
  const summary = () => readFileSync(join(directory, 'summary.md'), 'utf8');
  return { status: run.status, stdout: run.stdout.toString(), stderr: run.stderr.toString(), summary };
};
const trend = ['--baseline', 'baseline.json', '--summary', 'summary.md'];

test('passes a reference device result of exactly 500 ms without a baseline', () => {
  const run = runWith(benchmarkData({ startupMedianMs: 500 }), '--targets');

  assert.equal(run.status, 0, run.stderr);
  assert.deepEqual(JSON.parse(run.stdout).failures, []);
});

test('fails a reference device result of 501 ms without a baseline and names the measure, result and target', () => {
  const run = runWith(benchmarkData({ startupMedianMs: 501 }), '--targets');

  assert.equal(run.status, 1, run.stderr);
  assert.deepEqual(JSON.parse(run.stdout).failures, [{ kind: 'target', metric: 'startupMedianMs', measured: 501, limit: 500 }]);
});

test('fails the reference device check when a measurement is missing', () => {
  const data = benchmarkData();
  delete data.benchmarks[0].metrics;

  const run = runWith(data, '--targets');

  assert.equal(run.status, 1, run.stderr);
  assert.deepEqual(JSON.parse(run.stdout).failures, [{ kind: 'invalid-measurement', metric: 'startupMedianMs' }]);
});

test('names a startup regression with the result and the baseline in the summary of a trend run, which passes', () => {
  const run = runWith(benchmarkData({ startupMedianMs: 501 }), ...trend);

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.summary(), /^- `startupMedianMs` measured 501\.0, baseline 300\.0 \(more than 10% worse\)$/m);
});

test('names a frame timing regression with the result and the baseline in the summary of a trend run, which passes', () => {
  const run = runWith(benchmarkData({ frameDurationP99Ms: 9 }), ...trend);

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.summary(), /^- `frameDurationP99Ms` measured 9\.0, baseline 8\.0 \(more than 10% worse\)$/m);
});

test('heads the summary of a trend run as the CI emulator', () => {
  const run = runWith(benchmarkData(), ...trend);

  assert.match(run.summary(), /^### Benchmark measurements \(CI emulator, trend only\)$/m);
});

test('heads the summary of a --targets run as the reference device, not the CI emulator', () => {
  const run = runWith(benchmarkData(), '--targets', '--summary', 'summary.md');

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.summary(), /^### Benchmark measurements \(reference device, checked against the targets\)$/m);
  assert.doesNotMatch(run.summary(), /CI emulator/);
});

test('tables every measurement in the summary and says so when nothing differs from the baseline', () => {
  const run = runWith(benchmarkData(), ...trend);

  const summary = run.summary();
  assert.equal(summary.match(/^\| \w+Ms \| -?[\d.]+ \| -?[\d.]+ \|$/gm).length, Object.keys(baseline).length);
  assert.match(summary, /No differences from the baseline and no invalid results\./);
});