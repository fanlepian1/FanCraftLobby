import {spawn,execFileSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,writeFileSync,readFileSync,appendFileSync,existsSync,copyFileSync,renameSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {createServer} from 'node:net';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
const release='1.0.1';
const dist=resolve('build/distributions'),jar=dist+'/FanCraftLobby-'+release+'.jar';
mkdirSync('cache/ops17',{recursive:true});
const cwd=mkdtempSync(resolve('cache/ops17/check-'));
console.log(cwd);
const path=f=>join(cwd,f),read=f=>readFileSync(path(f),'utf8'),write=(f,v)=>writeFileSync(path(f),v);
const children=[];
function start(label,params){
  const child=spawn('java',['-XX:+UseSerialGC','-XX:ActiveProcessorCount=2','-Xmx160m',...params],{cwd,windowsHide:true});
  children.push(child);
  child.output='';
  for(const io of [child.stdout,child.stderr]){
    io.setEncoding('utf8');
    io.on('data',s=>{child.output+=s;appendFileSync(path(label+'.log'),s)});
  }
  child.send=line=>child.stdin.write(line+'\n');
  child.wait=async(re,mark=0)=>{
    for(let i=0;i<360 && child.exitCode===null;i++){
      const found=child.output.slice(mark).match(re);
      if(found) return found[0];
      await sleep(75);
    }
    throw Error(label+' missing '+re+' '+child.output.slice(-420));
  };
  return child;
}
const socket=createServer();
await new Promise(ok=>socket.listen(0,'127.0.0.1',ok));
const port=socket.address().port;
await new Promise(ok=>socket.close(ok));
execFileSync('java',['-jar',jar,'--init'],{cwd});
write('configs/network.yml','config-version: 1\nport: '+port+'\n');
const cli=(...args)=>execFileSync('java',['-jar',jar,...args],{cwd,encoding:'utf8',stdio:'pipe'});
const security='configs/security.yml', permissions='configs/permissions.yml';
write('config.yml','config-version: 1\nserver-id: custom\n');
assert.match(cli('--plan'),/changes=\[config.yml\]/);
assert.match(cli('--repair'),/previous=[0-9a-f]{32}/);
assert.match(cli('--plan'),/changes=\[\]/);
assert.match(cli('--doctor','--local'),/DOCTOR OK/);
assert.match(cli('--doctor'),/missing-forwarding-secret/);
const sdk=process.argv[2]??'works/ops17/template/build/libs/WelcomeStats-1.0.0.jar';
copyFileSync(sdk,path('extensions/WelcomeStats-1.0.0.jar'));
const fixture=path('classes');
mkdirSync(fixture);
execFileSync('javac',['-proc:none','-cp',jar,'-d',fixture,'works/ops17/Observer.java']);
write('classes/fclextension.yml','name: Observer\nversion: 1.0.0\napi-version: "0.17"\nmain: fixture.Observer\ndependencies: [WelcomeStats]\n');
execFileSync('jar',['cf',path('extensions/Observer.jar'),'-C',fixture,'.']);
write(security,read(security).replace('[]','[Observer, WelcomeStats]'));
const base=read(permissions);
const enabled=base.replace('default-permissions: []','default-permissions: [fcl.ops.inspect, example.stats]');
write(permissions,enabled);
const audit=()=>read('logs/audit.log');
async function waitAudit(re){
  for(let i=0;i<60;i++){if(re.test(audit())) return;await sleep(100)}
  assert.match(audit(),re);
}
console.log('PASS dry run, config repair and offline doctor');
try{
  const server=start('server',['-jar',jar,'--local']);
  const command=async(line,re)=>{
    const mark=server.output.length;
    server.send('fcl '+line);
    return server.wait(re,mark);
  };
  await server.wait(/READY FanCraft/);
  assert.match(server.output,/OBSERVER READY/);
  await command('extensions',/WelcomeStats\[.*services=\[joins\]/);
  await command('health',/HEALTH (OK|WARN)/);
  const client=start('client',['-cp',resolve('build/poc/lib/*'),'cn.fancraft.bench.Load',String(port),'--features']);
  client.send('1');
  await server.wait(/JOIN count=1/);
  await sleep(600);
  await command('timings',/TIMINGS rollingTicks=[1-9]\d* p95Ms=.* p99Ms=.* over40=.* over50=.* npcInputMaxMs=.* hologramMaxMs=.* displayMaxMs=.* secondMaxMs=/);
  await command('sample',/SAMPLE windowNanos=\d+ ticks=\d+ npcInputMaxMs=.* secondMaxMs=.* histogram=/);
  client.send('act 0 fcl ops health');
  await waitAudit(/op=health result=ok/);
  write(permissions,base);
  await command('reload changed',/RELOAD OK scope=changed changed=\[permissions\]/);
  await server.wait(/PUBLISHED \[permissions\]/);
  // Keep the permission assertion independent of the default 150 ms command cooldown.
  await sleep(250);
  client.send('act 0 fcl ops check');
  await waitAudit(/op=check result=denied/);
  await command('reload rollback',/memory-only/);
  await command('config diff',/DIFF changed=\[permissions\]/);
  write(permissions,enabled);
  await command('reload changed',/changed=\[\]/);
  const chat='modules/chat/config.yml';
  write(chat,read(chat)+'\n# veto\n');
  await command('reload changed',/REJECTED .*Observer/);
  await command('config diff',/DIFF changed=\[chat\]/);
  assert.doesNotMatch(server.output,/PUBLISHED \[chat\]|private-test-value|UNEXPECTED LISTENER/);
  console.log('PASS SDK events, service graph, permission revocation, rollback and veto');
  const backup=(await command('db backup',/DB BACKUP id=[0-9a-f]{32}/)).split('=')[1];
  await command('db list',new RegExp(backup));
  await command('db verify '+backup,/DB VERIFIED schema=1 players=1/);
  await command('db check',/DB OK schema=1 players=1/);
  assert.throws(()=>cli('--db-restore',backup,'--local'));
  const report=(await command('diagnostics export',/REPORT [^\r\n]+/)).slice(7).trim();
  assert.match(read(report),/drift=\[modules\/chat\/config.yml\]/);
  assert.doesNotMatch(read(report),/FclProbe0|private-test-value/);
  client.stdin.end();
  server.send('stop');
  await server.wait(/STOPPED/);
  assert.match(server.output,/OBSERVER STOPPING[\s\S]*OBSERVER CLOSE/);
  await sleep(1200);
  assert.match(read('logs/warnings.log'),/REJECTED/);
  assert.match(audit(),/op=db-backup result=ok/);
  assert.throws(()=>cli('--db-verify',backup));
  assert.match(cli('--db-restore',backup,'--local'),/DB RESTORED previous=/);
  assert.match(cli('--db-check','--local'),/DB OK schema=1 players=1/);
  console.log('PASS online SQLite snapshot, mode and lock isolation, restore, reports and logs');
}finally{
  for(const child of children) if(child.exitCode===null) child.kill();
}
