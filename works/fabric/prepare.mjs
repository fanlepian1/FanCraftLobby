// Download isolated server fixtures from Mojang and Fabric. No servers started here.
import {execFile} from 'node:child_process';
import {promisify} from 'node:util';
import {mkdirSync,readFileSync,existsSync,renameSync,writeFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
import {resolve} from 'node:path';
import assert from 'node:assert/strict';

const exec=promisify(execFile);
const root=resolve('cache/fabric');
mkdirSync(root,{recursive:true});
process.chdir(root);
const files=new Map();
function get(name,url,sha){
  if(!files.has(name)) files.set(name,(async()=>{
    if(!existsSync(name)){
      await exec('curl',['-fLsS','--retry','3','--retry-all-errors','--max-time','180',url,'-o',name+'.part']);
      if(sha) verify(name+'.part',sha);
      renameSync(name+'.part',name);
    }
    if(sha) verify(name,sha);
    return name;
  })());
  return files.get(name);
}
function verify(file,sha){
  assert.equal(createHash(sha.length===40?'sha1':'sha256').update(readFileSync(file)).digest('hex'),sha,file);
}
const json=file=>JSON.parse(readFileSync(file));
const repo='https://maven.fabricmc.net/';
const versions=json(await get('mojang.json','https://piston-meta.mojang.com/mc/game/version_manifest_v2.json')).versions;
const matrix=json(new URL('./versions.json',import.meta.url));
const loader='0.20.1';
async function prepare(v){
  const version=versions.find(x=>x.id===v && x.type==='release');
  assert(version,'Unknown release '+v);
  const dir=v+'/';
  mkdirSync(dir+'mods',{recursive:true});
  mkdirSync('libs',{recursive:true});
  const info=json(await get(dir+'version.json',version.url,version.sha1));
  const game=info.downloads.server;
  const {apiVersion,sha256,java}=matrix[v];
  assert.equal(java,info.javaVersion.majorVersion);
  const profile=json(await get(dir+'loader.json','https://meta.fabricmc.net/v2/versions/loader/'+v+'/'+loader+'/server/json'));
  const path='net/fabricmc/fabric-api/fabric-api/'+apiVersion+'/fabric-api-'+apiVersion+'.jar';
  const classpath=await Promise.all(profile.libraries.map(async lib=>{
    const [group,id,ver]=lib.name.split(':');
    const file=id+'-'+ver+'.jar';
    const url=repo+group.replaceAll('.','/')+'/'+id+'/'+ver+'/'+file;
    return '../'+await get('libs/'+file,url,lib.sha256??lib.sha1);
  }));
  await Promise.all([get(dir+'server.jar',game.url,game.sha1),get(dir+'mods/api.jar',repo+path,sha256)]);
  writeFileSync(dir+'fixture.json',JSON.stringify({v,loader,apiVersion,java:info.javaVersion.majorVersion,classpath}));
  console.log('Prepared',v,apiVersion,info.javaVersion.majorVersion);
}
const queue=process.argv.length>2?process.argv.slice(2):Object.keys(matrix);
assert(queue.every(v=>Object.hasOwn(matrix,v)) && new Set(queue).size===queue.length);
await Promise.all(Array.from({length:3},async()=>{
  while(queue.length){
    const v=queue.shift();
    try { await prepare(v); } catch(e){console.error(v,e.message);process.exitCode=1}
  }
}));
