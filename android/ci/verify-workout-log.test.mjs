import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { test } from 'node:test';

import { findLog, typedContent, workoutContentIn } from './verify-workout-log.mjs';

const content = { texts: ['Heavy Tuesday', 'back squat', 'Left knee wobbles'], weights: ['62,5'] };
const start = '12-31 14:07:55.043 I/ActivityManager(  697): Start proc 13476:dk.rohden.denz/u0a257 for next-top-activity';
const restart = '12-31 14:12:05.951 I/ActivityManager(  697): Start proc 872:dk.rohden.denz/u0a257 for next-top-activity';
const line = (pid, message, tag = 'Denz') => `12-31 14:08:00.000 D/${tag.padEnd(8)}(${String(pid).padStart(5)}): ${message}`;
const found = (...lines) => workoutContentIn([start, line(13476, 'Started'), restart, ...lines].join('\n'), content);

test('passes a log without workout content', () => {
  assert.deepEqual(found(line(872, 'Skipped 62 frames in 162.5 ms'), line(5, 'Took 62.5 ms, reps=3')), []);
});

for (const message of [
  'Started Heavy Tuesday',
  'Barbell Back Squat done',
  'note: Left knee wobbles',
  'weight 62,5 kg',
  'SetValues(weight=62.5)',
  'SetValues(reps=9, durationSeconds=null)',
]) {
  test(`finds what the app logs, before and after a restart: ${message}`, () => {
    for (const pid of [13476, 872]) assert.deepEqual(found(line(pid, message)), [line(pid, message)]);
  });
}

test('finds a name in a tag, and one that another process logs', () => {
  assert.equal(found(line(872, 'done', 'Heavy Tuesday')).length, 1);
  assert.equal(found(line(5, 'Announced Heavy Tuesday')).length, 1);
});

test("leaves out what Maestro's driver reads from the screen", () => {
  assert.deepEqual(found(line(99, 'Ready', 'Maestro'), line(99, 'text: Heavy Tuesday', 'UiDevice')), []);
});

test('refuses a log that proves nothing', () => {
  assert.throws(() => workoutContentIn('', content), /no line of the app/);
  assert.throws(() => workoutContentIn(start, content), /no line of the app/);
  assert.throws(() => workoutContentIn(`${start}\n${line(13476, 'x')}`, { texts: [], weights: [] }), /nothing|no text/);
});

test('looks for everything the flow types but whole numbers', () => {
  const yaml = '- inputText: "Heavy Tuesday"\n- inputText: "8"\n- inputText: "62,5"\n- inputText: "62,5"\n';
  assert.deepEqual(typedContent(yaml), { texts: ['Heavy Tuesday'], weights: ['62,5'] });
  const typed = typedContent(readFileSync(new URL('../maestro/flows/workout/workout.yaml', import.meta.url), 'utf8'));
  for (const text of ['Heavy Tuesday', 'Left knee wobbles', 'back squat', 'Garage extras']) {
    assert.ok(typed.texts.includes(text), text);
  }
  assert.ok(typed.weights.includes('62,5'));
});

test('reads the log of the newest run of the flow', (t) => {
  const root = mkdtempSync(join(tmpdir(), 'workout-log-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  assert.throws(() => findLog(root), /No log of the workout flow/);
  const newest = join(root, '2026-12-31_140742', 'Workout journey', 'logs', 'device-logcat.txt');
  for (const path of [newest, newest.replace('140742', '130742'), newest.replace('Workout', 'Gyms')]) {
    mkdirSync(dirname(path), { recursive: true });
    writeFileSync(path, '');
  }
  assert.equal(findLog(root), newest);
});

test('reads the log of a run that was split across devices', (t) => {
  const root = mkdtempSync(join(tmpdir(), 'workout-log-'));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const log = join(root, '2026-12-31_140742', 'Workout journey-shard-2', 'logs', 'device-logcat.txt');
  mkdirSync(dirname(log), { recursive: true });
  writeFileSync(log, '');
  assert.equal(findLog(root), log);
});
