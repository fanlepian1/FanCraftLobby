// Isolated loopback-only dedicated servers. Requires an already accepted local EULA.
import {execFileSync,spawn} from 'node:child_process';
import {readFileSync,writeFileSync,copyFileSync,appendFileSync,mkdirSync,rmSync} from 'node:fs';
import {join,resolve,delimiter} from 'node:path';
import {randomBytes,createHash} from 'node:crypto';
import {createInterface} from 'node:readline';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
const root=resolve('cache/fabric'), dist=resolve('build/distributions');
const eula=readFileSync('cache/network/fabric/eula.txt','utf8');
assert.match(eula,/^eula=true\s*$/m);
const jar=join(dist,'FanCraftBridge-Fabric-0.17.0.jar'), host=join(dist,'FanCraftLobby-0.17.0.jar');
const hash=file=>createHash('sha256').update(readFileSync(file)).digest('hex');
const sha=hash(jar);
const matrix=JSON.parse(readFileSync(new URL('./versions.json',import.meta.url)));
const queue=process.argv.length>2?process.argv.slice(2):Object.keys(matrix);
assert(queue.every(v=>Object.hasOwn(matrix,v)));
assert(queue.length && new Set(queue).size===queue.length && queue.every(v=>/^\d+(\.\d+){1,2}$/.test(v)));
execFileSync('javac',['-proc:none','-cp',host,'-d',root,'works/fabric/Receiver.java']);
const token=randomBytes(32).toString('hex');
const env={...process.env,FCL_NODE_TOKEN:token};
const receiver=spawn('java',['-cp',[host,root].join(delimiter),'Receiver'],{env,cwd:root,windowsHide:true});
receiver.stderr.pipe(process.stderr);
let port;
const samples=new Map();
createInterface({input:receiver.stdout}).on('line',line=>{
  if(line.startsWith('READY ')) port=Number(line.slice(6));
  if(line.startsWith('BEAT ')){
    const [,node,beat]=line.split(' ');
    samples.set(node,JSON.parse(beat));
  }
});
async function wait(test,child,ms){
  for(let i=0;i<ms/200;i++){
    if(test())return;
    if(child.exitCode!==null)throw Error('Exited '+child.exitCode);
    await sleep(200);
  }
  throw Error('Timeout '+test);
}
async function run(v){
  const cwd=join(root,v), node='mc'+v.replaceAll('.','_');
  const fixture=JSON.parse(readFileSync(join(cwd,'fixture.json')));
  assert.equal(fixture.v,v);
  assert.equal(fixture.java,matrix[v].java);
  assert.equal(fixture.apiVersion,matrix[v].apiVersion);
  assert.equal(hash(join(cwd,'mods/api.jar')),matrix[v].sha256);
  const java=process.env['JAVA'+fixture.java+'_HOME']??'C:/Program Files/Zulu/zulu-'+fixture.java;
  const binary=join(java,'bin','java');
  const version=execFileSync(binary,['--version'],{encoding:'utf8'}).split(/\s+/)[1];
  assert.equal(Number(version.split('.')[0]),fixture.java);
  const marker=join(cwd,'config/fancraft/maintenance');
  mkdirSync(join(cwd,'config/fancraft'),{recursive:true});
  rmSync(marker,{force:true});
  writeFileSync(join(cwd,'eula.txt'),eula);
  writeFileSync(join(cwd,'server.properties'),[
    'server-ip=127.0.0.1','server-port=0','level-type=minecraft:flat','level-seed=100',
    'generator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:grass_block","height":3}]}',
    'generate-structures=false','view-distance=2','simulation-distance=3','spawn-protection=0',
    'white-list=false','pause-when-empty-seconds=-1','max-players=1','online-mode=true'].join('\n')+'\n');
  const mod=join(cwd,'mods/bridge.jar');
  copyFileSync(jar,mod);
  assert.equal(hash(mod),sha);
  const log=join(cwd,'test.log');
  writeFileSync(log,'');
  rmSync(join(cwd,'result.json'),{force:true});
  const child=spawn(binary,['-XX:ActiveProcessorCount=2','-XX:+UseSerialGC','-Xmx900m','-XX:TieredStopAtLevel=1',
    '-cp',fixture.classpath.join(delimiter),'net.fabricmc.loader.impl.launch.server.FabricServerLauncher','nogui'],
    {cwd,env:{...env,FCL_NODE_ID:node,FCL_CONTROL_URI:'ws://127.0.0.1:'+port},windowsHide:true});
  let output='';
  for(const io of [child.stdout,child.stderr]) io.on('data',s=>{output+=s;appendFileSync(log,s)});
  child.stdin.on('error',()=>{});
  try{
    await wait(()=>output.includes('Done (') && samples.has(node),child,120000);
    const first=samples.get(node);
    assert.equal(first.metrics.whitelist,false);
    assert.equal(first.maintenance,false);
    child.stdin.write('whitelist on\n');
    writeFileSync(marker,'test');
    await wait(()=>samples.get(node)?.metrics.whitelist && samples.get(node)?.maintenance,child,22000);
    const last=samples.get(node);
    assert(last.seq>first.seq);
    const {tps,mspt,heapMiB,uptimeSeconds,players,capacity,platform,heapLimitMiB}=last.metrics;
    assert(platform==='fabric' && players===0 && capacity>0 && heapLimitMiB>=heapMiB);
    assert(tps>0 && tps<=20 && mspt>0 && mspt<1000 && heapMiB>0 && uptimeSeconds>0);
    child.stdin.write('stop\n');
    await wait(()=>child.exitCode!==null,child,30000);
    assert.equal(child.exitCode,0);
    const tick=output.match(/FanCraftBridge MC .*? tick=(\w+)/)?.[1];
    assert(tick);
    const result={...fixture,classpath:undefined,sha,tick,tps,mspt,heapMiB,uptimeSeconds,players,capacity,platform,heapLimitMiB,whitelistChanged:true,maintenanceChanged:true};
    writeFileSync(join(cwd,'result.json'),JSON.stringify(result));
    console.log('PASS',v,fixture.java,tick,tps,mspt);
  }finally{
    if(child.exitCode===null) child.kill();
    rmSync(marker,{force:true});
  }
}
try{
  await wait(()=>port,receiver,12000);
  console.log('JAR',sha);
  await Promise.all(Array.from({length:4},async()=>{
    while(queue.length){
      const v=queue.shift();
      try{await run(v)}catch(e){console.error('FAIL',v,e.message);process.exitCode=1}
    }
  }));
}finally{receiver.stdin.end()}
