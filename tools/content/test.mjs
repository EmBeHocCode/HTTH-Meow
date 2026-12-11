import assert from 'node:assert/strict';
import {spawn, spawnSync} from 'node:child_process';
import {readFile, writeFile, mkdir, mkdtemp, access} from 'node:fs/promises';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {deflateSync} from 'node:zlib';
import {publish, sha256} from './publish.mjs';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
await mkdir(path.join(root,'.local','content-tests'), {recursive:true});
const workspace = await mkdtemp(path.join(root,'.local','content-tests','integration-'));
const published = path.join(workspace,'data/live-content');
await mkdir(path.join(published,'art'), {recursive:true});
const fixtureConfig = {
  version:'test-a', message:'Cập nhật HUD và item', dataRevision:'1', imageRevision:'1',
  hud:[{id:'skills',dx:0,dy:0}],
  files:[{kind:'ui',path:'/interface/test.png',zoom:2,source:'data/live-content/art/ui.png'},
         {kind:'icon',path:'/icons/2456.png',icon:2456,zoom:2,source:'data/live-content/art/icon.png'}]
};

function crc32(bytes) {
  let crc=0xffffffff;
  for(const byte of bytes) { crc^=byte; for(let bit=0;bit<8;bit++) crc=(crc>>>1)^((crc&1)?0xedb88320:0); }
  return (crc^0xffffffff)>>>0;
}
function png(seed,width=96,height=96) {
  const chunk=(type,bytes)=>{const head=Buffer.alloc(4),tail=Buffer.alloc(4),data=Buffer.concat([Buffer.from(type),bytes]);head.writeUInt32BE(bytes.length);tail.writeUInt32BE(crc32(data));return Buffer.concat([head,data,tail]);};
  const header=Buffer.alloc(13);header.writeUInt32BE(width,0);header.writeUInt32BE(height,4);header[8]=8;header[9]=6;
  const pixels=Buffer.alloc((width*4+1)*height);
  for(let row=0;row<height;row++) for(let col=0;col<width;col++) {
    const i=row*(width*4+1)+1+col*4;
    pixels[i]=(col*17+seed)%256;pixels[i+1]=(row*23+seed)%256;pixels[i+2]=seed;pixels[i+3]=255;
  }
  return Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),chunk('IHDR',header),chunk('IDAT',deflateSync(pixels,{level:0})),chunk('IEND',Buffer.alloc(0))]);
}
const imageA=png(1), imageB=png(2);
assert.equal(imageA.length,imageB.length);
assert.notEqual(sha256(imageA),sha256(imageB));
await writeFile(path.join(published,'art/ui.png'),imageA);
await writeFile(path.join(published,'art/icon.png'),png(3,1,1));
const saveConfig = value => writeFile(path.join(published,'release.json'),JSON.stringify(value));
await saveConfig(fixtureConfig);
const first=await publish({workspace});
const repeated=await publish({workspace});
assert.equal(first.release,repeated.release,'Publishing unchanged content must be deterministic.');
assert.equal(first.files,2);
assert.ok(first.bytes>24*1024,'Fixture must cross a wire chunk boundary.');
await writeFile(path.join(published,'art/ui.png'),imageB);
const secondConfig={...fixtureConfig,version:'test-b',dataRevision:'2',imageRevision:'2',hud:[{id:'skills',dx:-12,dy:-8}]};
await saveConfig(secondConfig);
const second=await publish({workspace});
assert.notEqual(second.release,first.release);
assert.notEqual(second.manifest.files[0].sha256,first.manifest.files[0].sha256,'Same-size art changes must invalidate cache.');
assert.equal((JSON.parse(await readFile(path.join(published,'releases',first.release+'.json'),'utf8'))).version,'test-a','Old release must remain available.');
const currentBefore=await readFile(path.join(published,'current.txt'),'utf8');
for(const bad of [
  {...secondConfig,hud:[{id:'skills',dx:9999,dy:0}]},
  {...secondConfig,hud:[{id:'skills',dx:0,dy:0},{id:'skills',dx:0,dy:0}]},
  {...secondConfig,files:[{...secondConfig.files[0],source:'database/haitacmeow.sql'}]},
  {...secondConfig,files:[{...secondConfig.files[0],path:'/../private.png'}]},
  {...secondConfig,files:[{...secondConfig.files[0],zoom:8}]}
]) {
  await saveConfig(bad);
  await assert.rejects(()=>publish({workspace}));
  assert.equal(await readFile(path.join(published,'current.txt'),'utf8'),currentBefore,'Rejected publication changed active release.');
}
await writeFile(path.join(published,'art/ui.png'),Buffer.from('not a PNG'));
await saveConfig(secondConfig);
await assert.rejects(()=>publish({workspace}));
assert.equal(await readFile(path.join(published,'current.txt'),'utf8'),currentBefore);
await writeFile(path.join(published,'art/ui.png'),imageB);
// A manifest which writeUTF can send but legacy Unity readUTF cannot read must never be published.
await saveConfig({...secondConfig,files:Array.from({length:256},(_,index)=>({...secondConfig.files[1],icon:index,path:'/icons/'+index+'.png'}))});
await assert.rejects(()=>publish({workspace}), /legacy client UTF limit/);
assert.equal(await readFile(path.join(published,'current.txt'),'utf8'),currentBefore);
await saveConfig(secondConfig);
await writeFile(path.join(published,'next.txt'),second.release+'\n');
await writeFile(path.join(published,'current.txt'),first.release+'\n');
await writeFile(path.join(published,'corrupt-object.txt'),path.join(published,'objects',second.manifest.files[0].sha256+'.png'));
console.log('Publisher tests passed: stable releases, same-size changes, atomic pointer, previous releases, invalid config/paths/art.');

