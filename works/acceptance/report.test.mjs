import test from 'node:test';
import assert from 'node:assert/strict';
import {gate} from './gate.mjs';
import {Window,evaluate} from './report.mjs';
import {mkdtempSync,writeFileSync,rmSync,mkdirSync} from 'node:fs';
import {gzipSync} from 'node:zlib';
import {audit,logLines,liveIssues} from './audit.mjs';

test('live log does not merge different boots, gaps, or truncated lines',async()=>{
  const prefix=s=>'2026-12-19 10:00:0'+s+'.000 [FanCraftLobby] INFO  [main] cn.fancraft.control - ';
  const sample=s=>prefix(s)+'SAMPLE windowNanos=1000000000 ticks=20 totalMs=20 maxMs=1 histogram=10:20, '+
      'ready=true dbHealthy=true online=50 engineUsers=50 rssBytes=200 gcCount=0 cpuNanos=12 chunks=9';
  const result=await audit([prefix(0)+'READY FanCraftLobby 0.8.0 Dev id=private auth=VELOCITY safe=false',
    sample(0),sample(1),sample(2),sample(5),sample(6),sample(7).slice(0,-8),
    prefix(8)+'READY FanCraftLobby 0.8.0 Dev id=private auth=LOCAL-TEST safe=false',sample(8),sample(9)]);
  assert.equal(result.longest50.seconds,2);
  assert.equal(result.longest50.auth,'VELOCITY');
  assert.equal(result.gaps,1);
  assert.equal(result.invalid,1);
  assert(!JSON.stringify(result).includes('private'));
});

function row(mem,seconds=1,histogram='2:99,401:1,'){
  return {metrics:{rssBytes:mem,windowNanos:seconds*1e9,ticks:100,totalMs:59.9,maxMs:40.1,histogram}};
}
test('decimal and binary budgets, contiguous intervals and cold recovery',()=>{
  const w=new Window();
  for(const [mem,s] of [[380*1048576,1],[400000000,2],[400000001,1.25],[398000000,1],[415000000,.75]])
    w.add(row(mem,s));
  const r=w.summary();
  assert.equal(r.seconds,6);
  assert.deepEqual(r.memory.above.map(t=>[t.estimatedSeconds,t.longestSeconds]),[[4,3.25],[2,1.25]]);
  assert.equal(r.memory.p95MiB,r.memory.maxMiB);
  assert.equal(r.tick.p99UpperMs,.2);
});
test('percentile combines individual ticks and handles overflow bucket',()=>{
  const w=new Window();
  w.add(row(1));
  const slow=row(1,1,'2:97,1000:3,');
  slow.metrics.maxMs=123.04;
  w.add(slow);
  assert.equal(w.summary().tick.p99UpperMs,123.04);
});
test('rejects missing process data or omitted ticks',()=>{
  assert.throws(()=>new Window().add(row(0)));
  assert.throws(()=>new Window().add(row(1,1,'2:99,')));
});
test('Windows uses working set, empty tick window is not zero latency',()=>{
  const w=new Window(),r=row(undefined,1,'');
  Object.assign(r.metrics,{workingSetBytes:1048576,ticks:0,totalMs:0,maxMs:0});
  w.add(r);
  assert.equal(w.summary().memory.medianMiB,1);
  assert.equal(w.summary().tick.p99UpperMs,null);
});

test('tick thresholds are strict and stage maxima are per window',()=>{
  const w=new Window();
  const r=row(1,1,'10:93,400:2,401:1,500:2,501:2,');
  Object.assign(r.metrics,{maxMs:50.1,totalMs:413.3,hologramMaxMs:8});
  w.add(r);
  assert.deepEqual(w.summary().tick,{count:100,tps:100,meanMs:4.133,p95UpperMs:40,p99UpperMs:50.1,
    maxMs:50.1,over40:5,over50:2});
  assert.equal(w.summary().peak.hologramMaxMs,8);
  for(const bad of ['2:100,broken','1001:100,','-2:100,','2:100,3:0,'])
    assert.throws(()=>new Window().add(row(1,1,bad)));
});

