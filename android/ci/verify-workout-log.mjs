import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const flow = fileURLToPath(new URL('../maestro/flows/workout/workout.yaml', import.meta.url));
// As the flow's "name", which Maestro names the folder of its results after.
const flowFolder = 'Workout journey';
const logLine = /^\d\d-\d\d \d\d:\d\d:\d\d\.\d+ [A-Z]\/(.*?)\s*\(\s*(\d+)\): (.*)$/;
const appStart = /^Start proc (\d+):dk\.rohden\.denz\//;
// How a model prints its values. A number of reps is too short to be looked for by itself.
const printedValue = /\b(reps|weightKg|durationSeconds|distanceM)\s*[=:]\s*\d/i;

const escape = (text) => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

// What the flow types: names, notes, the searches that are part of an exercise's name, and the weights.
export function typedContent(yaml) {
  const typed = [...yaml.matchAll(/^- inputText: "(.*)"\r?$/gm)].map((match) => match[1]);
  const isNumber = (text) => /^[\d.,]+$/.test(text);
  return {
    texts: [...new Set(typed.filter((text) => !isNumber(text)))],
    weights: [...new Set(typed.filter((text) => /^\d+,\d+$/.test(text)))],
  };
}

// The lines of the device's log that hold workout content. Maestro's driver logs what it reads from the screen, so its
// process is left out. Values are only looked for in the app's own lines, as other processes log numbers of all kinds.
export function workoutContentIn(log, { texts, weights }) {
  if (texts.length === 0 || weights.length === 0) throw new Error('The flow types no text or no weight to look for.');
  const lines = log.split(/\r?\n/).flatMap((line) => {
    const match = logLine.exec(line);
    return match ? [{ line, tag: match[1], pid: match[2], message: match[3] }] : [];
  });
  const pidsOf = (tag, find) => new Set(lines.filter((it) => it.tag === tag).map(find).filter(Boolean));
  const app = pidsOf('ActivityManager', (it) => appStart.exec(it.message)?.[1]);
  const driver = pidsOf('Maestro', (it) => it.pid);
  if (!lines.some((it) => app.has(it.pid))) throw new Error("The log has no line of the app, so it proves nothing.");

  const text = new RegExp(texts.map(escape).join('|'), 'i');
  const weight = new RegExp(`(?<![\\d.,])(${weights.map((it) => it.replace(',', '[.,]')).join('|')})(?!\\d)`);
  return lines
    .filter(({ pid, tag, message }) => {
      const written = `${tag}: ${message}`;
      if (app.has(pid)) return text.test(written) || weight.test(written) || printedValue.test(written);
      return !driver.has(pid) && text.test(written);
    })
    .map((it) => it.line);
}

// The log Maestro captured during the newest run of the flow, with its results in the directory.
export function findLog(directory) {
  const paths = readdirSync(directory, { recursive: true })
    .map((path) => path.replaceAll('\\', '/'))
    // Maestro adds "-shard-<n>" to the folder when it splits the flows across devices.
    .filter((path) => new RegExp(`${flowFolder}(-shard-\\d+)?/logs/device-logcat\\.txt$`).test(path))
    .sort();
  if (paths.length === 0) throw new Error(`No log of the workout flow in ${directory}.`);
  return join(directory, paths.at(-1));
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    const path = findLog(process.argv[2] ?? 'build/maestro-results');
    const found = workoutContentIn(readFileSync(path, 'utf8'), typedContent(readFileSync(flow, 'utf8')));
    if (found.length > 0) throw new Error(`Workout content in the system log:\n${found.join('\n')}`);
    console.log(`No workout content in ${path}.`);
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
