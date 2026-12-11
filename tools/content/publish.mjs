import {createHash, randomUUID} from 'node:crypto';
import {readFile, writeFile, mkdir, rename, lstat, realpath} from 'node:fs/promises';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

export const sha256 = bytes => createHash('sha256').update(bytes).digest('hex');
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const offsets = new Set(['player', 'target', 'skills', 'buffs', 'effects', 'move', 'server']);
const revision = value => typeof value === 'string' && /^[A-Za-z0-9_-]{1,48}$/.test(value);
const logicalPath = value => typeof value === 'string' && value.length <= 160 && /^\/[A-Za-z0-9_./-]+\.png$/.test(value) && !value.includes('..') && !value.includes('//');
const within = (base, target) => { const relative = path.relative(base, target); return relative && !relative.startsWith('..') && !path.isAbsolute(relative); };

export function validPng(bytes) {
  if (bytes.length < 33 || !bytes.subarray(0, 8).equals(Buffer.from([137,80,78,71,13,10,26,10])) || bytes.toString('ascii',12,16) !== 'IHDR') return false;
  const w = bytes.readUInt32BE(16), h = bytes.readUInt32BE(20);
  return w > 0 && h > 0 && w <= 8192 && h <= 8192 && w*h <= 16*1024*1024;
}

export async function publish({workspace = root, configFile = 'data/live-content/release.json', output = 'data/live-content'} = {}) {
  workspace = await realpath(workspace);
  const outputRoot = path.resolve(workspace, output);
  if (!within(workspace, outputRoot)) throw Error('Output must be inside the workspace.');
  const config = JSON.parse(await readFile(path.resolve(workspace, configFile), 'utf8'));
  if (typeof config.version !== 'string' || !config.version.length || config.version.length > 80 || typeof config.message !== 'string' || config.message.length > 240
      || !revision(config.dataRevision) || !revision(config.imageRevision) || !Array.isArray(config.hud) || config.hud.length > 7 || !Array.isArray(config.files) || config.files.length > 256) throw Error('Invalid release configuration.');
  const seenHud = new Set(), seenFiles = new Set();
  for (const entry of config.hud) {
    if (!entry || !offsets.has(entry.id) || seenHud.has(entry.id) || !Number.isInteger(entry.dx) || !Number.isInteger(entry.dy) || Math.abs(entry.dx) > 256 || Math.abs(entry.dy) > 256) throw Error('Invalid or duplicate HUD offset.');
    seenHud.add(entry.id);
  }
  const files = [], objects = new Map();
  let total = 0;
  for (const entry of config.files) {
    if (!entry || !['ui','icon'].includes(entry.kind) || !logicalPath(entry.path) || !Number.isInteger(entry.zoom) || entry.zoom < 1 || entry.zoom > 4
        || (entry.kind === 'icon' && (!Number.isInteger(entry.icon) || entry.icon < 0 || entry.icon > 32767)) || typeof entry.source !== 'string') throw Error('Invalid asset declaration.');
    const key = `${entry.zoom}:${entry.kind}:${entry.kind === 'ui' ? entry.path : entry.icon}`;
    if (seenFiles.has(key)) throw Error(`Duplicate asset: ${key}`);
    seenFiles.add(key);
    // Only designated art folders are publishable; a source path cannot expose SQL, settings or credentials.
    const source = path.resolve(workspace, entry.source);
    const allowed = ['data/live-content/art', 'data/icon', 'client/unity/Prj_Unity_Htth/Assets/Resources'].some(dir => within(path.resolve(workspace, dir), source));
    if (!allowed || !source.endsWith('.png') || (await lstat(source)).isSymbolicLink() || !within(workspace, await realpath(source))) throw Error('Source is outside allowed art folders.');
    const bytes = await readFile(source);
    if (!bytes.length || bytes.length > 4*1024*1024 || !validPng(bytes)) throw Error(`Invalid PNG: ${entry.path}`);
    total += bytes.length;
    if (total > 32*1024*1024) throw Error('Content exceeds 32 MiB.');
    const hash = sha256(bytes);
    objects.set(hash, bytes);
    files.push({kind: entry.kind, path: entry.path, icon: entry.kind === 'icon' ? entry.icon : 0, zoom: entry.zoom, size: bytes.length, sha256: hash});
  }
  const core = {schema: 1, minProtocol: 1, version: config.version, message: config.message, dataRevision: config.dataRevision, imageRevision: config.imageRevision,
    hud: config.hud.map(({id,dx,dy})=>({id,dx,dy})), files};
  const manifest = {...core, release: sha256(JSON.stringify(core))};
  const json = JSON.stringify(manifest);
  // The original Unity myReader.readUTF() reads a signed 16-bit byte count.
  // Keep room for Java modified-UTF encoding of the short release note as well.
  if (Buffer.byteLength(json) > 28*1024) throw Error('Manifest exceeds the legacy client UTF limit (28 KiB).');
  await mkdir(path.join(outputRoot,'objects'), {recursive:true});
  await mkdir(path.join(outputRoot,'releases'), {recursive:true});
  for (const [hash, bytes] of objects) {
    const destination = path.join(outputRoot,'objects',`${hash}.png`);
    try { if (sha256(await readFile(destination)) === hash) continue; } catch (error) { if (error.code !== 'ENOENT') throw error; }
    const temporary = `${destination}.${randomUUID()}.tmp`;
    await writeFile(temporary, bytes);
    await rename(temporary, destination);
  }
  await writeFile(path.join(outputRoot,'releases',`${manifest.release}.json`), json+'\n');
  const pointer = path.join(outputRoot, `current.${randomUUID()}.tmp`);
  await writeFile(pointer, manifest.release+'\n');
  await rename(pointer, path.join(outputRoot,'current.txt'));
  return {release:manifest.release, version:manifest.version, files:files.length, bytes:total, manifest};
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const result = await publish();
  console.log(JSON.stringify({release:result.release, version:result.version, files:result.files, bytes:result.bytes, location:'data/live-content/current.txt'}));
}
