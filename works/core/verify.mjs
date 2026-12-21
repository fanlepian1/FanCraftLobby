import {version as projectVersion} from '../version.mjs';
// 在独立临时目录验证打包产物。仅管理本脚本创建的本机子进程。
import {spawn,spawnSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,readFileSync,writeFileSync,appendFileSync,existsSync,readdirSync} from 'node:fs';
import {join,resolve} from 'node:path';
import {createServer} from 'node:net';
import {once} from 'node:events';
import {setTimeout as delay} from 'node:timers/promises';
import {createHash,randomBytes} from 'node:crypto';
import {DatabaseSync} from 'node:sqlite';
import assert from 'node:assert/strict';

const java=process.env.JAVA_HOME?join(process.env.JAVA_HOME,'bin','java'):'java';
const engine=process.argv.includes('--engine');
const hub=process.argv.includes('--hub');
const scenario=hub?await import('../hub/scenario.mjs'):null;
const latest=process.argv.includes('--current');
const v100=latest||process.argv.includes('--v100');
const v18=v100||process.argv.includes('--v18');
const v17=v18||process.argv.includes('--v17');
const v16=v17||process.argv.includes('--v16');
const v15=v16||process.argv.includes('--v15');
const v14=v15||process.argv.includes('--v14');
const v13=v14||process.argv.includes('--v13');
const v12=v13||process.argv.includes('--v12');
const v11=v12||process.argv.includes('--v11');
const v101=v11||process.argv.includes('--v101');
const v10=v101||process.argv.includes('--v10');
const v09=v10||process.argv.includes('--v09');
const v08=v09||process.argv.includes('--v08');
const v07=v08||process.argv.includes('--v07');
const v06=v07||process.argv.includes('--v06');
const release=latest?projectVersion:v100?'1.0.0':v18?'0.18.0':v17?'0.17.0':v16?'0.16.0':v15?'0.15.0':v14?'0.14.0':v13?'0.13.0':v12?'0.12.0':v11?'0.11.0':v101?'0.10.1':v10?'0.10.0':v09?'0.9.0':v08?'0.8.0':v07?'0.7.0':'0.6.0';
const jar=resolve('build/distributions/FanCraftLobby-'+(v06?release:process.argv.includes('--v05')?'0.5.0':hub?'0.4.0':engine?'0.3.0':'0.2.0')+'.jar');
const cp=resolve('build/poc/lib/*');
const folder=v08?'cache/acceptance':v07?'cache/governance':v06?'cache/features':hub?'cache/hub':engine?'cache/engine':'cache/core';
mkdirSync(folder,{recursive:true});
const cwd=mkdtempSync(resolve(folder,'verify-'));
console.log(cwd);
const env={...process.env};
delete env.FCL_FORWARDING_SECRET;
const flags=['-Xms64m','-Xmx160m','-XX:+UseSerialGC','-XX:ActiveProcessorCount=4',
    '-XX:TieredStopAtLevel=1','-XX:CICompilerCount=2','-Xss512k','-jar',jar];
