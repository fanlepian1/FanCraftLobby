import {spawn,execFileSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,writeFileSync,readFileSync,appendFileSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {createServer} from 'node:net';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
const release='0.18.0';
const dist=resolve('build/distributions'),jar=dist+'/FanCraftLobby-'+release+'.jar';
mkdirSync('cache/travel',{recursive:true});
const cwd=mkdtempSync(resolve('cache/travel/probe-'));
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
    for(let i=0;i<240 && child.exitCode===null;i++){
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
write('configs/permissions.yml',`config-version: 1
administrators: []
default-permissions: [fcl.warp.edit, fcl.region.inspect, fcl.region.edit]
`);
const pathTravel='modules/travel/config.yml',region='modules/region/config.yml';
write(pathTravel,`config-version: 1
arrival: {mode: last}
cooldown: 250ms
warps:
  west: {position: [5.5,65,8.5]}
  denied: {position: [4.5,65,8.5], permission: fcl.secret}
bossbar: {frames: ["VIEW_IDLE_test", "VIEW_FRAME_test"], interval: 500ms}
`);
write('modules/shared/journey.yml',`config-version: 1
actions:
  fcl:action/enter: ["message:VIEW_ENTER_test %region%"]
  fcl:action/leave: ["message:VIEW_LEAVE_test"]
  fcl:action/west: ["warp:west"]
  fcl:action/here: ["message:VIEW_HERE_test %x%"]
`);
appendFileSync(path('modules/command/config.yml'),`  - {name: west, action: fcl:action/west, cooldown-ms: 50, delay-ms: 0}
  - {name: tour, action: fcl:action/here, subcommands: {west: fcl:action/west}, cooldown-ms: 50, delay-ms: 0}
  - {name: here, action: fcl:action/here, cooldown-ms: 50, delay-ms: 0}
`);
const areas=`config-version: 1
regions:
  east:
    type: cylinder
    center: [18.5, 64, 8.5]
    radius: 2
    height: 4
    enter: fcl:action/enter
    leave: fcl:action/leave
    bossbar: {frames: ["VIEW_AREA_test"], color: GREEN}
    portal: {type: warp, target: west, confirm: true, countdown: 1100ms, cooldown: 500ms}
  west:
    bossbar: {frames: ["VIEW_WEST_test"]}
    type: cuboid
    min: [4,64,7]
    max: [6,68,10]
    enter: fcl:action/enter
`;
write(region,areas);
execFileSync('java',['-jar',jar,'--check'],{cwd});
try {
  const server=start('server',['-jar',jar,'--local']);
  await server.wait(/READY FanCraft/);
  const client=start('client',['-cp',resolve('build/poc/lib/*'),'cn.fancraft.bench.Load',String(port),'--display']);
  client.send('1');
  await client.wait(/CLIENT 1,0,/);
  const act=async(msg,i=0)=>{client.send('act '+i+' '+msg);await sleep(390)};
  const pattern=(key,id)=>new RegExp('DISPLAY '+id+' [a-zA-Z]+ VIEW_'+key+'_');
  const expect=(key,id=0,mark=0)=>client.wait(pattern(key,id),mark);
  const diag=async()=>{
    const mark=server.output.length;
    server.send('fcl diagnostics');
    return await server.wait(/DIAGNOSTICS .+/,mark);
  };
  const transfers=async n=>assert.match(await diag(),new RegExp(' transfers='+n+' '));
  await expect('IDLE');await expect('FRAME');
  await act('warp denied');await transfers(0);
  await act('far');await expect('ENTER');await expect('AREA');
  await act('portal confirm');await act('near');await expect('LEAVE');
  await sleep(1100);await transfers(0);
  await act('far');await act('portal confirm');await sleep(1400);
  await transfers(1);
  await act('here');await client.wait(/VIEW_WEST_test/);
  await act('back');await transfers(1); // source was inside a portal
  await act('spawn');await transfers(2);
  await act('tour west');await transfers(3);
  await act('back');await transfers(4);
  console.log('PASS private warp, region hooks, animated bar, confirmation, cancellation, landing, action and back');
  await act('setwarp sample');
  await server.wait(/WARP EDIT .*op=setwarp/);
  await act('warp sample');await transfers(5);
  await act('delwarp sample confirm');
  await server.wait(/WARP EDIT .*op=delwarp/);
  await act('warp sample');await transfers(5);
  write(region,areas.replace('target: west','target: missing'));
  server.send('fcl reload region');await server.wait(/REJECTED/);
  write(region,areas.replace('confirm: true','confirm: false'));
  server.send('fcl reload region');await server.wait(/RELOAD OK scope=region/);
  await act('far');await sleep(1400);await transfers(6);
  const mark=client.output.length;
  client.send('0');await client.wait(/CLIENT 0,0,/,mark);await sleep(550);
  client.send('1');await client.wait(/CLIENT 1,0,/,mark);
  await sleep(800);await act('here');
  await client.wait(/VIEW_WEST_test/,mark);
  console.log('PASS in-game edits, invalid reload rollback, automatic portal, persistent last safe position');
  await act('fcl region pos1');await act('fcl region create sample');
  await server.wait(/REGION EDIT .*op=create/);
  await act('fcl region preview sample');await client.wait(/PACKET ParticlePacket/);
  await act('fcl region delete sample confirm');await server.wait(/REGION EDIT .*op=delete/);
  const motion='modules/movement/config.yml';
  write(motion,'config-version: 1\ndouble-jump: {enabled: true, cooldown: 2s}\n');
  server.send('fcl reload movement');await server.wait(/RELOAD OK scope=movement/);
  await sleep(300);await act('jump');await act('jump');
  assert.match(await diag(),/ launches=1 /);
  write(motion,'config-version: 1\npads: [{position: [8,64,8], cooldown: 3s}]\n');
  const moved=server.output.length;
  server.send('fcl reload movement');await server.wait(/RELOAD OK scope=movement/,moved);
  await sleep(2300);await act('near');
  assert.match(await diag(),/ launches=2 /);
  console.log('PASS region creation, preview and deletion, double jump cooldown and pad');
  assert.doesNotMatch(server.output,/ ERROR |Exception in thread/);
  console.log('PASS clean travel shutdown check');
  client.stdin.end();
  server.send('stop');
  await server.wait(/STOPPED/).catch(()=>assert.equal(server.exitCode,0));
} finally {
  for (const child of children) if(child.exitCode===null) child.kill();
}
