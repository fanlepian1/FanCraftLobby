import {parseSample,summarize} from './report.mjs';
import {sandbox,stage,official,jar,cp,client,java,sha} from './setup.mjs';
import {spawn,execFileSync} from 'node:child_process';
import {appendFileSync,readFileSync} from 'node:fs';
import {createServer} from 'node:net';
import {createInterface} from 'node:readline';
import {once} from 'node:events';
import {setTimeout as sleep} from 'node:timers/promises';
import {parseArgs} from 'node:util';
import os from 'node:os';
import assert from 'node:assert/strict';


const str={type:'string'};
const {values:o}=parseArgs({options:{seconds:str,warmup:str,view:str,gc:str,map:str,spawn:str,
  fixture:str,strict:{type:'boolean'},profile:{type:'boolean'},dynamic:{type:'boolean'},soak:{type:'boolean'},bare:{type:'boolean'}}});
const number=(arg,def,min,max)=>{
  const n=Number(arg??def);
  assert(Number.isInteger(n)&&n>=min&&n<=max,'expected '+min+'..'+max);
  return n;
};
assert(!(o.soak&&o.seconds),'--soak fixes measurement at 24 h');
assert(!(o.map&&o.fixture) && Boolean(o.map)===Boolean(o.spawn),'--map requires --spawn=x,y,z');
const seconds=o.soak?86400:number(o.seconds,60,20,86400);
const warmup=number(o.warmup,seconds>=1800?120:8,5,1800);
const view=number(o.view,3,3,5),gc=o.gc??'A';
assert(['A','B','C'].includes(gc));
const flags=['-XX:ActiveProcessorCount=4','-Xms64m',gc==='A'?'-Xmx160m':'-Xmx192m',
  gc==='C'?'-XX:+UseG1GC':'-XX:+UseSerialGC','-XX:TieredStopAtLevel=1','-XX:CICompilerCount=2','-Xss512k',
  '-Xlog:gc:file=gc.log:uptimemillis,level,tags:filecount=0'];
