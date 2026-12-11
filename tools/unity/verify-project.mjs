import assert from 'node:assert/strict';
import {readFile, readdir} from 'node:fs/promises';
import path from 'node:path';

const root = path.resolve('client/unity/Prj_Unity_Htth');
const read = file => readFile(path.join(root, file), 'utf8');
const version = await read('ProjectSettings/ProjectVersion.txt');
assert.ok(/^m_EditorVersion: 2022\.3\.27f1\s*$/m.test(version), 'Unexpected Unity Editor version');
const settings = await read('ProjectSettings/ProjectSettings.asset');
assert.ok(/^\s+bundleVersion: 1\.2\.7\s*$/m.test(settings), 'Unexpected client version');
assert.ok(/scriptingBackend:\s*\n\s+Standalone: 1\s*(?:\n|$)/.test(settings), 'Windows must retain IL2CPP');
assert.ok(/const string VERSION\s*=\s*"1\.2\.7"/.test(await read('Assets/SRC/GameCanvas.cs')), 'Runtime protocol version differs');

const scene = await read('Assets/Scenes/SampleScene.unity');
const mainMeta = await read('Assets/SRC/Main.cs.meta');
const mainGuid = mainMeta.match(/^guid: ([a-f0-9]{32})$/m)?.[1];
assert.ok(mainGuid && scene.includes(`guid: ${mainGuid}`), 'Startup scene must reference the Main component');
assert.match(await read('Assets/Editor/MeowWindowsBuild.cs'), /public static void Build\(\)/);
JSON.parse(await read('Packages/manifest.json'));

async function walk(dir) {
  const result = [];
  for (const entry of await readdir(dir, {withFileTypes: true})) {
    const full = path.join(dir, entry.name);
    assert.ok(!entry.isSymbolicLink(), `Unexpected link: ${full}`);
    if (entry.isDirectory()) result.push(...await walk(full));
    else result.push(full);
  }
  return result;
}
const files = (await Promise.all(['Assets', 'Packages', 'ProjectSettings'].map(dir => walk(path.join(root, dir))))).flat();
for (const file of files) {
  assert.ok(!/\.(?:keystore|jks|p12|pfx|pem|key|ulf|alf)$/i.test(file), `Private credential file in project: ${file}`);
  if (file.endsWith('.meta')) {
    const metadata = await readFile(file, 'utf8');
    assert.ok(/^guid: [a-f0-9]{32}\s*$/m.test(metadata), `Unity metadata GUID must have exactly 32 hexadecimal characters: ${path.relative(root, file)}`);
  }
}
console.log(`Native source checks passed: ${files.length} files, Unity 2022.3.27f1, client 1.2.7, Windows IL2CPP.`);
console.log('These checks validate source configuration; Unity compilation and EXE launch still need a licensed builder.');
