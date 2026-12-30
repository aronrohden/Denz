import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { test } from 'node:test';

const root = new URL('../../', import.meta.url);
const read = (path) => readFileSync(new URL(path, root), 'utf8').replaceAll('\r\n', '\n');
const workflow = (name) => read(`.github/workflows/${name}`);

// The lines indented under a header: a top-level key, a job or a Gradle block.
function block(source, header) {
  const lines = source.split('\n');
  const start = lines.indexOf(header);
  assert.notEqual(start, -1, `No "${header.trim()}" block`);
  const indent = header.search(/\S/);
  const end = lines.findIndex((line, index) => index > start && line.trim() !== '' && line.search(/\S/) <= indent);
  return lines.slice(start + 1, end === -1 ? undefined : end).join('\n');
}

const job = (source, name) => block(source, `  ${name}:`);
const triggers = (source) => [...block(source, 'on:').matchAll(/^ {2}(\w+):/gm)].map(([, trigger]) => trigger);

const measures = /:benchmark:|benchmark\w*AndroidTest|generate\w*BaselineProfile|performanceGate/i;

test('no workflow but android-performance benchmarks, generates a profile or runs the gate tests', () => {
  const others = readdirSync(new URL('.github/workflows/', root)).filter((name) => name !== 'android-performance.yml');

  assert.ok(others.includes('android.yml'));
  assert.deepEqual(others.filter((name) => measures.test(workflow(name))), []);
});

test('the performance checks start only by hand', () => {
  assert.deepEqual(triggers(workflow('android-performance.yml')), ['workflow_dispatch']);
});

test('the performance checks run the timing tests, the profile generation and the benchmarks with a summary', () => {
  const source = workflow('android-performance.yml');

  assert.match(job(source, 'timing'), /gradlew :app:testDebugUnitTest -PperformanceGate /);
  const benchmarks = job(source, 'benchmarks');
  assert.match(benchmarks, /gradlew :app:generateBaselineProfile :benchmark:connectedBenchmarkReleaseAndroidTest /);
  assert.match(benchmarks, /compare-benchmarks\.mjs .*--baseline benchmark\/baseline\.json .*--summary "\$GITHUB_STEP_SUMMARY"/);
  assert.match(benchmarks, /kind === 'invalid-measurement'.*process\.exit\(1\)/);
});

test('the nightly run tries more histories in the sync property tests on a schedule', () => {
  const source = workflow('android-nightly.yml');

  assert.match(block(source, 'on:'), /^ {2}schedule:\n {4}- cron: /m);
  const properties = job(source, 'sync-properties');
  assert.match(properties, /DENZ_PROPERTY_HISTORIES: "20000"/);
  assert.match(properties, /gradlew :app:testDebugUnitTest --tests '\*SyncPropertyTest'/);
});

test('failed sync property tests raise or update an alert', () => {
  const alert = job(workflow('android-nightly.yml'), 'report-sync-alert');

  assert.match(alert, /needs: sync-properties\n/);
  assert.match(alert, /if: \$\{\{ always\(\) && needs\.sync-properties\.result == 'failure' \}\}/);
  assert.match(alert, /issues: write/);
  assert.match(alert, /gh issue comment /);
  assert.match(alert, /gh issue create /);
});

test('the timing tests and the profile coverage test run only with the performanceGate property', () => {
  const build = read('android/app/build.gradle.kts');

  // Whole lines, so a commented-out line or an inverted condition does not match.
  assert.match(build, /^val performanceGate = providers\.gradleProperty\("performanceGate"\)\.isPresent$/m);
  assert.match(build, /^ *listOf\("\*TimingTest", "\*\.BaselineProfileCoverageTest"\)\.forEach \{$/m);
  assert.match(build, /^ *if \(performanceGate\) includeTestsMatching\(it\) else excludeTestsMatching\(it\)$/m);
});

test('a release build ships the committed startup profile', () => {
  for (const name of ['baseline-prof.txt', 'startup-prof.txt']) {
    assert.match(read(`android/app/src/main/generated/baselineProfiles/${name}`), /\S/, `${name} is empty`);
  }
  const profile = block(read('android/app/build.gradle.kts'), 'baselineProfile {');
  assert.match(profile, /saveInSrc = true/);
  assert.match(profile, /mergeIntoMain = true/);
  assert.match(profile, /automaticGenerationDuringBuild = false/);
});

test('pull requests still check Compose stability', () => {
  const android = workflow('android.yml');

  assert.ok(triggers(android).includes('pull_request'));
  assert.match(job(android, 'android-quick'), /gradlew quickCheck /);
  assert.match(block(read('android/build.gradle.kts'), 'tasks.register("quickCheck") {'), /":app:composeStabilityCheck",/);
});

test('pull requests still build the optimised release', () => {
  const assemble = job(workflow('android.yml'), 'android-assemble');

  assert.match(assemble, /if: needs\.changes\.outputs\.skip_android != 'true'\n/);
  assert.match(assemble, /gradlew assembleDebug assembleRelease /);
  const release = block(read('android/app/build.gradle.kts'), '        release {');
  assert.match(release, /isMinifyEnabled = true/);
  assert.match(release, /isShrinkResources = true/);
});

test('pull requests still run the journeys with StrictMode', () => {
  const android = workflow('android.yml');

  assert.match(job(android, 'android-device-build'), /gradlew assembleE2e /);
  assert.match(job(android, 'android-device-flows'), /maestro test /);
  assert.match(job(android, 'android-device'), /needs: \[[^\]]*android-device-flows\]/);
  assert.match(
    read('android/app/build.gradle.kts'),
    /if \(variant\.buildType == "e2e"\) variant\.sources\.kotlin\?\.addStaticSourceDirectory\("src\/debug\/kotlin"\)/,
  );
});
