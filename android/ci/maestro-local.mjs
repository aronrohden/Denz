// Runs the Maestro flows locally, split across several emulators: node android/ci/maestro-local.mjs
//   [flows directory or file] [--emulators <n>] [--output <directory>] [--no-build]
// It starts read-only copies of one AVD, installs the e2e build on them and stops them again. It only ever touches the
// emulators it started: a connected phone is left alone.
import { spawn, spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, openSync, readdirSync, rmSync, statSync } from 'node:fs';
import { availableParallelism, freemem, homedir } from 'node:os';
import { join, resolve } from 'node:path';
import { setTimeout as sleep } from 'node:timers/promises';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';

const android = fileURLToPath(new URL('..', import.meta.url));
const windows = process.platform === 'win32';
const avd = 'denz_phone_api37';
const firstPort = 5554;
const maximum = 4;
// An AVD has 6 GB of RAM and 6 cores (see docs/dev/setup.md); the host needs more than the guest's RAM.
const bytesPerEmulator = 8 * 1024 ** 3;
const coresPerEmulator = 6;
const bootAttempts = 3;
const bootMillis = 5 * 60_000;
const fixtures = ['sled-push.denz.json', 'my-split.denz.json'];

export function emulatorCount({ requested, freeBytes, cores, flows }) {
  if (requested !== undefined && !/^[1-9]\d*$/.test(requested)) {
    throw new Error(`--emulators takes a whole number of at least 1, not "${requested}".`);
  }
  const fits = Math.min(maximum, Math.floor(freeBytes / bytesPerEmulator), Math.floor(cores / coresPerEmulator));
  return Math.max(1, Math.min(requested === undefined ? fits : Number(requested), flows));
}

export function countFlows(path) {
  if (!statSync(path).isDirectory()) return 1;
  // As config.yaml: the whole maestro folder means its flows, not the subflows or install-replace.
  const root = existsSync(join(path, 'flows')) ? join(path, 'flows') : path;
  return readdirSync(root, { recursive: true }).filter((file) => /\.ya?ml$/i.test(file)).length;
}

export function maestroArguments(serials, output, flows) {
  const split = serials.length > 1 ? [`--shard-split=${serials.length}`] : [];
  return ['--device', serials.join(','), 'test', ...split, '--test-output-dir', output, flows];
}

function sdkTool(folder, name) {
  const fallback = windows ? join(process.env.LOCALAPPDATA ?? '', 'Android', 'Sdk') : join(homedir(), 'Android', 'Sdk');
  return join(process.env.ANDROID_HOME ?? fallback, folder, windows ? `${name}.exe` : name);
}

const adb = sdkTool('platform-tools', 'adb');

function run(command, args, options = {}) {
  // A .bat file only runs through the shell, which needs its arguments quoted.
  const shell = command.endsWith('.bat');
  const quote = (text) => (shell ? `"${text}"` : text);
  const result = spawnSync(quote(command), args.map(quote), { stdio: 'inherit', shell, ...options });
  if (result.error) throw result.error;
  return result.status ?? 1;
}

function device(serial, ...args) {
  if (run(adb, ['-s', serial, ...args], { stdio: ['ignore', 'ignore', 'inherit'] }) !== 0) {
    throw new Error(`adb -s ${serial} ${args.join(' ')} failed.`);
  }
}

function ask(args) {
  return spawnSync(adb, args, { encoding: 'utf8', timeout: 10_000 }).stdout?.trim() ?? '';
}

const runningEmulators = () => ask(['devices']).split(/\r?\n/).filter((line) => line.startsWith('emulator-'));

async function boot(port, logs, started) {
  const serial = `emulator-${port}`;
  for (let attempt = 1; attempt <= bootAttempts; attempt++) {
    const log = openSync(join(logs, `${serial}-${attempt}.log`), 'w');
    const emulator = spawn(
      sdkTool('emulator', 'emulator'),
      ['-avd', avd, '-read-only', '-no-window', '-port', String(port)],
      { stdio: ['ignore', log, log] },
    );
    let exited = false;
    emulator.on('exit', () => (exited = true)).on('error', () => (exited = true));
    started.set(serial, emulator);
    const deadline = Date.now() + bootMillis;
    while (!exited && Date.now() < deadline) {
      if (ask(['-s', serial, 'shell', 'getprop', 'sys.boot_completed']) === '1') return serial;
      await sleep(2000);
    }
    console.error(`${serial}: start ${attempt} of ${bootAttempts} failed, see ${logs}.`);
    emulator.kill('SIGKILL');
    started.delete(serial);
    await sleep(5000);
  }
  return null;
}

