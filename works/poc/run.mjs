import { spawn, spawnSync } from 'node:child_process';
import { createInterface } from 'node:readline';
import { appendFileSync, copyFileSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { setTimeout as sleep } from 'node:timers/promises';
import { resolve, join } from 'node:path';
import os from 'node:os';

process.chdir(fileURLToPath(new URL('../../', import.meta.url)));
const [group='A',view='3',duration='1800',tag=Date.now().toString(),mode='default']=process.argv.slice(2);
if(!['A','B','C'].includes(group)|| !['3','4','5'].includes(view) || !/^[\w-]+$/.test(tag)
    || !/^\d+$/.test(duration) || +duration<10 || !['default','compact'].includes(mode)) throw Error('arguments');
const port=Number(process.env.FCL_PORT||28351);
if(!Number.isInteger(port)||port<1024||port>65535)throw Error('FCL_PORT');
const dir=resolve('cache/poc',tag);
mkdirSync('cache/poc',{recursive:true});
mkdirSync(dir);
const log=(name,text)=>appendFileSync(join(dir,name),text+'\n');
const opts=['-Xms64m',group==='A'?'-Xmx160m':'-Xmx192m',group==='C'?'-XX:+UseG1GC':'-XX:+UseSerialGC',
    '-XX:ActiveProcessorCount=4','-Dminestom.chunk-view-distance='+view,'-Dminestom.entity-view-distance=2'];
if (mode==='compact') opts.push('-XX:TieredStopAtLevel=1','-XX:CICompilerCount=2','-Xss512k');
const hash=file=>createHash('sha256').update(readFileSync(file)).digest('hex');
const map={};
if(process.env.FCL_WORLD) {
    // RegionFile 可以按读写方式打开文件，只把隔离副本交给服务端。
    const snapshot=join(dir,'world'), region=join(snapshot,'region');
    mkdirSync(region,{recursive:true});
    const source=resolve(process.env.FCL_WORLD,'region');
    for(const name of readdirSync(source).filter(n=>/^r\.-?\d+\.-?\d+\.mca$/.test(n)).sort()) {
        const file=join(region,name);
        copyFileSync(join(source,name),file);
        map[name]=hash(file);
    }
    if(Object.keys(map).length===0)throw Error('No region/r.x.z.mca files');
    opts.push('-Dworld='+snapshot);
}
for (let axis of ['X','Y','Z']) if(process.env['FCL_'+axis]) {
    if(!/^-?\d+$/.test(process.env['FCL_'+axis])) throw Error('Invalid spawn '+axis);
    opts.push('-D'+axis.toLowerCase()+'='+process.env['FCL_'+axis]);
}
const java=process.env.JAVA_HOME?join(process.env.JAVA_HOME,'bin','java'):'java';
const version=spawnSync(java,['-version'],{encoding:'utf8'});
if(version.status!==0 || !version.stderr.includes('version "25'))throw Error('Set JAVA_HOME to JDK 25');
const libs=Object.fromEntries(readdirSync('build/poc/lib').filter(n=>n.endsWith('.jar')).map(n=>[n,hash(join('build/poc/lib',n))]));
const meta={group,view,duration,mode,opts,port,host:os.platform(),release:os.release(),cpu:os.cpus()[0].model,
            memory:os.totalmem(),java,jdk:version.stderr,libs,map:process.env.FCL_WORLD?map:'synthetic',started:new Date().toISOString()};
const save=()=>writeFileSync(join(dir,'run.json'),JSON.stringify(meta,null,2));
save();
log('samples.csv','stage,ms,resident,online,moving,moves,opens,pages,picks,joins,chunks,entities,heap,committed,meta,direct,threads,gc,paused,cpuNs,tickUs');
log('client.csv','stage,ms,ready,errors,rx,tx,chunks');
let stage='boot',ready=false,count=0,clientCount=0,err,done=false,last=Date.now(),sample;
function launch(name,flags,main) {
    const omit=name==='server'?'load.jar':'poc.jar';
    const cp=Object.keys(libs).filter(n=>n!==omit).map(n=>join('build/poc/lib',n)).join(process.platform==='win32'?';':':');
    const p=spawn(java,['--enable-native-access=ALL-UNNAMED',...flags,'-cp',cp,main,String(port)]);
    meta[name+'Pid']=p.pid; save();
    p.on('error',e=>{err=e});
    p.stdin.on('error',e=>{if(!done)err=e});
    p.on('exit',code=>{
        meta[name+'Exit']=code;
        if(!done||code!==0){
            err=Error(name+' exit '+code);meta.complete=false;meta.error=String(err);process.exitCode=1;
        }
        save();
    });
    for (const input of [p.stdout,p.stderr]) createInterface({input}).on('line',line=>{
        if(line.startsWith('SAMPLE ')) {
            log('samples.csv',stage+','+line.slice(7));
            sample=line.slice(7).split(',').map(Number);
            count=sample[2]; last=Date.now();
        } else if(line.startsWith('CLIENT ')) {
            log('client.csv',stage+','+Date.now()+','+line.slice(7));
            const [n,errors]=line.slice(7).split(',').map(Number);
            clientCount=n;
            if(errors>0) err=Error('client failures: '+errors);
        } else {
            log(name+'.log',line);
            if(line.startsWith('READY '))ready=true;
            if(line.includes(' ERROR '))err=Error('see '+name+'.log');
        }
    });
    return p;
}
const server=launch('server',opts,'cn.fancraft.lobby.Poc');
let client;
async function until(predicate,timeout=45000){
    const end=Date.now()+timeout;
    do {
        if(err)throw err;
        if(Date.now()>end || Date.now()-last>30000)throw Error('timeout '+stage+' connections '+count+'/'+clientCount);
        if(predicate())return;
        await sleep(200);
    } while(true);
}
async function phase(name,seconds) {
    stage=name;
    console.log(name, sample?.slice(1,9));
    const end=Date.now()+seconds*1000;
    await until(()=>Date.now()>=end,seconds*1000+5000);
}
async function players(n,seconds,label) {
    stage='ramp'+n;
    client.stdin.write(n+'\n');
    await until(()=>count===n&&clientCount===n);
    await phase('warm'+n,Math.min(30,Math.max(3,+duration/30)));
    await phase(label,seconds+(label==='active50'?3:0));
}
function stop(){
    if(done)return;
    done=true;
    client?.stdin.end();
    server.stdin.end('stop\n');
    setTimeout(()=>{for(const p of [server,client]) if(p && p.exitCode===null)p.kill()},10000).unref();
}
process.on('SIGINT',()=>{err=Error('interrupted');stop()});
try{
    await until(()=>ready);
    client=launch('client',['-Xmx384m','-XX:ActiveProcessorCount=4'],'cn.fancraft.bench.Load');
    const short=Math.min(30,Math.max(4,+duration/60));
    await phase('idle',short);
    for(const n of [10,20,30,50])await players(n,n===50?Number(duration):short,'active'+n);
    if(+duration>=60){
        client.stdin.write('spread\n');
        await phase('spread',30);
        client.stdin.write('gather\n');
        await phase('gather',35);
        await players(30,5,'leave');
        await players(50,15,'rejoin');
        await players(0,20,'cooldown');
    }
    meta.complete=true;
} catch(ex) {
    console.error(ex);meta.error=String(ex);process.exitCode=1;
} finally {stop();save()}
