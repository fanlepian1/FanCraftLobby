import {version as projectVersion} from '../version.mjs';
import {spawn,execFileSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,writeFileSync,readFileSync,appendFileSync,existsSync,copyFileSync,renameSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {createServer} from 'node:net';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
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
const release=latest?projectVersion:v100?'1.0.0':v18?'0.18.0':v17?'0.17.0':v16?'0.16.0':v15?'0.15.0':v14?'0.14.0':v13?'0.13.0':v12?'0.12.0':v11?'0.11.0':v101?'0.10.1':v10?'0.10.0':v09?'0.9.0':v08?'0.8.0':v07?'0.7.0':'0.6.0';
const dist=resolve('build/distributions'),jar=dist+'/FanCraftLobby-'+release+'.jar';
mkdirSync('cache/features',{recursive:true});
const cwd=mkdtempSync(resolve('cache/features/social-'));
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
mkdirSync(path('extensions/FCL-IP2Region'),{recursive:true});
mkdirSync(path('extensions/FCL-GSit'),{recursive:true});
write('extensions/FCL-GSit/config.yml',readFileSync('extensions/gsit/src/main/resources/config.yml','utf8')
  .replace('chairs: []','chairs: [[9.5, 64, 8.5, 1, 90]]'));
for(const name of ['GSit','IP2Region']) copyFileSync(dist+'/FCL-'+name+'-'+release+'.jar',path('extensions/FCL-'+name+'.jar'));
const xdb='extensions/FCL-IP2Region/ip2region_v4.xdb';
const real=existsSync('cache/features/test.xdb');
if(real) copyFileSync('cache/features/test.xdb',path(xdb));
try {
  const server=start('server',['-jar',jar,'--local']);
  await server.wait(/READY FanCraft/);
  const client=start('client',['-cp',resolve('build/poc/lib/*'),'cn.fancraft.bench.Load',String(port),'--features']);
  const diag=async(re)=>{
    const mark=server.output.length;
    server.send('fcl diagnostics');
    const line=await server.wait(/DIAGNOSTICS [^\r\n]+chunks=\d+/,mark);
    assert.match(line,re);
    return line;
  };
  const act=async(cmd,index=0,ms=350)=>{client.send('act '+index+' '+cmd);await sleep(ms)};
  const reload=async(re=/RELOAD OK/)=>{
    const mark=server.output.length;
    server.send('fcl reload');
    await server.wait(re,mark);
    await sleep(400);
  };
  client.send('3');
  await client.wait(/CLIENT 3,0,/);
  await client.wait(/PACKET ScoreboardObjectivePacket/);
  await client.wait(/PACKET PlayerListHeaderAndFooterPacket/);
  const first=await diag(/extensions=2 .*boards=3/);
  assert.match(first,real?/xdb=ready/:/xdb=unavailable/);
  if(real){
    renameSync(path(xdb),path(xdb+'.good'));
    await reload();
    await diag(/xdb=retained/);
    renameSync(path(xdb+'.good'),path(xdb));
    await reload();
    await diag(/xdb=ready/);
    console.log('PASS offline XDB reload and fallback');
  }
  await act('scoreboard');
  await diag(/boards=2/);
  await act('say <red>hello');
  await act('say <red>hello');
  await diag(/chats=1 chatBlocked=1/);
  console.log('PASS scoreboard, Tab, chat');
  for(const pose of ['sit','lay','crawl','spin']){
    await act(pose);
    await diag(pose==='sit'?/poses=1 chairs=1/:/poses=1 chairs=0/);
    await act('shift');
    await diag(/poses=0 chairs=0/);
  }
  await client.wait(/PACKET SetPassengersPacket/);
  await act('seat');
  await act('seat',1);
  await diag(/poses=1 chairs=1/);
  await act('shift');
  await diag(/poses=0 chairs=0/);
  console.log('PASS bound seat and occupied seat rejection');
  await act('ride FclProbe1');
  await diag(/rideRequests=1/);
  await act('ride accept',1);
  await diag(/poses=1 .*rideRequests=0/);
  await act('ride FclProbe0',2);
  await act('ride accept');
  await diag(/poses=2/);
  await act('shift',1);
  await diag(/poses=0/);
  await act('sit');
  await act('spawn');
  await diag(/poses=0 chairs=0/);
  console.log('PASS poses, passenger packets, consent, three-player stack, shift and teleport cleanup');
  await act('hub');
  await act('move',0,1450);
  await diag(/customCommands=0/);
  await act('lobby',0,1300);
  await diag(/customCommands=1/);
  const commands='modules/command/config.yml',time='modules/time/config.yml',chat='modules/chat/config.yml';
  const old=read(commands);
  write(commands,old.replace('name: hub','name: menu'));
  await reload(/REJECTED/);
  write(commands,old.replace('name: servers','name: games')+
    '  - name: testplayer\n    argument: player\n    action: fcl:action/main\n    cooldown-ms: 100\n    delay-ms: 0\n    condition: {type: compare, key: player_visits, op: ge, value: 1}\n');
  write(time,read(time).replace('fixed\ntimezone','real\ntimezone').replace('weather: clear','weather: rain'));
  write(chat,read(chat).replace('mode: local','mode: proxy'));
  const offset=client.output.length;
  await reload();
  await client.wait(/PACKET ChangeGameStatePacket/,offset);
  await client.wait(/PACKET TimeUpdatePacket/,offset);
  await act('say proxy');
  await act('servers');
  await diag(/chats=1 .*customCommands=1/);
  await act('testplayer missing');
  await diag(/customCommands=1 .*menus=0/);
  await act('games');
  await diag(/customCommands=2 .*menus=1/);
  await act('testplayer FclProbe2');
  await diag(/customCommands=3 .*menus=1/);
  console.log('PASS delayed command, movement cancellation, typed player, condition, reload, weather/time, proxy takeover');
  client.send('hub pause');
  await sleep(450);
  await act('sit');
  await diag(/poses=1/);
  client.send('0');
  await client.wait(/CLIENT 0,0,/,offset);
  await sleep(600);
  await diag(/poses=0 chairs=0 .*boards=0 engineUsers=0/);
  const last=client.output.length;
  client.send('1');
  await client.wait(/CLIENT 1,0,/,last);
  await sleep(600);
  await diag(/boards=0 engineUsers=1/);
  assert.doesNotMatch(server.output,/ERROR|Exception/);
  console.log('PASS disconnect cleanup and persistent preference');
  client.send('0');
  await sleep(400);
  server.send('stop');
  await server.wait(/STOPPED/);
} finally {
  for(const c of children) if(c.exitCode===null) c.kill();
}
