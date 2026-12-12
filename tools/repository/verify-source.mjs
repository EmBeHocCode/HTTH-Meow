import assert from 'node:assert/strict';
import {readFile, access} from 'node:fs/promises';
import {createHash} from 'node:crypto';
import {spawnSync} from 'node:child_process';

for (const file of ['pom.xml', 'run.bat', 'htth.conf.example', 'src/main/java/core/Start.java',
  'data/msg/hair', 'data/msg/head', 'client/unity/Prj_Unity_Htth/Assets/SRC/Main.cs',
  'client/unity/Prj_Unity_Htth/ProjectSettings/ProjectVersion.txt']) await access(file);

const sql = await readFile('database/haitacmeow.sql');
const expected = (await readFile('database/haitacmeow.sql.sha256', 'utf8')).trim().split(/\s+/)[0];
assert.equal(createHash('sha256').update(sql).digest('hex'), expected, 'Original full SQL snapshot differs');
assert.equal([...sql.toString('utf8').matchAll(/^CREATE TABLE `([^`]+)`/gm)].length, 22, 'SQL must contain all 22 tables');

const result = spawnSync('git', ['ls-files', '-z'], {encoding: 'utf8', maxBuffer: 24 * 1024 * 1024});
assert.equal(result.status, 0, 'Cannot list tracked source files');
const tracked = result.stdout.split('\0').filter(Boolean);
for (const file of tracked) {
  assert.ok(!/\.(?:keystore|jks|ulf|alf|p12|pfx|pem|key)$/i.test(file), `Credential file must stay local: ${file}`);
  assert.ok(!/^(?:target|build|node_modules|web-client|cloud|content-web|supabase)\//.test(file), `Unexpected generated/web file: ${file}`);
  assert.notEqual(file, 'htth.conf', 'Real server credentials must stay local');
}
const receipt = JSON.parse(await readFile('docs/source-import.json', 'utf8'));
// Keep the original import receipt immutable. These reviewed additions are maintained after the import;
// content-addressed releases have their own publisher/hash validation and may grow on each publication.
const maintainedAdditions = new Set([
  'src/main/java/core/LiveContentRepository.java', 'src/main/java/core/LiveContentService.java',
  'src/main/java/client/InventoryExpansion.java',
  'client/unity/Prj_Unity_Htth/Assets/SRC/LiveContent.cs', 'client/unity/Prj_Unity_Htth/Assets/SRC/LiveContent.cs.meta',
  'client/unity/Prj_Unity_Htth/Assets/SRC/LiveContentPackage.cs', 'client/unity/Prj_Unity_Htth/Assets/SRC/LiveContentPackage.cs.meta'
]);
for (const file of maintainedAdditions) assert.ok(tracked.includes(file), `Maintained source file must stay tracked: ${file}`);
for (const group of ['src', 'data', 'client']) {
  const count = tracked.filter(file => file.startsWith(`${group}/`) && !maintainedAdditions.has(file) && !file.startsWith('data/live-content/')).length;
  assert.equal(count, receipt.groups[group].files, `Source file inventory differs: ${group}; update the import receipt after intended changes`);
}
for (const edit of receipt.sourceEdits) {
  const code = await readFile(edit.file, 'utf8');
  assert.ok(!/this\.mysql_pass\s*=\s*"[^"\r\n]+"\s*;/.test(code), 'Hardcoded database password must stay removed');
}
console.log(`Source verified: ${tracked.length} tracked files; complete 22-table SQL matches its recorded SHA-256.`);
console.log('This check does not start the game server or import SQL into a live database.');
