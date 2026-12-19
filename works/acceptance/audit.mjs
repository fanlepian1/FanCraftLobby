// Read one uninterrupted server log. Only publish numeric metrics and known protocol labels.
import {createReadStream} from 'node:fs';
import {createInterface} from 'node:readline';
import {fileURLToPath} from 'node:url';
import {resolve} from 'node:path';
import assert from 'node:assert/strict';
import {Window,parseSample} from './report.mjs';

const prefix=/^(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}) \[FanCraftLobby\] INFO +\[main\] cn\.fancraft\.control - (.*)$/;
export async function audit(input){
  let best,active,previous,started,mode='unknown',metric,peak=0,count=0,gaps=0,invalid=0,unhealthy=0;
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
      mode=text.match(/ auth=(VELOCITY|LOCAL-TEST) /)?.[1]??'unknown';
      continue;
    }
    if(!text.startsWith('SAMPLE windowNanos=')) continue;
    const metrics=parseSample(text);
    const row={time,metrics};
    const kind=metrics.rssBytes?'rssBytes':'workingSetBytes';
    const seconds=metrics.windowNanos/1e9;
    const gap=previous?(Date.parse(time.replace(' ','T'))-Date.parse(previous.time.replace(' ','T')))/1000:0;
    if(!text.match(/ chunks=\d+$/) || !(metrics[kind]>0) || !Number.isFinite(metrics.ticks)
        || !Number.isFinite(seconds) || !Number.isFinite(metrics.totalMs) || !Number.isFinite(metrics.maxMs)){
      finish();previous=null;invalid++;continue;
    }
    count++;
    peak=Math.max(peak,metrics[kind]);
    if(!metrics.ready || !metrics.dbHealthy) unhealthy++;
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
  return {count,gaps,invalid,unhealthy,peakBytes:peak,longest50:best??null};
}
if(process.argv[1] && resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  assert(process.argv.length===3,'usage: node audit.mjs lobby/logs/latest.log');
  const result=await audit(createInterface({input:createReadStream(process.argv[2]),crlfDelay:Infinity}));
  console.log(JSON.stringify(result,null,2));
}
