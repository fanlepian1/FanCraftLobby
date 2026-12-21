// Validate repeated, serial trials. Never promote an offline benchmark to a release sign-off.
import {evaluate} from './report.mjs';
import {readFileSync} from 'node:fs';
import {resolve} from 'node:path';
import {fileURLToPath} from 'node:url';

const keys=['version','jarSHA256','clientSHA256','scene','map','java','flags','protocol','platform','kernel',
  'cpu','gc','view','warmup','seconds','auth','extensions','xdb','dynamic','guiAnimation','workload',
  'travel','messaging','playerWorkload','displayWorkload','engineWorkload'];
export function gate(reports) {
  const issues=[],caveats=new Set(),runs=[];
  if(reports.length<2) issues.push('need at least two independent trials');
  let reference,previousEnd=-Infinity;
  for(const [i,r] of [...reports].sort((a,b)=>Date.parse(a.meta.start)-Date.parse(b.meta.start)).entries()) {
    const m=r.meta;
    const problems=evaluate(r).issues;
    const idle=r.idle?.last,recovered=r.cooldown?.last;
    if(!idle || !recovered || ['listeners','scenePins','sceneParts','sceneCreated','entities','chunks']
        .some(k=>!Number.isInteger(idle[k]) || recovered[k]!==idle[k])) problems.push('cooldown baseline mismatch');
    if(r.rejoin?.last?.online!==50 || r.rejoin?.last?.boards!==50) problems.push('rejoin failed');
    if(!m.dynamic || !m.guiAnimation || m.seconds<60 || !['GSit','IP2Region'].every(x=>m.extensions?.includes(x)))
      problems.push('require 60s+ dynamic full workload');
    if(keys.some(k=>m[k]===undefined || (m[k]===null && k!=='xdb')) || ![m.jarSHA256,m.clientSHA256].every(x=>/^[a-f0-9]{64}$/.test(x))
      || !m.scene?.includes('digest=')) problems.push('missing fingerprint');
    reference??=m;
    for(const key of keys) if(JSON.stringify(m[key])!==JSON.stringify(reference[key])) problems.push('different '+key);
    const start=Date.parse(m.start),end=Date.parse(m.end);
    if(!(start>=previousEnd && end>=start+m.seconds*1000)) problems.push('invalid, duplicated or overlapping trial');
    previousEnd=end;
    issues.push(...problems.map(p=>'run '+(i+1)+': '+p));
    for(const note of r.notes) caveats.add(note);
    runs.push({start:m.start,p99UpperMs:r.steady?.tick?.p99UpperMs,peakMiB:r.allStagesPeakMiB});
  }
  return {localPassed:!issues.length,issues,caveats:[...caveats],runs};
}

if(process.argv[1] && resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  const result=gate(process.argv.slice(2).map(file=>JSON.parse(readFileSync(file,'utf8'))));
  console.log(JSON.stringify(result,null,2));
  if(!result.localPassed) process.exitCode=1;
}