function trial(i){
  const meta={start:new Date(i*120000).toISOString(),end:new Date(i*120000+90000).toISOString(),
    version:'test',jarSHA256:'a'.repeat(64),clientSHA256:'b'.repeat(64),scene:'digest=abc',map:'fixture',
    java:'25',flags:[],protocol:'test',platform:'linux',kernel:'x',cpu:'x',gc:'A',view:3,warmup:8,seconds:60,
    auth:'local loopback',extensions:['GSit','IP2Region'],xdb:'x',dynamic:true,guiAnimation:true,workload:'full',
    travel:'x',messaging:'x',playerWorkload:'x',displayWorkload:'x',engineWorkload:'x',complete:true};
  return {meta,notes:['offline clients'],badSamples:0,peakPressure:0,gcWholeRun:{pauses:1},allStagesPeakMiB:380,
    steady:{last:{online:50,boards:50},samples:60,longestInterval:1,seconds:60,memory:{maxMiB:380},
      tick:{count:1140,tps:19,meanMs:10,p99UpperMs:40},delta:{clicks:1,npcClicks:1,hotbarUses:1,
        chats:1,notices:1,npcTurns:1,npcFrames:1,holoUpdates:1,boardChanges:1,tabRows:1}},
    idle:{last:{listeners:3,scenePins:5,sceneParts:45,sceneCreated:105,entities:105,chunks:9}},
    rejoin:{last:{online:50,boards:50}},
    cooldown:{last:{online:0,pending:0,menus:0,boards:0,queue:0,listeners:3,scenePins:5,sceneParts:45,
      sceneCreated:105,entities:105,chunks:9}}};
}
test('local gate retains caveats and rejects mismatched, duplicate or incomplete runs',()=>{
  const a=trial(0),b=trial(1);
  assert.equal(gate([b,a]).localPassed,true);
  assert.deepEqual(gate([a,b]).caveats,['offline clients']);
  assert(!gate([a]).localPassed);
  assert(!gate([a,a]).localPassed);
  for(const change of [r=>r.meta.scene='digest=other',r=>r.meta.flags=['changed'],r=>r.meta.profile=true,
    r=>r.meta.complete=false,r=>r.badSamples++,r=>r.steady.tick.p99UpperMs=40.1,r=>r.steady.tick.meanMs=null,
    r=>r.steady.tick.tps=18.99,r=>r.steady.delta.holoUpdates=0,r=>r.cooldown.last.queue++,
    r=>r.allStagesPeakMiB=380.001,r=>r.peakPressure++,r=>r.cooldown.last.listeners++,
    r=>r.rejoin.last.online--,r=>r.notes.push('unexpected')]){
    const other=trial(1);
    change(other);
    assert(!gate([a,other]).localPassed,String(change));
  }
  assert(evaluate(a).passed);
});

test('live RSS audit crosses gzip rotations and requires one uninterrupted healthy run',async t=>{
  mkdirSync('cache/acceptance',{recursive:true});
  const dir=mkdtempSync('cache/acceptance/log-test-');
  t.after(()=>rmSync(dir,{recursive:true,force:true}));
  const prefix=i=>new Date(Date.UTC(2026,11,1,12,0,i)).toISOString().slice(0,23).replace('T',' ')+
    ' [FanCraftLobby] INFO  [main] cn.fancraft.control - ';
  const ready=prefix(0)+'READY FanCraftLobby 0.18.0 Dev id=private auth=VELOCITY safe=false';
  const rows=Array.from({length:1801},(_,i)=>prefix(i)+'SAMPLE windowNanos=1000000000 ticks=20 totalMs=20 maxMs=1 histogram=10:20, '+
    'ready=true dbHealthy=true online=50 engineUsers=50 pressure=0 failed=0 isolated=0 extErrors=0 rssBytes=200 gcCount=0 cpuNanos=12 chunks=9');
  const files=[dir+'/older.log.gz',dir+'/latest.log'];
  writeFileSync(files[0],gzipSync([ready,...rows.slice(0,900)].join('\n')+'\n'));
  writeFileSync(files[1],rows.slice(900).join('\n'));
  const r=await audit(logLines(files));
  assert.equal(r.longest50.seconds,1800);
  assert.deepEqual(liveIssues(r),[]);
  assert(liveIssues(r,true).length);
  assert(liveIssues({...r,peakBytes:400000001}).length);
  const broken=await audit([ready,rows[0],rows[1],rows[2].replace('10:20,','broken'),rows[3],
    rows[4].replace('pressure=0','pressure=1'),rows[5],rows[6]]);
  assert.equal(broken.invalid,1);
  assert.equal(broken.unhealthy,1);
  assert.equal(broken.longest50.seconds,1);
  assert(liveIssues(broken).length);
});
