import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

const testCase = /<testcase\b([^>]*?)(?:\/>|>([\s\S]*?)<\/testcase>)/g;

export function testsThatNeverRan(reports) {
  const skipped = new Set();
  const ran = new Set();
  for (const report of reports) {
    for (const [, attributes, body = ''] of report.matchAll(testCase)) {
      const id = `${attribute(attributes, 'classname')}#${attribute(attributes, 'name')}`;
      (body.includes('<skipped') ? skipped : ran).add(id);
    }
  }
  if (skipped.size + ran.size === 0) throw new Error('No test results found');
  return [...skipped].filter((id) => !ran.has(id));
}

function reportsIn(directory) {
  return readdirSync(directory)
    .filter((file) => file.endsWith('.xml'))
    .map((file) => readFileSync(join(directory, file), 'utf8'));
}

function attribute(attributes, name) {
  const value = attributes.match(new RegExp(`(?:^|\\s)${name}="([^"]*)"`))?.[1];
  if (value === undefined) throw new Error(`A test result is missing the ${name} attribute: <testcase${attributes}>`);
  return value;
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  const neverRan = testsThatNeverRan(process.argv.slice(2).flatMap(reportsIn));
  if (neverRan.length > 0) {
    console.error(`Skipped in every pass:\n${neverRan.join('\n')}`);
    process.exit(1);
  }
}
