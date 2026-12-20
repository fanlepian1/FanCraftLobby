import {existsSync,createReadStream,readFileSync,writeFileSync} from 'node:fs';
import {createInterface} from 'node:readline';
import {join,resolve} from 'node:path';
import {fileURLToPath} from 'node:url';
import assert from 'node:assert/strict';

const MiB=1048576;
const round=n=>Math.round(n*1000)/1000;
const percentile=(sorted,p)=>sorted[Math.ceil(sorted.length*p)-1];
const bytes=m=>m.rssBytes??m.workingSetBytes;
const lines=file=>createInterface({input:createReadStream(file),crlfDelay:Infinity});
export function parseSample(line){
  const metrics={};
  for (const [,k,v] of line.matchAll(/\b(\w+)=([^\s]*)/g)) {
    if(k==='histogram') metrics[k]=v;
    else if(k==='dbHealthy'||k==='ready') metrics[k]=v==='true';
    else if(v!==''&&Number.isFinite(+v)) metrics[k]=+v;
  }
  return metrics;
}
export class Window {
  values=[];
  buckets=Array(1001).fill(0);
  limits=[380*MiB,400000000].map(limit=>({limit,total:0,longest:0,current:0}));
  peak={};
  heapLow=Infinity;
  ticks=0; ms=0; total=0; max=0; longest=0;
  constructor(first){this.first=first}
  add(row) {
    const m=row.metrics,mem=bytes(m);
    assert(mem>0 && Number.isFinite(m.windowNanos) && m.windowNanos>0);
    const seconds=m.windowNanos/1e9;
    this.longest=Math.max(this.longest,seconds);
    this.total+=seconds;
    this.values.push(mem);
    if(m.heapBytes>0) this.heapLow=Math.min(this.heapLow,m.heapBytes);
    this.first??=row;
    this.last=row;
    this.ticks+=m.ticks;
    this.ms+=m.totalMs;
    this.max=Math.max(this.max,m.maxMs);
    let accounted=0;
    for(const [,slot,n] of m.histogram.matchAll(/(\d+):(\d+),/g)){
      assert(+slot<=1000);
      this.buckets[+slot]+=+n;
      accounted+=+n;
    }
    assert.equal(accounted,m.ticks,'missing tick counts');
    for(const threshold of this.limits) {
      if(mem>threshold.limit) {
        threshold.current+=seconds;
        threshold.total+=seconds;
        threshold.longest=Math.max(threshold.longest,threshold.current);
      } else threshold.current=0;
    }
    for(const key of ['heapBytes','committedBytes','metaBytes','directBytes','threads','queue','entities',
                      'chunks','pending','pressure','online','samplePeakBytes','menus','scenePins','listeners'])
      if(Number.isFinite(m[key])) this.peak[key]=Math.max(this.peak[key]??0,m[key]);
  }
  summary(){
    const sorted=this.values.sort((a,b)=>a-b);
    const ms=this.total*1000;
    let rank=Math.ceil(this.ticks*.99);
    const bucket=this.buckets.findIndex(count=>(rank-=count)<=0);
    const delta={};
    for(const key of ['gcCount','gcMs','regionVisits','transfers','launches','travelDenied','chats','chatBlocked','notices','noticeQueued','noticeDropped','holoUpdates','boardChanges','tabRows','tabHeaders','npcTurns','npcFrames','npcMoves','npcEvents','clicks','opens','npcClicks','hotbarUses','unloaded','actionsOk','denied','cancelled','failed','extErrors','rescues'])
      if(Number.isFinite(this.last.metrics[key])) delta[key]=this.last.metrics[key]-this.first.metrics[key];
    const cpu=this.last.metrics.cpuNanos-this.first.metrics.cpuNanos;
    const io={};
    if(this.first.client && this.last.client)
      for(const key of ['rx','tx','chunks']) io[key]=this.last.client[key]-this.first.client[key];
    const last=Object.fromEntries(['online','boards','queue','pending','menus','listeners','entities','chunks','sceneParts',
        'scenePins','sceneCreated','threads','heapBytes','committedBytes','metaBytes','directBytes'].map(k=>[k,this.last.metrics[k]]));
    return {last,seconds:round(this.total),samples:sorted.length,longestInterval:round(this.longest),peak:this.peak,delta,heapLowBytes:this.heapLow,
      meanCpuCores:this.first.metrics.cpuNanos>=0?round(cpu/(ms*1e6)):null,clientDeltas:io,
      memory:{medianMiB:round(percentile(sorted,.5)/MiB),p95MiB:round(percentile(sorted,.95)/MiB),
        maxMiB:round(sorted.at(-1)/MiB),lastMiB:round(bytes(this.last.metrics)/MiB),
        above:this.limits.map(t=>({bytes:t.limit,estimatedSeconds:round(t.total),longestSeconds:round(t.longest)}))},
      tick:{count:this.ticks,tps:round(this.ticks/this.total),meanMs:this.ticks?round(this.ms/this.ticks):null,
        p99UpperMs:this.ticks?bucket===1000?Math.ceil(this.max*1000)/1000:bucket/10:null,maxMs:round(this.max)}};
  }
}

