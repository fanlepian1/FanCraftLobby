// Read one uninterrupted server log. Only publish numeric metrics and known protocol labels.
import {createReadStream} from 'node:fs';
import {createInterface} from 'node:readline';
import {fileURLToPath} from 'node:url';
import {resolve} from 'node:path';
import assert from 'node:assert/strict';
import {parseArgs} from 'node:util';
import {createGunzip} from 'node:zlib';
import {Window,parseSample,validateSample} from './report.mjs';

const prefix=/^(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}) \[FanCraftLobby\] INFO +\[main\] cn\.fancraft\.control - (.*)$/;
export async function audit(input){
  let best,active,previous,started,mode='unknown',metric,peak=0,count=0,gaps=0,invalid=0,unhealthy=0,missing=0,boots=0;
  function finish(){
    if(active && (!best || active.total>best.seconds)){
      best={...active.summary(),from:started,until:previous.time,auth:mode,metric};
    }
    active=null;
  }
  const full=m=>m.online===50 && m.engineUsers===50;
  for await(const line of input){
    const match=prefix.exec(line);
    if(!match) continue;
    const [,time,text]=match;
    if(text.startsWith('READY FanCraftLobby ')){
      finish();
      previous=null;
      boots++;
      mode=text.match(/ auth=(VELOCITY|LOCAL-TEST) /)?.[1]??'unknown';
      continue;
    }
    if(!text.startsWith('SAMPLE windowNanos=')) continue;
    const metrics=parseSample(text);
    const row={time,metrics};
    const kind=metrics.rssBytes?'rssBytes':'workingSetBytes';
    const seconds=metrics.windowNanos/1e9;
    const gap=previous?(Date.parse(time.replace(' ','T'))-Date.parse(previous.time.replace(' ','T')))/1000:0;
    try {
      assert(/ chunks=\d+$/.test(text) && Number.isFinite(gap));
      validateSample(metrics);
    } catch(error) {
      if(error.code!=='ERR_ASSERTION') throw error;
      finish();previous=null;invalid++;continue;
    }
    count++;
    peak=Math.max(peak,metrics[kind],metrics.samplePeakBytes??0);
    if(['pressure','failed','extErrors','isolated','cpuNanos','gcCount'].some(k=>!Number.isFinite(metrics[k]))) missing++;
    if(!metrics.ready || !metrics.dbHealthy || metrics.failed || metrics.extErrors || metrics.isolated || metrics.pressure) {
      finish();previous=null;unhealthy++;continue;
    }
    if(previous && (metric!==kind || seconds<.5 || seconds>2 || gap<.5 || gap>2 || Math.abs(seconds-gap)>.3
        || previous.metrics.cpuNanos>metrics.cpuNanos || previous.metrics.gcCount>metrics.gcCount)){
      finish();gaps++;
    } else if(previous && full(previous.metrics) && full(metrics)){
      if(!active){active=new Window(previous);started=previous.time}
      active.add(row);
    } else finish();
    previous=row;
    metric=kind;
  }
  finish();
  assert(count,'no complete fcl sample records');
  return {count,boots,gaps,invalid,unhealthy,missing,peakBytes:peak,longest50:best??null};
}
// Pass rotated files oldest first. Retain a single continuous window across rotations.
export async function* logLines(paths) {
  for(const path of paths){
    const source=createReadStream(path);
    const input=path.endsWith('.gz')?source.pipe(createGunzip()):source;
    if(input!==source) source.on('error',err=>input.destroy(err));
    try { yield* createInterface({input,crlfDelay:Infinity}); }
    finally { input.destroy();source.destroy(); }
  }
}
export function liveIssues(result,soak=false){
  const issues=[],w=result.longest50,t=w?.tick;
  if(result.boots!==1 || result.invalid || result.gaps || result.unhealthy || result.missing)
    issues.push('require one healthy uninterrupted boot with complete samples');
  if(w?.auth!=='VELOCITY' || w?.metric!=='rssBytes') issues.push('require Velocity and RSS samples');
  if(!(w?.seconds>=(soak?86400:1800))) issues.push('insufficient contiguous 50-player duration');
  if(!(t?.count>0 && t.tps>=19 && t.meanMs>0 && t.meanMs<=10 && t.p99UpperMs>0 && t.p99UpperMs<=40))
    issues.push('tick budget');
  if(!(result.peakBytes>0 && result.peakBytes<=380*1048576)) issues.push('memory budget');
  return issues;
}
if(process.argv[1] && resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  const {values,positionals}=parseArgs({allowPositionals:true,options:{strict:{type:'boolean'},soak:{type:'boolean'}}});
  assert(positionals.length,'usage: node audit.mjs [--strict|--soak] [archive.log.gz ...] lobby/logs/latest.log');
  const result=await audit(logLines(positionals));
  if(values.strict || values.soak){
    result.issues=liveIssues(result,values.soak);
    if(result.issues.length) process.exitCode=1;
  }
  console.log(JSON.stringify(result,null,2));
}