const javaProperties=spawnSync('java',['-XshowSettings:properties','-version'],{encoding:'utf8',windowsHide:true});
const javaRoot=process.env.JAVA_HOME ?? javaProperties.stderr?.match(/^\s*java\.home\s*=\s*(.+)\s*$/m)?.[1]?.trim();
const java = javaRoot ? path.join(javaRoot,'bin',process.platform==='win32'?'java.exe':'java') : 'java';
const javac = javaRoot ? path.join(javaRoot,'bin',process.platform==='win32'?'javac.exe':'javac') : 'javac';
const jar=process.env.JSON_SIMPLE_JAR ?? path.join(root,'target/htth-project-1.0-jar-with-dependencies.jar');
await access(jar);
const classes=path.join(workspace,'classes');await mkdir(classes);
function run(command,args,options={}) {
  const result=spawnSync(command,args,{cwd:root,encoding:'utf8',windowsHide:true,...options});
  if(result.status!==0)throw Error(`${path.basename(command)} failed:\n${result.stdout??''}${result.stderr??''}${result.error?.message??''}`);
  return result.stdout.trim();
}
run(javac,['--release','17','-encoding','UTF-8','-cp',jar,'-d',classes,
  'src/main/java/io/Message.java','src/main/java/core/LiveContentRepository.java','src/main/java/core/LiveContentService.java',
  'tools/content/tests/Session.java','tools/content/tests/ContentProtocolHarness.java']);
const classpath=[classes,jar].join(path.delimiter);
console.log(run(java,['-cp',classpath,'ContentProtocolHarness','repository'],{cwd:workspace}));
if(process.argv.includes('--server-only'))process.exit(0);
if(process.platform!=='win32')throw Error('The client integration harness requires Windows .NET Framework. Use --server-only for publisher/server checks.');

const csc=path.join(process.env.WINDIR??'C:/Windows','Microsoft.NET/Framework64/v4.0.30319/csc.exe');
const executable=path.join(workspace,'client-harness.exe');
run(csc,['/nologo','/target:exe','/reference:System.Web.Extensions.dll','/out:'+executable,
  ...['client/unity/Prj_Unity_Htth/Assets/SRC/LiveContentPackage.cs','client/unity/Prj_Unity_Htth/Assets/SRC/LiveContent.cs','tools/content/tests/ClientHarness.cs'].map(file=>path.resolve(root,file))]);
const server=spawn(java,['-cp',classpath,'ContentProtocolHarness'],{cwd:workspace,windowsHide:true,stdio:['ignore','pipe','pipe']});
let diagnostics='';server.stderr.on('data',data=>{diagnostics+=data;});
try {
  const port=await new Promise((resolve,reject)=>{
    let output='';
    const timeout=setTimeout(()=>reject(Error('Test server startup timed out: '+diagnostics)),5000);
    server.once('error',error=>{clearTimeout(timeout);reject(error);});
    server.once('exit',code=>{clearTimeout(timeout);reject(Error('Test server exited: '+code+' '+diagnostics));});
    server.stdout.on('data',chunk=>{output+=chunk;const found=output.match(/PORT=(\d+)/);if(found){clearTimeout(timeout);resolve(Number(found[1]));}});
  });
  const output=await new Promise((resolve,reject)=>{
    const client=spawn(executable,[String(port),path.join(workspace,'cache'),published],{cwd:workspace,windowsHide:true,stdio:['ignore','pipe','pipe']});
    let stdout='',stderr='';client.stdout.on('data',chunk=>stdout+=chunk);client.stderr.on('data',chunk=>stderr+=chunk);
    const timeout=setTimeout(()=>{client.kill();reject(Error('Client test exceeded 30 seconds.'));},30000);
    client.once('error',error=>{clearTimeout(timeout);reject(error);});
    client.once('exit',code=>{clearTimeout(timeout);if(code===0)resolve(stdout.trim());else reject(Error(stdout+'\n'+stderr+'\n'+diagnostics));});
  });
  console.log(output);
} finally { server.kill(); }
