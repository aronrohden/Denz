import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { testsThatNeverRan } from './assert-every-test-ran.mjs';

const script = fileURLToPath(new URL('./assert-every-test-ran.mjs', import.meta.url));

const report = (...testCases) => `<?xml version='1.0' encoding='UTF-8' ?>
<testsuites>
  <testsuite name="dk.rohden.denz.SampleTest">
    ${testCases.join('\n    ')}
  </testsuite>
</testsuites>`;

const ran = (name) => `<testcase name="${name}" classname="dk.rohden.denz.SampleTest" time="1.0" />`;

const skipped = (name) => `<testcase name="${name}" classname="dk.rohden.denz.SampleTest" time="1.0">
      <skipped>org.junit.AssumptionViolatedException: needs 3-button navigation on the device</skipped>
    </testcase>`;

test('reports a test that is skipped in every pass', () => {
  const gesturePass = report(ran('gesture'), skipped('landscape'));
  const threeButtonPass = report(skipped('landscape'));

  assert.deepEqual(testsThatNeverRan([gesturePass, threeButtonPass]), ['dk.rohden.denz.SampleTest#landscape']);
});

test('does not report a test that is skipped in one pass but runs in another', () => {
  const gesturePass = report(ran('gesture'), skipped('threeButton'));
  const threeButtonPass = report(ran('threeButton'));

  assert.deepEqual(testsThatNeverRan([gesturePass, threeButtonPass]), []);
});

test('fails when the reports hold no test results, so a wrong results path cannot pass', () => {
  assert.throws(() => testsThatNeverRan([report()]), /No test results found/);
});

test('fails naming the attribute when a test result has no classname', () => {
  assert.throws(() => testsThatNeverRan([report('<testcase name="gesture" />')]), /missing the classname attribute/);
});

const resultsDirectories = [];

afterEach(() => {
  resultsDirectories.splice(0).forEach((directory) => rmSync(directory, { recursive: true, force: true }));
});

function resultsDirectory(xml) {
  const directory = mkdtempSync(join(tmpdir(), 'device-test-results-'));
  resultsDirectories.push(directory);
  writeFileSync(join(directory, 'TEST-test(AVD) - 17.xml'), xml);
  mkdirSync(join(directory, 'test(AVD) - 17'));
  writeFileSync(join(directory, 'test-result-exit-code.txt'), '0');
  return directory;
}

function runScript(...directories) {
  return spawnSync(process.execPath, [script, ...directories], { encoding: 'utf8' });
}

test('exits with an error naming the tests that were skipped in every results directory', () => {
  const result = runScript(
    resultsDirectory(report(ran('gesture'), skipped('landscape'))),
    resultsDirectory(report(skipped('landscape'))),
  );

  assert.equal(result.status, 1);
  assert.match(result.stderr, /dk\.rohden\.denz\.SampleTest#landscape/);
});

test('exits cleanly when every test ran in at least one results directory', () => {
  const result = runScript(
    resultsDirectory(report(ran('gesture'), skipped('landscape'))),
    resultsDirectory(report(ran('landscape'))),
  );

  assert.equal(result.status, 0);
});
