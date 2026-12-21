import {version as projectVersion} from '../version.mjs';
import {spawn,execFileSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,writeFileSync,readFileSync,appendFileSync,existsSync,copyFileSync,renameSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {createServer} from 'node:net';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
const release=process.argv.includes('--current')?projectVersion:process.argv.includes('--v100')?'1.0.0':process.argv.includes('--v18')?'0.18.0':process.argv.includes('--v17')?'0.17.0':process.argv.includes('--v16')?'0.16.0':process.argv.includes('--v15')?'0.15.0':process.argv.includes('--v14')?'0.14.0':process.argv.includes('--v13')?'0.13.0':process.argv.includes('--v12')?'0.12.0':process.argv.includes('--v11')?'0.11.0':process.argv.includes('--v101')?'0.10.1':process.argv.includes('--v10')?'0.10.0':process.argv.includes('--v09')?'0.9.0':process.argv.includes('--v08')?'0.8.0':'0.7.0';
const dist=resolve('build/distributions'),jar=dist+'/FanCraftLobby-'+release+'.jar';
mkdirSync('cache/governance',{recursive:true});
const cwd=mkdtempSync(resolve('cache/governance/check-'));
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
    for(let i=0;i<120 && child.exitCode===null;i++){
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
const security='configs/security.yml', permissions='configs/permissions.yml';
const legacy='config-version: 1 # keep this comment\nsecret-env: FCL_FORWARDING_SECRET\n';
write(security,legacy);
const cli=(arg)=>execFileSync('java',['-jar',jar,arg],{cwd,encoding:'utf8'});
assert.match(cli('--check'),/CONFIG OK/);
assert.equal(read(security),legacy);
assert.match(cli('--migrate'),/previous=[0-9a-f]{32}/);
assert.match(cli('--migrate'),/unchanged/);
assert.match(read(security),/version: 2 # keep this comment/);
write(security,read(security).replace('[]','[BaseProbe, Broken, Dependent, Healthy, Missing, CycleA, CycleB]'));
write(permissions,read(permissions).replace('default-permissions: []','default-permissions: [fcl.probe]'));
const commandFile='modules/command/config.yml';
write(commandFile,read(commandFile)+'    permission: fcl.probe\n');
const fixture=path('classes');
mkdirSync(fixture);
execFileSync('javac',['-proc:none','-cp',jar,'-d',fixture,'works/governance/Probe.java']);
for (const [name,deps] of Object.entries({BaseProbe:[],Broken:[],Dependent:['BaseProbe'],Healthy:[],Missing:['Absent'],CycleA:['CycleB'],CycleB:['CycleA'],Unlisted:[]})){
  write('classes/fclextension.yml','name: '+name+'\nversion: 1.0.0\napi-version: "0.7"\nmain: fixture.Probe\ndependencies: ['+deps.join(',')+']\n');
  execFileSync('jar',['cf',path('extensions/'+name+'.jar'),'-C',fixture,'.']);
}
console.log('PASS migration, backup, read-only check');
try{
  const server=start('server',['-jar',jar,'--local']);
  const consoleCmd=async(line,re)=>{
    const mark=server.output.length;
    server.send('fcl '+line);
    return server.wait(re,mark);
  };
  const stats=()=>consoleCmd('diagnostics',/DIAGNOSTICS [^\r\n]+chunks=\d+/);
  const reload=(scope='')=>consoleCmd('reload '+scope,/RELOAD OK [^\r\n]+/);
  await server.wait(/READY FanCraft/);
  assert.match(server.output,/SERVICE OK/);
  assert.doesNotMatch(server.output,/UNEXPECTED|fixture-private-value/);
  assert.match(server.output,/RELEASE Broken/);
  assert.match(await stats(),/extensions=3 .*Broken=startup/);
  const client=start('client',['-cp',resolve('build/poc/lib/*'),'cn.fancraft.bench.Load',String(port),'--features']);
  const act=async(cmd)=>{client.send('act 0 '+cmd);await sleep(300)};
  client.send('1');
  await client.wait(/CLIENT 1,0,/);
  await sleep(300);
  await act('restrictedprobe');
  assert.match(server.output,/PERMITTED/);
  await act('menu');
  const before=await stats();
  assert.match(before,/menus=1/);
  const npc='modules/npc/config.yml', menu='modules/menu/config.yml', chat='modules/chat/config.yml';
  const good=read(npc), validMenu=read(menu), validChat=read(chat);
  const id=(await consoleCmd('config backup',/BACKUP OK id=[a-f0-9]{32}/)).split('=')[1];
  write(menu,'malformed: [');
  write(chat,validChat.replace('mode: local','mode: "off"'));
  assert.match(await reload('chat'),/changed=\[chat\]/);
  await consoleCmd('reload',/REJECTED/);
  assert.match(await stats(),/menus=1/);
  write(menu,validMenu);
  await consoleCmd('config restore '+id+' chat',/RESTORE OK/);
  assert.equal(read(chat),validChat);
  await consoleCmd('config diff',/DIFF changed=\[chat\] restart=false/);
  await reload();
  assert.match(await stats(),/menus=1/);
  console.log('PASS scoped reload, unchanged menu, rejected full reload and explicit restore');
  write(menu,validMenu.replace('选择子服','选择游戏'));
  await consoleCmd('reload menu main',/REJECTED/);
  await reload('menu servers');
  assert.match(await stats(),/menus=1/);
  write(menu,validMenu);
  await reload('menu servers');
  assert.match(await stats(),/menus=1/);
  console.log('PASS single menu selection preserves unrelated open window');
  const count=20;
  for(let i=0;i<count;i++) {
    write(npc,good.replace('大厅向导','向导 '+i).replace('8.5, 65, 11.5',i%2?'8.5, 65, 11.5':'24.5, 65, 11.5'));
    await reload('npc');
    write(npc,good.replace('fcl:action/main','fcl:action/missing'));
    await consoleCmd('reload npc',/REJECTED/);
    const line=await stats();
    assert.match(line,new RegExp('sceneParts=3 sceneCreated='+(6+i)+' scenePins='+(i%2?1:2)+' '));
    assert.match(line,/ routes=2 /);
    if(['0.9.0','0.10.0','0.10.1','0.11.0','0.12.0','0.13.0','0.14.0','0.15.0','0.16.0','0.17.0','0.18.0','1.0.0',projectVersion].includes(release)) assert.match(line,/ npcTurns=0 npcEvents=0 npcMoves=0 npcFrames=0 /);
    assert.match(line,/menus=1 .*listeners=3 entities=6 /);
  }
  write(npc,good);
  await reload('npc');
  console.log('PASS 20 valid and 20 invalid NPC reloads, stable entity, listener and pin counts');
  const cmd=read(commandFile);
  write(commandFile,cmd.replace('name: servers','name: tripprobe'));
  await consoleCmd('reload command',/REJECTED/);
  write(commandFile,cmd);
  client.send('hub pause');
  await sleep(400);
  await act('listservers');
  assert.match(await stats(),/customCommands=1 .*menus=1/);
  client.send('hub pause');
  await sleep(400);
  write(permissions,read(permissions).replace('[fcl.probe]','[]'));
  await reload('permissions');
  const mark=server.output.length;
  await act('restrictedprobe');
  await act('LISTSERVERS');
  assert.doesNotMatch(server.output.slice(mark),/PERMITTED/);
  assert.match(await stats(),/customCommands=1 .*menus=0/);
  console.log('PASS live permission revocation for extension and route alias, command collision rollback');
  for(let i=0;i<3;i++) await act('tripprobe');
  await server.wait(/BaseProbe isolated/);
  assert.match(server.output,/CLOSE Dependent[\s\S]*RELEASE Dependent[\s\S]*CLOSE BaseProbe[\s\S]*RELEASE BaseProbe/);
  const retired=server.output.length;
  await act('rollbackprobe');
  await server.wait(/HEARTBEAT Healthy/,retired);
  await sleep(1200);
  assert.doesNotMatch(server.output.slice(retired),/HEARTBEAT BaseProbe/);
  assert.match(server.output,/HEALTHY/);
  assert.match(await stats(),/extensions=1 extErrors=3 isolated=3/);
  assert.doesNotMatch(server.output,/fixture-private-value|UNEXPECTED/);
  console.log('PASS failing registration, service lookup, dependency isolation, reverse cleanup, logging');
  client.send('0');
  await sleep(300);
  server.send('stop');
  await server.wait(/STOPPED/);
} finally {
  for(const child of children) if(child.exitCode===null) child.kill();
}
