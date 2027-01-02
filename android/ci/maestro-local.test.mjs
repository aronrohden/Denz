import assert from 'node:assert/strict';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

import { countFlows, emulatorCount, maestroArguments } from './maestro-local.mjs';

const GB = 1024 ** 3;
const host = { freeBytes: 64 * GB, cores: 24, flows: 19 };
const maestro = fileURLToPath(new URL('../maestro', import.meta.url));

test('starts as many emulators as the host has room for, at most four', () => {
  assert.equal(emulatorCount(host), 4);
  assert.equal(emulatorCount({ ...host, freeBytes: 128 * GB, cores: 64 }), 4);
  assert.equal(emulatorCount({ ...host, freeBytes: 17 * GB }), 2);
  assert.equal(emulatorCount({ ...host, cores: 8 }), 1);
  assert.equal(emulatorCount({ ...host, freeBytes: 2 * GB }), 1);
});

test('starts the number asked for, but never more than there are flows', () => {
  assert.equal(emulatorCount({ ...host, requested: '5' }), 5);
  assert.equal(emulatorCount({ ...host, requested: '3', flows: 1 }), 1);
  assert.throws(() => emulatorCount({ ...host, requested: '0' }), /whole number/);
  assert.throws(() => emulatorCount({ ...host, requested: 'two' }), /whole number/);
});

test('counts only the flows', () => {
  assert.equal(countFlows(maestro), countFlows(`${maestro}/flows`));
  assert.equal(countFlows(`${maestro}/flows/core/smoke.yaml`), 1);
});

test('splits the flows only across more than one emulator', () => {
  assert.deepEqual(maestroArguments(['emulator-5554'], 'out', 'maestro'), [
    '--device', 'emulator-5554', 'test', '--test-output-dir', 'out', 'maestro',
  ]);
  assert.deepEqual(maestroArguments(['emulator-5554', 'emulator-5556'], 'out', 'maestro'), [
    '--device', 'emulator-5554,emulator-5556', 'test', '--shard-split=2', '--test-output-dir', 'out', 'maestro',
  ]);
});