export async function summarize(dir) {
  const meta=JSON.parse(readFileSync(join(dir,'run.json'),'utf8'));
  const groups=new Map();
  let previous,minFree=Infinity,swapFirst,swapLast,steadyTime=0,badSamples=0,peakBytes=0,peakPressure=0,maxGap=0;
  for await(const line of lines(join(dir,'samples.jsonl'))) {
    const row=JSON.parse(line),m=row.metrics;
    const {phase,target}=row;
    minFree=Math.min(minFree,row.host.MemAvailable??row.host.freeBytes);
    swapFirst??=row.host.SwapFree;
    swapLast=row.host.SwapFree;
    peakBytes=Math.max(peakBytes,bytes(m),m.samplePeakBytes??0);
    peakPressure=Math.max(peakPressure,m.pressure);
    if(!m.ready || !m.dbHealthy || m.failed || m.extErrors || m.isolated || row.client?.errors) badSamples++;
    if(!phase.endsWith('-start')){
      const key=phase==='ramp'?phase+target:phase;
      const add=name=>{
        if(!groups.has(name)) groups.set(name,new Window(previous));
        groups.get(name).add(row);
      };
      if(phase==='steady'){
        assert.equal(m.online,50);
        assert.equal(m.engineUsers,50);
        assert.equal(m.boards,50);
        assert.equal(m.sceneCreated,105);
        const index=Math.min(3,Math.floor(steadyTime*4/meta.seconds));
        add('quarter'+(index+1));
        steadyTime+=m.windowNanos/1e9;
        maxGap=Math.max(maxGap,m.windowNanos/1e9);
      }
      if(phase!=='transition') add(key);
    }
    previous=row;
  }
  const windows=Object.fromEntries([...groups].map(([k,w])=>[k,w.summary()]));
  const steady=windows.steady;
  assert(steady,'no steady samples');
  const pauses=[];
  let full=0,firstAfterMiB,lastAfterMiB;
  for await(const line of lines(join(dir,existsSync(join(dir,'gc.log'))?'gc.log':'gc.log.txt'))){
    const match=line.match(/Pause .*? ([0-9.]+)ms$/);
    if(match){
      pauses.push(+match[1]);
      if(line.includes('Pause Full')) full++;
      const after=line.match(/->(\d+)M\(/);
      if(after) {lastAfterMiB=+after[1];firstAfterMiB??=lastAfterMiB}
    }
  }
  pauses.sort((a,b)=>a-b);
  const notes=[];
  if(!meta.complete || steadyTime<meta.seconds || badSamples || !windows.cooldown) notes.push('incomplete or unhealthy');
  if(windows.cooldown){
    const end=windows.cooldown.last;
    if(end.online || end.pending || end.menus || end.boards || end.queue || end.entities!==105 || end.chunks!==9)
      notes.push('inspect residual resources after cooldown');
  }
  if(maxGap>2) notes.push('sample gap >2s');
  if(steadyTime<1800) notes.push('short run <30min');
  if(steadyTime<86400) notes.push('soak <24h');
  if(meta.platform!=='linux'||!meta.os?.includes('Debian')) notes.push('not Debian');
  if(meta.map!=='external copy') notes.push('substitute map');
  if(meta.auth==='local loopback') notes.push('offline clients');
  if(peakPressure) notes.push('pressure degradation');
  if(steady.memory.above.some(t=>t.estimatedSeconds>0)) notes.push('memory excursion');
  if(!steady.tick.count || steady.tick.p99UpperMs>40 || steady.tick.meanMs>10 || steady.tick.tps<19)
    notes.push('tick budget');
  if(!pauses.length) notes.push('no GC pauses recorded');
  if(['clicks','npcClicks','hotbarUses'].some(k=>!steady.delta[k])) notes.push('no interaction');
  const report={meta,notes,badSamples,peakPressure,allStagesPeakMiB:round(peakBytes/MiB),
    minHostAvailableMiB:round(minFree/MiB),swapFirst,swapLast,
    gcWholeRun:{full,firstAfterMiB,lastAfterMiB,pauses:pauses.length,p99Ms:percentile(pauses,.99)??null,maxMs:pauses.at(-1)??null},
    ...windows};
  writeFileSync(join(dir,'report.json'),JSON.stringify(report,null,2)+'\n');
  return report;
}
if(process.argv[1] && resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  const result=await summarize(resolve(process.argv[2]));
  console.log(result.notes,result.steady);
}
