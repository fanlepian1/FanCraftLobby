// Only publish performance counters. Keep the machine, map, accounts, paths and original logs private.
import {readFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
import assert from 'node:assert/strict';
import {gate} from '../acceptance/gate.mjs';
import {evaluate} from '../acceptance/report.mjs';

const [first,repeat,steady]=process.argv.slice(2).map(f=>JSON.parse(readFileSync(f,'utf8')));
const check=gate([first,repeat]);
assert(check.localPassed,JSON.stringify(check.issues));
const sha=path=>createHash('sha256').update(readFileSync(path)).digest('hex');
const jarSHA256=sha('build/distributions/FanCraftLobby-1.0.0.jar'),clientSHA256=sha('build/poc/lib/load.jar');
assert(steady.meta.seconds>=1800);
const runs=[first,repeat,steady].map(r=>{
  const {meta,steady:w}=r;
  assert.equal(meta.version,'1.0.0');
  assert.equal(meta.platform,'linux');
  assert(meta.os.includes('Debian') && meta.map==='external copy' && meta.auth==='local loopback');
  assert.equal(meta.jarSHA256,jarSHA256);
  assert.equal(meta.clientSHA256,clientSHA256);
  for(const k of ['scene','flags','view','extensions','dynamic','guiAnimation','xdb','gc','java','platform','kernel','workload'])
    assert.deepEqual(meta[k],first.meta[k],k);
  const budget=evaluate(r);
  assert(budget.passed,JSON.stringify(budget.issues));
  for(const k of ['listeners','scenePins','sceneParts','sceneCreated','entities','chunks'])
    assert.equal(r.cooldown.last[k],r.idle.last[k],k);
  assert.equal(r.rejoin.last.online,50);
  const {clicks,npcClicks,hotbarUses,holoUpdates,chats,notices,gcCount,gcMs}=w.delta;
  const {npcInputMaxMs,hologramMaxMs,displayMaxMs,secondMaxMs}=w.peak;
  return {seconds:w.seconds,warmup:meta.warmup,samples:w.samples,tick:w.tick,steadyRssMiB:w.memory.maxMiB,
    allStagesPeakMiB:r.allStagesPeakMiB,meanCpuCores:w.meanCpuCores,actions:{clicks,npcClicks,hotbarUses,holoUpdates,chats,notices},
    callbacks:{npcInputMaxMs,hologramMaxMs,displayMaxMs,secondMaxMs},gcCount,gcMs,gcWholeRun:r.gcWholeRun,
    badSamples:r.badSamples,peakPressure:r.peakPressure,recovered:true,notes:r.notes,
    quarters:[r.quarter1,r.quarter2,r.quarter3,r.quarter4].map(q=>({rssMedianMiB:q.memory.medianMiB,p99UpperMs:q.tick.p99UpperMs}))};
});
console.log(JSON.stringify({version:'1.0.0',jarSHA256,clientSHA256,os:'Debian 13',java:25,map:'converted private Anvil copy',
  players:50,auth:'local loopback',view:first.meta.view,gc:first.meta.gc,localPassed:true,runs},null,2));
