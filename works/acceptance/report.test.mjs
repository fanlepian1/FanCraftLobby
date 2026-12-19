import test from 'node:test';
import assert from 'node:assert/strict';
import {Window} from './report.mjs';
import {audit} from './audit.mjs';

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
