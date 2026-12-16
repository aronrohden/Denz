import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';

const LABEL = 'benchmark-regression';

export function issueCommands({ comparison, runUrl, existingIssue }) {
  if (comparison.failures.length === 0) return [];
  const input = issueBody(comparison.failures, runUrl);
  if (existingIssue !== undefined) return [{ args: ['issue', 'comment', String(existingIssue), '--body-file', '-'], input }];
  return [
    {
      args: ['label', 'create', LABEL, '--description', 'Nightly benchmark target missed or regression', '--force'],
    },
    {
      args: ['issue', 'create', '--title', 'Nightly benchmark regression', '--label', LABEL, '--body-file', '-'],
      input,
    },
  ];
}

function issueBody(failures, runUrl) {
  return [`Nightly benchmark run: ${runUrl}`, '', ...failures.map(describe)].join('\n');
}

function describe(failure) {
  switch (failure.kind) {
    case 'target':
      return `- \`${failure.metric}\` measured ${failure.measured}, target at most ${failure.limit}`;
    case 'regression':
      return `- \`${failure.metric}\` measured ${failure.measured}, baseline ${failure.baseline} (more than 10% worse)`;
    case 'iterations':
      return `- ${failure.benchmark} benchmark ran ${failure.measured} iterations, at least ${failure.minimum} required`;
    case 'run-failed':
      return '- The benchmark run failed and no result was produced; see the run log for the cause';
    case 'invalid-measurement':
      return `- ${failure.metric} has no usable measurement (${failure.measured})`;
    case 'baseline-unusable':
      return `- The baseline for ${failure.metric} is unusable (${failure.baseline}); record a new one with \`node ci/compare-benchmarks.mjs --results <json> --baseline benchmark/baseline.json --write-baseline\``;
    default:
      throw new Error(`Unknown failure kind: ${failure.kind}`);
  }
}

const findOpenIssueArgs = ['issue', 'list', '--label', LABEL, '--state', 'open', '--json', 'number', '--jq', '.[0].number // empty'];

export function comparisonFor({ jobResult, comparison }) {
  if (jobResult === 'failure') return { failures: [{ kind: 'run-failed' }] };
  if (jobResult !== 'success') return { failures: [] };
  if (comparison === undefined) throw new Error('The benchmark job succeeded but left no comparison to read');
  return comparison;
}

export function findOpenIssue(runGh) {
  return parseOpenIssueNumber(runGh(findOpenIssueArgs));
}

export function parseOpenIssueNumber(output) {
  const text = output.trim();
  if (text === '' || text === 'null') return undefined;
  if (!/^[1-9]\d*$/.test(text)) throw new Error(`Unexpected output from gh issue list: ${JSON.stringify(output)}`);
  return Number(text);
}

function show({ args, input }) {
  const quoted = args.map((argument) => (/^[\w./:=-]+$/.test(argument) ? argument : JSON.stringify(argument)));
  return [`gh ${quoted.join(' ')}`, ...(input === undefined ? [] : ['--- body ---', input, '--- end body ---'])].join('\n');
}

function readComparison(path) {
  if (!path || !existsSync(path)) {
    console.error(`--comparison must name an existing comparison file, got ${JSON.stringify(path)}`);
    process.exit(1);
  }
  return JSON.parse(readFileSync(path, 'utf8'));
}

function run() {
  const { values } = parseArgs({
    options: {
      comparison: { type: 'string' },
      'job-result': { type: 'string' },
      'run-url': { type: 'string' },
      'existing-issue': { type: 'string' },
      'dry-run': { type: 'boolean' },
    },
  });
  const jobResult = values['job-result'] ?? 'success';
  const comparison = jobResult === 'success' ? readComparison(values.comparison) : undefined;
  const dryRun = values['dry-run'] === true;
  const existingIssue = dryRun
    ? parseOpenIssueNumber(values['existing-issue'] ?? '')
    : findOpenIssue((args) => execFileSync('gh', args, { encoding: 'utf8' }));
  const commands = issueCommands({ comparison: comparisonFor({ jobResult, comparison }), runUrl: values['run-url'], existingIssue });

  if (commands.length === 0) {
    console.log('No benchmark alert to raise');
    return;
  }
  if (dryRun) {
    console.log([show({ args: findOpenIssueArgs }), ...commands.map(show)].join('\n'));
    return;
  }
  for (const { args, input } of commands) execFileSync('gh', args, { input, stdio: ['pipe', 'inherit', 'inherit'] });
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) run();