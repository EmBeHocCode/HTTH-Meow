import assert from 'node:assert/strict';
import {spawnSync} from 'node:child_process';
import {access, copyFile, mkdir, mkdtemp, readFile, readdir, writeFile} from 'node:fs/promises';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
process.chdir(root);
const output = path.join(root, 'build/inventory-expansion');
const dependencyJar = path.join(root, 'target/htth-project-1.0-jar-with-dependencies.jar');
const compile = process.argv.includes('--compile');
const classes = compile ? path.join(output, 'classes') : path.join(root, 'target/classes');
await access(dependencyJar);
await mkdir(output, {recursive: true});

async function javaTool(name) {
  const executable = name + (process.platform === 'win32' ? '.exe' : '');
  const candidates = [process.env.JAVA_HOME && path.join(process.env.JAVA_HOME, 'bin', executable)];
  if (process.platform === 'win32') {
    const javaRoot = path.join(process.env.ProgramFiles || 'C:/Program Files', 'Java');
    for (const directory of await readdir(javaRoot)) candidates.push(path.join(javaRoot, directory, 'bin', executable));
  }
  for (const candidate of candidates.filter(Boolean)) {
    try { await access(candidate); return candidate; } catch { }
  }
  return executable;
}

function run(command, args) {
  const result = spawnSync(command, args, {encoding: 'utf8', windowsHide: true, timeout: 120_000, maxBuffer: 4 * 1024 * 1024});
  if (result.error || result.status !== 0) throw new Error(`${path.basename(command)} failed: ${result.error?.message || ''}\n${result.stdout}\n${result.stderr}`);
  if (result.stdout.trim()) console.log(result.stdout.trim());
  if (result.stderr.trim()) console.log(result.stderr.trim());
}

const javac = await javaTool('javac');
if (compile) {
  const sources = [];
  async function collect(directory) {
    for (const item of await readdir(directory, {withFileTypes: true})) {
      const file = path.join(directory, item.name);
      if (item.isDirectory()) await collect(file);
      else if (file.endsWith('.java')) sources.push(JSON.stringify(file.replaceAll('\\', '/')));
    }
  }
  await collect(path.join(root, 'src/main/java'));
  await mkdir(classes, {recursive: true});
  const argumentsFile = path.join(output, 'sources.txt');
  await writeFile(argumentsFile, sources.join('\n'));
  run(javac, ['--release', '17', '-encoding', 'UTF-8', '-cp', dependencyJar, '-d', classes, '@' + argumentsFile]);
  console.log(`Compiled ${sources.length} production Java source files without changing the running JAR.`);
}
await access(path.join(classes, 'client/InventoryExpansion.class'));

const client = await readFile('client/unity/Prj_Unity_Htth/Assets/SRC/ReadMessenge.cs', 'utf8');
assert.match(client, /sbyte b3 = msg\.reader\(\)\.readByte\(\);/, 'Recheck shipped client count compatibility');
assert.ok(client.includes('else if (b == 1)') && client.includes('Player.maxChest = msg.reader().readShort();'));
const session = await readFile('src/main/java/io/Session.java', 'utf8');
assert.ok(session.includes('[10000000,10000,10000,0,0,0,0,0,7,0,0,0,60,60]'), 'Character creation must save 60/60');

await mkdir('.local/inventory-tests', {recursive: true});
const testClasses = await mkdtemp(path.join(root, '.local/inventory-tests/run-'));
run(javac, ['--release', '17', '-encoding', 'UTF-8', '-cp', [classes, dependencyJar].join(path.delimiter), '-d', testClasses,
  'tools/inventory/tests/Session.java', 'tools/inventory/tests/SQL.java', 'tools/inventory/tests/InventoryHarness.java',
  'tools/inventory/tests/DialProfessionHarness.java']);
run(await javaTool('java'), ['-cp', [testClasses, classes, dependencyJar].join(path.delimiter), 'client.InventoryHarness']);
run(await javaTool('java'), ['-cp', [testClasses, classes, dependencyJar].join(path.delimiter), 'client.DialProfessionHarness']);

if (process.argv.includes('--package')) {
  assert.ok(compile, '--package requires --compile');
  const candidate = path.join(output, 'htth-inventory.jar');
  await copyFile(dependencyJar, candidate);
  run(await javaTool('jar'), ['--update', '--file', candidate, '-C', classes, '.']);
  console.log('Candidate JAR: ' + candidate);
}
console.log('No game server, account, live database, or Unity project was modified by these checks.');
