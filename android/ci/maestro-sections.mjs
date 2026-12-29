import { readdirSync } from 'node:fs';
import { join, relative, sep } from 'node:path';
import { pathToFileURL } from 'node:url';

// Its CI job also runs the install-replace verification (see android.yml).
const installReplaceSection = 'core';
// Folders with YAML that is not a flow of a section.
const otherFolders = ['subflows', 'install-replace'];

// The sections of the Maestro flows, one per folder maestro/flows/<section>/. Each section is one CI job. Fails on any
// YAML file in another place, which no job would run.
export function maestroSections(directory) {
  const files = [];
  const folders = [];
  for (const entry of readdirSync(directory, { recursive: true, withFileTypes: true })) {
    const parts = relative(directory, join(entry.parentPath, entry.name)).split(sep);
    if (entry.isDirectory()) {
      if (parts.length === 2 && parts[0] === 'flows') folders.push(parts[1]);
    } else if (/\.ya?ml$/i.test(entry.name)) {
      files.push(parts);
    }
  }
  const problems = [];
  const sections = new Set();
  for (const parts of files) {
    const path = parts.join('/');
    if (parts[0] === 'flows' && parts.length === 3) sections.add(parts[1]);
    else if (path !== 'config.yaml' && !(parts.length > 1 && otherFolders.includes(parts[0]))) {
      problems.push(`${path}: a flow must be in flows/<section>/`);
    }
  }
  for (const folder of folders) {
    if (!sections.has(folder)) problems.push(`flows/${folder}: a section needs at least one flow`);
    if (!/^[a-z0-9-]+$/.test(folder)) problems.push(`flows/${folder}: a section name may only hold a-z, 0-9 and "-"`);
  }
  if (!sections.has(installReplaceSection)) {
    problems.push(`flows/${installReplaceSection}: missing, its job verifies install-replace`);
  }
  if (problems.length > 0) throw new Error(problems.sort().join('\n'));
  return [...sections].sort();
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    console.log(JSON.stringify(maestroSections(process.argv[2] ?? 'maestro')));
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
