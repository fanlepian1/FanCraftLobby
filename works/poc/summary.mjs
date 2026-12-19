import {existsSync,readFileSync,writeFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {resolve,join} from 'node:path';

const MiB=2**20;
const round=n=>Math.round(n*1000)/1000;
const sum=xs=>xs.reduce((a,b)=>a+b,0);
const max=xs=>xs.reduce((a,b)=>Math.max(a,b),-Infinity);
const min=xs=>xs.reduce((a,b)=>Math.min(a,b),Infinity);
function quantile(xs,q){
    const sorted=xs.toSorted((a,b)=>a-b);
    return sorted[Math.max(0,Math.ceil(q*sorted.length)-1)];
}
function csv(source){
    const [header,...rows]=source.trim().split(/\r?\n/);
    const keys=header.split(',');
    return rows.map(line=>{
        const fields=line.split(',');
        if (fields.length!==keys.length)throw Error('incomplete sample: '+line);
        return Object.fromEntries(keys.map((key,i)=>[key,key==='stage'?fields[i]:
            key==='tickUs'?fields[i].split(';').filter(Boolean).map(Number):Number(fields[i])]));
    });
}
function exposure(rows,threshold){
    let total=0,streak=0,longest=0,samples=0;
    rows.forEach((r,i)=>{
        if(r.resident<=threshold){streak=0;return}
        const dt=i===0?0:(r.ms-rows[i-1].ms)/1000;
        total+=dt;streak+=dt;samples++;
        longest=Math.max(streak,longest);
    });
    return {samples,seconds:round(total),longest:round(longest)};
}
function summarize(rows,clients){
    const delta=(key,list=rows)=>list.at(-1)[key]-list[0][key];
    const ticks=rows.slice(1).flatMap(r=>r.tickUs);
    const sec=delta('ms')/1000;
    const rss=rows.map(r=>r.resident/MiB);
    const vals=k=>rows.map(r=>r[k]);
    const maxGap=max(rows.slice(1).map((r,i)=>r.ms-rows[i].ms))/1000;
    return {
        sec:round(sec),samples:rows.length,maxGap,
        minOnline:min(vals('online')),maxOnline:max(vals('online')),minMoving:min(vals('moving')),
        rssMedian:round(quantile(rss,.5)),rssP95:round(quantile(rss,.95)),rssPeak:round(max(rss)),
        rssLast:round(rss.at(-1)),over380MiB:exposure(rows,380*MiB),over400MB:exposure(rows,400e6),
        tps:round(ticks.length/sec),meanMspt:round(sum(ticks)/ticks.length/1000),
        p99Mspt:round(quantile(ticks,.99)/1000),maxMspt:round(max(ticks)/1000),
        moves:delta('moves'),opens:delta('opens'),pages:delta('pages'),picks:delta('picks'),
        joins:delta('joins'),peakChunks:max(vals('chunks')),peakEntities:max(vals('entities')),
        heapPeakMiB:round(max(vals('heap'))/MiB),committedPeakMiB:round(max(vals('committed'))/MiB),
        metaPeakMiB:round(max(vals('meta'))/MiB),directPoolPeakBytes:max(vals('direct')),
        platformThreadsPeak:max(vals('threads')),gc:delta('gc'),gcMs:delta('paused'),
        cpuCores:round(delta('cpuNs')/1e9/sec),
        ...(clients.length>1?{minReady:min(clients.map(c=>c.ready)),errors:max(clients.map(c=>c.errors)),
          downMiB:round(delta('rx',clients)/MiB),upMiB:round(delta('tx',clients)/MiB),
          deliveredChunks:delta('chunks',clients)}:{})
    };
}
const root=fileURLToPath(new URL('../../',import.meta.url));
for(const tag of process.argv.slice(2)){
    if(!/^[\w-]+$/.test(tag))throw Error('invalid tag');
    const dir=resolve(root,'cache/poc',tag);
    const read=file=>readFileSync(join(dir,file),'utf8');
    const run=JSON.parse(read('run.json'));
    const samples=csv(read('samples.csv')), clients=csv(read('client.csv'));
    const result={tag,metric:run.host==='win32'?'WorkingSet':'VmRSS',
        host:run.host,group:run.group,view:run.view,world:typeof run.map==='object'?'Anvil':run.map||'unrecorded',
        runPeakMiB:round(max(samples.map(s=>s.resident))/MiB),stages:{}};
    // 重登也会经过 warm50，按连续片段分别计算，避免跨过中间的长测窗口。
    for(let i=0;i<samples.length;){
        const stage=samples[i].stage;
        const start=i;
        while(i<samples.length && samples[i].stage===stage)i++;
        const rows=samples.slice(start,i);
        if(rows.length<2)continue;
        const key=stage in result.stages ? stage+'_'+start : stage;
        result.stages[key]=summarize(rows,clients.filter(s=>s.stage===stage &&
            s.ms>=rows[0].ms-1050 && s.ms<=rows.at(-1).ms+1050));
    }
    const s=result.stages.active50;
    const badLogs=['server.log','client.log'].some(f=>existsSync(join(dir,f)) &&
        / ERROR |OutOfMemoryError|Exception in thread/.test(read(f)));
    result.loadValid=!!(run.complete && !badLogs && s && s.sec>=Number(run.duration) && s.maxGap<3 &&
        s.minOnline===50 && s.maxOnline===50 && s.minReady===50 && s.minMoving===50 &&
        s.errors===0 && s.moves>s.sec*500 && s.opens>s.sec*3 && s.pages>s.sec*3 && s.picks>s.sec*3);
    result.fullWindow=result.loadValid && s.sec>=1800;
    result.belowTarget=result.loadValid && s.rssP95<=380;
    result.tickTarget=result.loadValid && s.tps>=19.8 && s.meanMspt<=10 && s.p99Mspt<=40;
    result.status=run.error||(!run.complete?'incomplete':!result.loadValid?'invalid load':
        !result.fullWindow?'short test':run.host==='win32'?'Windows proxy measurement':'Linux measurement');
    console.log(tag,result.status,s);
    writeFileSync(join(dir,'summary.json'),JSON.stringify(result,null,2)+'\n');
    if(!result.loadValid)process.exitCode=2;
}
