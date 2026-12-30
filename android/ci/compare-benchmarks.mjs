import { appendFileSync, existsSync, readFileSync, writeFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';

const TARGETS = {
  startupMedianMs: 500,
  frameOverrunP95Ms: 0,
  frameDurationP99Ms: 50,
  largeProgramFrameOverrunP95Ms: 0,
  largeProgramFrameDurationP99Ms: 50,
  calendarFrameOverrunP95Ms: 0,
  calendarFrameDurationP99Ms: 50,
  calendarFirstContentMedianMs: 300,
};
const MINIMUM_ITERATIONS = {
  startup: 10,
  freshStartup: 10,
  frames: 5,
  largeProgramFrames: 5,
  calendarFrames: 5,
  calendarFirstContent: 10,
};
const REGRESSION_THRESHOLD = 0.1;
// Frame overrun can be negative or near zero, so a relative rule does not apply; the deadline target alone gates it.
const REGRESSION_METRICS = ['startupMedianMs', 'frameDurationP99Ms'];
// Compared only once the baseline holds a value for them. The cold start of a fresh install has no target.
const BASELINE_OPTIONAL_METRICS = [
  'freshStartupMedianMs',
  'largeProgramFrameDurationP99Ms',
  'calendarFrameDurationP99Ms',
  'calendarFirstContentMedianMs',
];

// Absolute targets apply to a reference-device run (--targets). The CI emulator only monitors the trend against the baseline.
export function compareBenchmarks(benchmarkData, baseline, { checkTargets = false } = {}) {
  const measured = measurementsFrom(benchmarkData);
  const tooFewIterations = Object.entries(MINIMUM_ITERATIONS)
    .filter(([benchmark, minimum]) => !(Number.isInteger(measured.iterations[benchmark]) && measured.iterations[benchmark] >= minimum))
    .map(([benchmark, minimum]) => ({
      kind: 'iterations',
      benchmark,
      measured: measured.iterations[benchmark],
      minimum,
    }));
  const invalidMeasurements = [...Object.keys(TARGETS), 'freshStartupMedianMs']
    .filter((metric) => !Number.isFinite(measured[metric]))
    .map((metric) => ({ kind: 'invalid-measurement', metric, measured: measured[metric] }));
  const usable = (metric) => Number.isFinite(measured[metric]);
  const missedTargets = Object.entries(TARGETS)
    .filter(([metric, limit]) => checkTargets && usable(metric) && measured[metric] > limit)
    .map(([metric, limit]) => ({ kind: 'target', metric, measured: measured[metric], limit }));
  const usableBaseline = (metric) => Number.isFinite(baseline?.[metric]) && baseline[metric] !== 0;
  const unusableBaselines = REGRESSION_METRICS
    .filter((metric) => baseline !== undefined && !usableBaseline(metric))
    .map((metric) => ({ kind: 'baseline-unusable', metric, baseline: baseline[metric] }));
  const regressions = [...REGRESSION_METRICS, ...BASELINE_OPTIONAL_METRICS]
    .filter((metric) => baseline !== undefined && usable(metric) && usableBaseline(metric))
    .filter((metric) => measured[metric] - baseline[metric] > REGRESSION_THRESHOLD * Math.abs(baseline[metric]))
    .map((metric) => ({ kind: 'regression', metric, measured: measured[metric], baseline: baseline[metric] }));
  return {
    measured,
    failures: [...invalidMeasurements, ...tooFewIterations, ...missedTargets, ...unusableBaselines, ...regressions],
    baselineMissing: baseline === undefined,
  };
}

function measurementsFrom({ benchmarks }) {
  const startup = benchmarkNamed(benchmarks, 'StartupBenchmark');
  const freshStartup = benchmarkNamed(benchmarks, 'FreshInstallStartupBenchmark');
  const frames = benchmarkNamed(benchmarks, 'FrameTimingBenchmark');
  const largeProgramFrames = benchmarkNamed(benchmarks, 'LargeProgramFrameTimingBenchmark');
  const calendarFrames = benchmarkNamed(benchmarks, 'CalendarFrameTimingBenchmark');
  const calendarFirstContent = benchmarkNamed(benchmarks, 'CalendarFirstContentBenchmark');
  return {
    startupMedianMs: startup.metrics?.timeToInitialDisplayMs?.median,
    frameOverrunP95Ms: frames.sampledMetrics?.frameOverrunMs?.P95,
    frameDurationP99Ms: frames.sampledMetrics?.frameDurationCpuMs?.P99,
    freshStartupMedianMs: freshStartup.metrics?.timeToInitialDisplayMs?.median,
    largeProgramFrameOverrunP95Ms: largeProgramFrames.sampledMetrics?.frameOverrunMs?.P95,
    largeProgramFrameDurationP99Ms: largeProgramFrames.sampledMetrics?.frameDurationCpuMs?.P99,
    calendarFrameOverrunP95Ms: calendarFrames.sampledMetrics?.frameOverrunMs?.P95,
    calendarFrameDurationP99Ms: calendarFrames.sampledMetrics?.frameDurationCpuMs?.P99,
    calendarFirstContentMedianMs: calendarFirstContent.metrics?.calendarFirstContentFirstMs?.median,
    iterations: {
      startup: startup.repeatIterations,
      freshStartup: freshStartup.repeatIterations,
      frames: frames.repeatIterations,
      largeProgramFrames: largeProgramFrames.repeatIterations,
      calendarFrames: calendarFrames.repeatIterations,
      calendarFirstContent: calendarFirstContent.repeatIterations,
    },
  };
}

function benchmarkNamed(benchmarks, className) {
  const benchmark = benchmarks.find((candidate) => candidate.className.endsWith(`.${className}`));
  if (benchmark === undefined) throw new Error(`No ${className} result found`);
  return benchmark;
}

export function summaryOf({ measured, failures, baselineMissing }, baseline, { checkTargets = false } = {}) {
  const { iterations, ...metrics } = measured;
  return [
    `### Benchmark measurements (${checkTargets ? 'reference device, checked against the targets' : 'CI emulator, trend only'})`,
    '| Metric | Measured | Baseline |',
    '|---|---|---|',
    ...Object.entries(metrics).map(([metric, value]) => `| ${metric} | ${rounded(value)} | ${rounded(baseline?.[metric])} |`),
    '',
    ...(baselineMissing ? ['There is no baseline to compare with.', ''] : []),
    failures.length === 0 ? 'No differences from the baseline and no invalid results.' : 'Differences from the baseline and invalid results:',
    ...failures.map((failure) => `- ${describe(failure)}`),
    '',
  ].join('\n');
}

const rounded = (value) => (Number.isFinite(value) ? value.toFixed(1) : 'n/a');

function describe(failure) {
  switch (failure.kind) {
    case 'target':
      return `\`${failure.metric}\` measured ${rounded(failure.measured)}, target at most ${failure.limit}`;
    case 'regression':
      return `\`${failure.metric}\` measured ${rounded(failure.measured)}, baseline ${rounded(failure.baseline)} (more than 10% worse)`;
    case 'iterations':
      return `${failure.benchmark} benchmark ran ${failure.measured} iterations, at least ${failure.minimum} required`;
    case 'invalid-measurement':
      return `\`${failure.metric}\` has no usable measurement (${failure.measured})`;
    case 'baseline-unusable':
      return `the baseline for \`${failure.metric}\` is unusable (${failure.baseline}); record a new one with \`--write-baseline\``;
    default:
      throw new Error(`Unknown failure kind: ${failure.kind}`);
  }
}

function fail(message) {
  console.error(message);
  process.exit(1);
}

function run() {
  const { values } = parseArgs({
    options: {
      results: { type: 'string', multiple: true },
      baseline: { type: 'string' },
      output: { type: 'string' },
      summary: { type: 'string' },
      'write-baseline': { type: 'boolean' },
      targets: { type: 'boolean' },
    },
  });
  if (!values.results?.length) fail('Pass at least one benchmark results file with --results');
  const benchmarks = values.results.flatMap((path) => {
    const { benchmarks: found } = JSON.parse(readFileSync(path, 'utf8'));
    if (!Array.isArray(found)) fail(`Results file ${path} has no benchmarks list`);
    return found;
  });
  const baseline = values.baseline && existsSync(values.baseline) ? JSON.parse(readFileSync(values.baseline, 'utf8')) : undefined;
  const comparison = compareBenchmarks({ benchmarks }, values['write-baseline'] ? undefined : baseline, { checkTargets: values.targets === true });

  if (values['write-baseline']) {
    const { iterations, ...measured } = comparison.measured;
    writeFileSync(values.baseline, `${JSON.stringify(measured, null, 2)}\n`);
  }
  if (values.output) writeFileSync(values.output, `${JSON.stringify(comparison, null, 2)}\n`);
  if (values.summary) appendFileSync(values.summary, summaryOf(comparison, baseline, { checkTargets: values.targets === true }));
  console.log(JSON.stringify(comparison, null, 2));
  if (values.targets && comparison.failures.length > 0) process.exitCode = 1;
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) run();