if(o.profile) flags.push('-XX:StartFlightRecording=settings=profile,filename=server.jfr,maxsize=96m,dumponexit=true');
const env=sandbox(),{path,read,write,cli,cwd}=env;
console.log(cwd);
const begin=performance.now();
stage(env,o.map??o.fixture,o.spawn?.split(',').map(Number));
if(o.dynamic){
  const [x,y,z]=o.spawn?.split(',').map(Number)??[8.5,65,8.5];
  const areas=Array.from({length:100},(_,i)=>{
    const a=x+(i%10-5)*6,b=z+(Math.floor(i/10)-5)*6;
    return '  zone'+i+': {min: ['+a+','+(y-2)+','+b+'], max: ['+(a+5.9)+','+(y+4)+','+(b+5.9)+']}';
  });
  write('modules/region/config.yml','config-version: 1\nregions:\n'+areas.join('\n')+'\n');
  write('modules/travel/config.yml','config-version: 1\nbossbar: {frames: ["Welcome %player_name%", "Zone %region%"], interval: 1s}\n');
  write('modules/announcement/config.yml',`config-version: 1
interval: 3s
rotation: [news, stats, title, reminder]
messages:
  - {id: news, text: "Welcome %player_name%"}
  - {id: stats, type: bossbar, text: "Online %server_online%", duration: 2s}
  - {id: title, type: title, text: "FanCraft", duration: 1s}
  - {id: reminder, type: actionbar, text: "Select a server"}
`);
  write('configs/permissions.yml',`config-version: 1
administrators: []
default-permissions: []
groups:
  member: {allow: [fcl.cosmetic.star]}
  supporter: {weight: 20, inherits: [member], prefix: "VIP "}
default-groups: [supporter]
titles:
  star: {text: "Star ", permission: fcl.cosmetic.star}
`);
  write('modules/shared/flow.yml',`config-version: 1
derived:
  opened: {op: coalesce, args: [{read: var_session_windows}, 0]}
  next_window: {op: add, args: [{read: calc_opened}, 1]}
conditions:
  fcl:condition/live: {type: compare, key: server_online, op: ge, value: 1}
actions:
  fcl:action/first_join:
    - {type: preference, key: badge, value: star}
    - {type: preference, key: sounds, value: "off"}
    - "message:%welcome%"
  fcl:action/window:
    condition: fcl:condition/live
    steps:
      - {type: set, key: session.windows, value: {read: calc_next_window}, ttl: 5m}
      - {type: call, group: fcl:action/track, with: {read: var_session_windows}}
  fcl:action/track:
    - {type: require, condition: {type: compare, key: argument, op: gt, value: 0}}
    - {type: add, key: global.windows, value: 1}
items:
  fcl:item/window:
    extends: fcl:item/home
    lore: ["Opened %calc_opened%"]
`);
  const menu='modules/menu/config.yml';
  write(menu,read(menu).replace(/    rows: 6/g,
    '    rows: 6\n    on-open: fcl:action/window\n    fill: {item: fcl:item/window, frames: [fcl:item/visibility], refresh: 1s}'));
  const labels='staging/test/modules/hologram/config.yml';
  write(labels,read(labels).replace(/    lines: \["FanCraft (\d+)".*/g,(_,id)=>`    personal: true
    lines:
      - {frames: ["FanCraft ${id}", "Welcome ${id}"], refresh: 1s}
      - "Online %server_online%"
      - "Hello %player_title%%player_name% · %player_group%"
      - ${+id<2?'{text: "%rank_name% %rank_value%", rank: {source: visits}}':'"Max %server_max%"'}`));
  const file='staging/test/modules/npc/config.yml';
  write(file,read(file).replace(/    type: mannequin/g,
    '    type: mannequin\n    range: 16\n    look: viewer\n    glow: gold\n    equipment: {main-hand: compass}\n    poses: [wave, stand, sneak, stand]')
    .replace(/    type: villager/g,'    type: villager\n    look: nearest\n    range: 16'));
}
const xdb=o.bare?null:official(env);
const socket=createServer();
socket.listen(0,'127.0.0.1');
await once(socket,'listening');
const port=socket.address().port;
await new Promise(ok=>socket.close(ok));
write('configs/network.yml','config-version: 1\nport: '+port+'\n');
write('configs/performance.yml',read('configs/performance.yml').replace('chunk-view-distance: 3','chunk-view-distance: '+view));
const world=cli('--world-apply','test');
assert.match(world,/WORLD OK .*npc=25 holograms=20 menus=5/);
const meta={profile:!!o.profile,dynamic:!!o.dynamic,version:'0.18.0',jarSHA256:sha(jar),clientSHA256:sha(client),
  start:new Date().toISOString(),platform:process.platform,kernel:os.release(),cpu:os.cpus()[0]?.model,
  availableProcessors:os.availableParallelism(),totalMemory:os.totalmem(),gc,view,seconds,warmup,flags,
  java:execFileSync(java,['--version'],{encoding:'utf8'}).split(/\r?\n/)[0],auth:'local loopback',protocol:'1.21.11',
  map:o.map?'external copy':'replacement fixture',scene:world.trim().split(' source=').pop(),
  preflightMs:Math.round(performance.now()-begin),extensions:o.bare?[]:['GSit','IP2Region'],xdb,
  travel:o.dynamic?'100 indexed cuboids, per-player animated BossBar':null,
  messaging:o.dynamic?'10 chats/s, mentions, 4 rotating outputs every 3 s':null,
  playerWorkload:o.dynamic?'inherited group, first join, persistent badge and sounds preference':null,
  displayWorkload:o.dynamic?'20 animated, 20 personal, 2 visits ranking lines':null,guiAnimation:!!o.dynamic, engineWorkload:o.dynamic?'menu open, condition, session TTL, derived count, parameterized call, global add':null, workload:'15 mannequin + 10 villager, 20x4 holograms, 5x54 menus, 5 hotbar, 10 scoreboard lines and dynamic Tab'};
if(process.platform==='linux') meta.os=readFileSync('/etc/os-release','utf8').match(/^PRETTY_NAME=(.+)$/m)?.[1];
function save(){write('run.json',JSON.stringify(meta,null,2)+'\n')}
save();

const children=[];
let interrupted=false;
process.on('SIGINT',()=>{interrupted=true});
process.on('SIGTERM',()=>{interrupted=true});
function launch(name,args) {
  const child=spawn(java,args,{cwd,windowsHide:true});
  children.push(child);
  child.done=once(child,'exit').then(([code])=>code);
  child.stdin.on('error',()=>{});
  child.send=text=>child.stdin.write(text+'\n');
  let tail=[],lines=0;
  child.last=()=>lines;
  for(const stream of [child.stdout,child.stderr]) createInterface({input:stream}).on('line',line=>{
    tail.push({n:++lines,line});
    if(tail.length>100) tail.shift();
    if(line.startsWith('CLIENT ')) {
      const [online,errors,rx,tx,chunks]=line.substring(7).split(',').map(Number);
      child.stats={online,errors,rx,tx,chunks,time:Date.now()};
    } else if(!line.includes(' - SAMPLE ')) appendFileSync(path(name+'.log'),line+'\n');
  });
  child.wait=async(re,after=0,ms=30000)=>{
    const end=performance.now()+ms;
    while(!interrupted && child.exitCode===null && performance.now()<end){
      const hit=tail.find(e=>e.n>after && re.test(e.line));
      if(hit) return hit.line;
      await sleep(15);
    }
    throw Error(name+' stopped or timeout waiting for '+re+' '+tail.slice(-2).map(e=>e.line).join('\n').slice(-400));
  };
  return child;
}
function host(){
  const info={freeBytes:os.freemem(),load1:os.loadavg()[0]};
  if(process.platform==='linux'){
    const mem=readFileSync('/proc/meminfo','utf8');
    for(const key of ['MemAvailable','SwapFree']) info[key]=Number(mem.match(new RegExp(key+': +([0-9]+)'))?.[1])*1024;
  }
  return info;
}
const boot=performance.now();
const server=launch('server',[...flags,'-jar',jar,'--local']);
let bots;
async function sample(phase,target,spread=false) {
  const mark=server.last();
  server.send('fcl sample');
  const line=await server.wait(/SAMPLE windowNanos=/,mark,10000);
  const metrics=parseSample(line);
  const row={time:Date.now(),phase,target,spread,metrics,client:bots?.stats,host:host()};
  appendFileSync(path('samples.jsonl'),JSON.stringify(row)+'\n');
  assert(metrics.ready && metrics.dbHealthy && metrics.failed===0 && metrics.extErrors===0 && metrics.isolated===0,'unhealthy sample');
  assert((metrics.workingSetBytes??metrics.rssBytes)>0 && metrics.windowNanos>0,'missing process metrics');
  assert(!bots?.stats?.errors && (!bots?.stats || row.time-bots.stats.time<6000),'client error or stalled');
  return metrics;
}
async function hold(phase,target,period) {
  const start=performance.now();
  let spread=false,elapsed=0;
  const first=await sample(phase+'-start',target);
  let last=first;
  for(let i=1;elapsed<period*1000;i++) {
    if(o.dynamic && phase==='steady') bots.send('chat '+i);
    const next=phase==='steady' && (i-1)%120>=25 && (i-1)%120<55 && i<=period-20;
    if(next!==spread){bots.send(next?'spread':'gather');spread=next}
    await sleep(Math.max(1,start+i*1000-performance.now()));
    last=await sample(phase,target,spread);
    elapsed+=last.windowNanos/1e6;
    assert.equal(last.online,target);
    assert.equal(last.engineUsers,target);
    if (i%60===0) console.log('progress',phase,i,'seconds',last.online,'online');
  }
  console.log(phase,target,Math.round(elapsed/1000),'seconds',last.clicks,'clicks');
  if(phase==='steady') for(const key of ['clicks','hotbarUses','npcClicks']) assert(last[key]>first[key],key+' did not advance');
  if(phase==='steady' && o.dynamic) assert(last.chats>first.chats && last.notices>first.notices);
  return last;
}
async function population(n) {
  const mark=bots.last();
  bots.send(n);
  const started=performance.now();
  while(performance.now()-started<40000){
    const m=await sample('transition',n);
    if(m.online===n && m.engineUsers===n && bots.stats?.online===n && bots.last()>mark) return;
    await sleep(975);
  }
  throw Error('population failed '+n);
}
try {
  const ready=await server.wait(/READY FanCraftLobby .*auth=LOCAL-TEST/,0,120000);
  meta.bootMs=Math.round(performance.now()-boot);
  meta.protocolId=Number(ready.match(/protocol=(\d+)/)?.[1]);
  save();
  await hold('idle',0,3);
  bots=launch('client',['--enable-native-access=ALL-UNNAMED','-Xmx256m','-XX:ActiveProcessorCount=4','-cp',cp,
    'cn.fancraft.bench.Load',String(port),'--acceptance']);
  for(const n of [10,20,30,50]) {
    await population(n);
    await hold(n===50?'warmup':'ramp',n,n===50?warmup:3);
  }
  const steady=await hold('steady',50,seconds);
  if(o.dynamic) { assert(steady.npcTurns>0 && steady.npcFrames>0);assert.equal(steady.badges,50); }
  await population(30);
  await population(50);
  const rejoined=await hold('rejoin',50,4);
  if(o.dynamic) assert.equal(rejoined.badges,50);
  await population(0);
  const end=await hold('cooldown',0,18);
  assert.equal(end.menus,0);assert.equal(end.pending,0);assert.equal(end.boards,0);assert.equal(end.holoViews,0);assert.equal(end.badges,0);
  bots.stdin.end();
  server.send('stop');
  for(const child of children) assert.equal(await Promise.race([child.done,sleep(20000,-1,{ref:false})]),0);
  const verified=cli('--world-check');
  assert(verified.includes(meta.scene),'map fingerprint changed');
  meta.complete=true;
} finally {
  for(const child of children.reverse()) if(child.exitCode===null) {
    if(child===server) child.send('stop');
    child.stdin.end();
    if(await Promise.race([child.done,sleep(10000,-1,{ref:false})])===-1) child.kill();
  }
  meta.end=new Date().toISOString();
  save();
  if(meta.complete) {
    const report=await summarize(cwd);
    console.log('Workload complete',report.steady.memory,report.steady.tick);
    console.log('Local budget',report.localBudget,'Caveats',report.notes);
    if(o.strict && !report.localBudget.passed) process.exitCode=1;
  }
}