function prepare(serial) {
  device(serial, 'install', '-r', '-t', join(android, 'app/build/outputs/apk/e2e/app-e2e.apk'));
  // As CI: the flows expect 3-button navigation. A read-only emulator forgets it when it stops.
  const overlay = 'com.android.internal.systemui.navbar.threebutton';
  device(serial, 'shell', 'cmd', 'overlay', 'enable-exclusive', '--category', overlay);
  // No quotes around the pattern: the device's shell has to expand it. Old exports would hide a new one in the picker.
  device(serial, 'shell', 'rm -f /sdcard/Download/*.denz*.json');
  const local = fixtures.map((file) => join(android, 'maestro/fixtures', file));
  device(serial, 'push', ...local, '/sdcard/Download/');
  // A push keeps the host's file time, and an old fixture sorts too far down in the picker to be found.
  device(serial, 'shell', 'touch', ...fixtures.map((file) => `/sdcard/Download/${file}`));
}

async function stop(started) {
  for (const serial of started.keys()) ask(['-s', serial, 'emu', 'kill']);
  const alive = () => [...started.values()].filter((it) => it.exitCode === null && it.signalCode === null);
  for (let second = 0; second < 30 && alive().length > 0; second++) await sleep(1000);
  for (const emulator of alive()) emulator.kill('SIGKILL');
  started.clear();
  // A lingering daemon keeps the shell open, but someone else's emulator still needs it.
  if (runningEmulators().length === 0) ask(['kill-server']);
}

async function main() {
  const { values, positionals } = parseArgs({
    allowPositionals: true,
    options: { emulators: { type: 'string' }, output: { type: 'string' }, 'no-build': { type: 'boolean' } },
  });
  const flows = resolve(positionals[0] ?? join(android, 'maestro'));
  const output = resolve(values.output ?? join(android, 'build/maestro-results'));
  const count = emulatorCount({
    requested: values.emulators,
    freeBytes: freemem(),
    cores: availableParallelism(),
    flows: countFlows(flows),
  });
  const ports = Array.from({ length: count }, (_, index) => firstPort + 2 * index);
  const taken = runningEmulators().filter((line) => ports.some((port) => line.startsWith(`emulator-${port}\t`)));
  if (taken.length > 0) throw new Error(`Stop the running emulator first:\n${taken.join('\n')}`);

  if (!values['no-build']) {
    const gradlew = join(android, windows ? 'gradlew.bat' : 'gradlew');
    if (run(gradlew, [':app:assembleE2e'], { cwd: android }) !== 0) throw new Error('The e2e build failed.');
  }
  rmSync(output, { recursive: true, force: true });
  const logs = join(output, 'emulators');
  mkdirSync(logs, { recursive: true });

  const started = new Map();
  for (const signal of ['SIGINT', 'SIGTERM']) process.once(signal, () => stop(started).then(() => process.exit(1)));
  try {
    const serials = [];
    for (const port of ports) {
      const serial = await boot(port, logs, started);
      if (serial) serials.push(serial);
    }
    if (serials.length === 0) throw new Error(`No emulator started. Is ${avd} already running?`);
    for (const serial of serials) prepare(serial);
    console.log(`Running the flows on ${serials.length} emulator(s): ${serials.join(', ')}`);

    const startedAt = Date.now();
    let status = run(windows ? 'maestro.bat' : 'maestro', maestroArguments(serials, output, flows));
    console.log(`Maestro took ${Math.round((Date.now() - startedAt) / 1000)} s. Results: ${output}`);
    const ranWorkout = readdirSync(output, { recursive: true }).some((path) => /Workout journey/.test(path));
    if (ranWorkout) status = run(process.execPath, [join(android, 'ci/verify-workout-log.mjs'), output]) || status;
    process.exitCode = status;
  } finally {
    await stop(started);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  await main().catch((error) => {
    console.error(error.message);
    process.exitCode = 1;
  });
}
