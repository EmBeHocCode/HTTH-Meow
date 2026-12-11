import assert from 'node:assert/strict';
import {readFile, stat, writeFile, readdir} from 'node:fs/promises';
import {createHash} from 'node:crypto';
import path from 'node:path';

const root = path.resolve(process.argv[2] ?? 'build/StandaloneWindows64');
const info = JSON.parse(await readFile(path.join(root, 'build-info.json'), 'utf8'));
assert.equal(info.result, 'Succeeded');
assert.equal(info.errors, 0);
assert.equal(info.editorVersion, '2022.3.27f1');
assert.equal(info.clientVersion, '1.2.7');
assert.equal(info.target, 'StandaloneWindows64');
assert.equal(info.backend, 'IL2CPP');
assert.equal(info.executable, 'HTTH-Meow.exe');
if (process.env.GITHUB_SHA) assert.equal(info.commit, process.env.GITHUB_SHA, 'Build belongs to another commit');
for (const name of ['HTTH-Meow.exe', 'UnityPlayer.dll', 'GameAssembly.dll']) {
  const bytes = await readFile(path.join(root, name));
  assert.ok(bytes.length >= 64, `${name}: truncated Windows binary`);
  assert.equal(bytes.toString('ascii', 0, 2), 'MZ', `${name}: missing DOS header`);
  const pe = bytes.readUInt32LE(0x3c);
  assert.ok(pe >= 64 && pe + 6 <= bytes.length, `${name}: invalid PE header offset`);
  assert.equal(bytes.toString('ascii', pe, pe + 4), 'PE\0\0', `${name}: missing PE header`);
  assert.equal(bytes.readUInt16LE(pe + 4), 0x8664, `${name}: expected Windows x64`);
}
for (const name of ['HTTH-Meow_Data/boot.config', 'HTTH-Meow_Data/il2cpp_data/Metadata/global-metadata.dat']) {
  assert.ok((await stat(path.join(root, name))).size > 0, `Missing or empty runtime data: ${name}`);
}

// CompressWithLz4HC packs globalgamemanagers and scene/resource content into
// data.unity3d. Requiring the loose file rejects a valid compressed player.
let looseManagers = false;
try {
  looseManagers = (await stat(path.join(root, 'HTTH-Meow_Data/globalgamemanagers'))).size > 0;
} catch (error) {
  if (error.code !== 'ENOENT') throw error;
}
if (!looseManagers) {
  const archive = await readFile(path.join(root, 'HTTH-Meow_Data/data.unity3d'));
  assert.ok(archive.length > 32, 'Missing or empty compressed Unity player content');
  assert.equal(archive.toString('ascii', 0, 8), 'UnityFS\0', 'Unexpected compressed Unity archive signature');
}

async function checksums(directory) {
  const lines = [];
  for (const entry of (await readdir(directory, {withFileTypes: true})).sort((a, b) => a.name.localeCompare(b.name))) {
    const file = path.join(directory, entry.name);
    assert.ok(!entry.isSymbolicLink(), `Unexpected artifact link: ${file}`);
    if (entry.isDirectory()) lines.push(...await checksums(file));
    else if (entry.name !== 'SHA256SUMS.txt') {
      const relative = path.relative(root, file).split(path.sep).join('/');
      lines.push(`${createHash('sha256').update(await readFile(file)).digest('hex')}  ${relative}`);
    }
  }
  return lines;
}
const lines = await checksums(root);
await writeFile(path.join(root, 'SHA256SUMS.txt'), lines.join('\n') + '\n');
console.log(`Verified Windows x64 IL2CPP artifact: ${lines.length} files, commit ${info.commit}.`);
console.log('Extract the entire artifact folder and run HTTH-Meow.exe. Online play still requires the original Java game server.');