const path=file=>join(cwd,file);
const read=file=>readFileSync(path(file),'utf8');
const write=(file,data)=>writeFileSync(path(file),data);
const children=new Set();
function launch(label,args,extra={}) {
    const child=spawn(java,args,{cwd,env:{...env,...extra},windowsHide:true});
    children.add(child);
    child.finished=once(child,'exit').then(([code])=>{children.delete(child);return code});
    let output='',cursor=0;
    for (const s of [child.stdout,child.stderr]) {
        s.setEncoding('utf8');
        s.on('data',chunk=>{output+=chunk;appendFileSync(path(label+'.txt'),chunk)});
    }
    child.stdin.on('error',()=>{});
    child.send=s=>child.stdin.write(s+'\n');
    child.wait=async (re,ms=20000)=>{
        const until=Date.now()+ms;
        do {
            const m=re.exec(output.slice(cursor));
            if(m) {cursor+=m.index+m[0].length;return m[0]}
            if(child.exitCode!==null) break;
            await delay(40);
        } while(Date.now()<until);
        throw Error('Missing '+re+' in '+label+'\n'+output.slice(-1500));
    };
    child.finish=async expected=>{
        const code=await Promise.race([child.finished,delay(15000,'timeout',{ref:false})]);
        assert.equal(code,expected,output.slice(-1200));
    };
    return child;
}
function memory(diagnostics) {
    const value=diagnostics.match(/(?:rss|workingSet)Bytes=(\d+)/);
    if(['linux','win32'].includes(process.platform)) assert(value && Number(value[1])>0,diagnostics);
    return value?Number(value[1])/1048576:null;
}
const samples=[];
const socket=createServer();
socket.listen(0,'127.0.0.1');
await once(socket,'listening');
const port=socket.address().port;
socket.close();
const marker='data/local.running';
function rows(db) {
    const con=new DatabaseSync(path('data/'+db+'.db'),{readOnly:true});
    try { return con.prepare('select * from players order by name').all() }
    finally { con.close() }
}
try {
    await launch('init',[...flags,'--init']).finish(0);
    if(v06) {
        mkdirSync(path('extensions/FCL-IP2Region'),{recursive:true});
        for(const name of ['GSit','IP2Region']) write('extensions/FCL-'+name+'.jar',
            readFileSync('build/distributions/FCL-'+name+'-'+release+'.jar'));
        if(existsSync('cache/features/test.xdb')) write('extensions/FCL-IP2Region/ip2region_v4.xdb',readFileSync('cache/features/test.xdb'));
    }
    const map=hub?await scenario.prepare({read,write,path,launch,cp}):null;
    const network='configs/network.yml', messages='configs/messages.yml', storage='configs/storage.yml';
    write(network,read(network).replace('port: 25566','port: '+port));
    write(storage,read(storage).replace('checkpoint-seconds: 30','checkpoint-seconds: 5'));
    await launch('check',[...flags,'--check']).finish(0);
    assert.equal(read('check.txt').trim(),'CONFIG OK');
    await launch('no-secret',[...flags,'--safe']).finish(1);
    assert.match(read('no-secret.txt'),/FCL_FORWARDING_SECRET/);
    assert(!existsSync(path('data/fancraft.db')));
    const server=launch('server',[...flags,'--local']);
    await server.wait(/READY .*auth=LOCAL-TEST/);
    await launch('locked',[...flags,'--local']).finish(1);
    assert.match(read('locked.txt'),/运行目录已被占用/);
    const command=async (line,re)=>{server.send('fcl '+line);return server.wait(re)};
    await command('module disable monitor',/REJECTED .*status/);
    await command('module disable welcome',/welcome, state=STOPPED/);
    await command('module info status',/status, state=DEGRADED/);
    await command('module enable welcome',/welcome, state=RUNNING/);
    for(let i=0;i<20;i++) await command('module reload welcome',/welcome, state=RUNNING/);
    await command('diagnostics',/listeners=3/);
    const good=read(messages);
    write(messages,good+'\nwelcome: invalid\n');
    await command('reload',/REJECTED .*messages.yml/);
    write(messages,good.replace('欢迎','你好'));
    const boot=read(network);
    write(network,boot.replace('port: '+port,'port: '+(port===25566?25567:25566)));
    await command('reload',/REJECTED .*重启/);
    write(network,boot);
    await command('reload',/RELOAD OK/);
    await command('maintenance on',/maintenance=true/);
    await command('diagnostics',/ready=false maintenance=true/);
    await command('maintenance off',/maintenance=false/);
    console.log('PASS bootstrap / lock / dependencies / reload / maintenance');
    const load=['--enable-native-access=ALL-UNNAMED','-Xmx256m','-XX:ActiveProcessorCount=4',
        '-cp',cp,'cn.fancraft.bench.Load',String(port)];
    if(hub) load.push('--hub');
    const client=launch('clients',load);
    client.send('50');
    await client.wait(/CLIENT 50,0,/,35000);
    for(let i=0;i<(hub?20:12);i++) {
        if(i===3) client.send('spread');
        if(i===8) client.send('gather');
        await delay(1000);
        const diagnostics=await command('diagnostics',/DIAGNOSTICS [^\r\n]*chunks=\d+/);
        assert.match(diagnostics,/online=50 reserved=50 .*dbHealthy=true/);
        samples.push({time:Date.now(),residentMiB:memory(diagnostics),diagnostics});
    }
    await command('module info welcome',/welcome, state=RUNNING.*calls=50,/);
    const interactions=hub?await scenario.test({client,command,read,write,path}):null;
    if(engine) await (await import('../engine/scenario.mjs')).test({client,command,read,write,path});
    await command('diagnostics export',/REPORT .*\.txt/);
    const report=read('logs/reports/'+readdirSync(path('logs/reports'))[0]);
    assert.match(report,/online=50 reserved=50/);
    assert.match(report,/id=sessions, state=RUNNING/);
    assert.doesNotMatch(report,/FclProbe|SECRET/);
    assert.equal(rows('local-test').filter(r=>r.total_ms>0 && r.visits===1).length,50);
    client.send('0');
    await client.wait(/CLIENT 0,0,/);
    await delay(600);
    await command('diagnostics',/online=0 reserved=0 queue=0/);
    if(hub) await command('diagnostics',/engineUsers=0 pending=0 .*menus=0/);
    if(engine) await command('diagnostics',/engineUsers=0 pending=0/);
    client.send('1');
    await client.wait(/CLIENT 1,0,/);
    await delay(800);
    await command('diagnostics',/online=1 reserved=1 queue=0/);
    if(hub) await command('diagnostics',/engineUsers=1 .*hidden=1/);
    server.send('stop');
    await server.finish(0);
    client.stdin.end();
    await client.finish(0);
    assert(!existsSync(path(marker)));
    const saved=rows('local-test');
    assert.equal(saved.length,50);
    assert.equal(saved[0].visits,2);
    assert.equal(saved.filter(r=>r.total_ms>0).length,50);
    assert.match(read('server.txt'),/STOPPED .*listeners=0/);
    console.log('PASS 50 moving clients / checkpoint / rejoin / stop with active player');
    const crash=launch('crash',[...flags,'--local']);
    await crash.wait(/READY /);
    crash.send('fcl profile '+saved[0].uuid);
    await crash.wait(/FclProbe0, visits=2/);
    const active=launch('crash-client',load);
    active.send('1');
    await active.wait(/CLIENT 1,0,/);
    await delay(6000);
    const committed=rows('local-test');
    assert.equal(committed[0].visits,3);
    assert(committed[0].total_ms>saved[0].total_ms);
    crash.kill('SIGKILL');
    await crash.finished;
    active.stdin.end();
    await active.finish(0);
    assert(existsSync(path(marker)));
    const restart=launch('restart',[...flags,'--local','--safe']);
    await restart.wait(/RECOVERY OK/);
    await restart.wait(/READY .*safe=true .*listeners=0/);
    restart.send('fcl module enable welcome');
    await restart.wait(/REJECTED/);
    restart.send('stop');
    await restart.finish(0);
    assert.deepEqual(rows('local-test'),committed);
    if(engine) (await import('../engine/scenario.mjs')).checkVariables(path);
    assert(!existsSync(path(marker)));
    const secret=randomBytes(32).toString('hex');
    const proxy=launch('velocity',flags,{FCL_FORWARDING_SECRET:secret});
    await proxy.wait(/READY .*auth=VELOCITY/);
    proxy.send('stop');
    await proxy.finish(0);
    assert(!read('velocity.txt').includes(secret));
    assert.equal(rows('fancraft').length,0);
    if(hub) scenario.finish({map,path,read});
    console.log('PASS forced stop / recovery / safe mode / Velocity mode boot / DB isolation');
    const result={sha256:createHash('sha256').update(readFileSync(jar)).digest('hex'),
        platform:process.platform,java:spawnSync(java,['-version'],{encoding:'utf8'}).stderr.split('\n')[0],
        clients:50,profiles:saved.length,visits:saved.reduce((n,r)=>n+r.visits,0),
        visitsAfterRecovery:committed.reduce((n,r)=>n+r.visits,0),engine,hub,map,interactions,samples};
    write('result.json',JSON.stringify(result,null,2)+'\n');
    console.log('Peak sample (MiB)',Math.max(...samples.map(s=>s.residentMiB)));
} finally {
    for(const child of children) child.kill('SIGKILL');
}
