import {spawn,execFileSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,writeFileSync,readFileSync,appendFileSync,existsSync,copyFileSync,renameSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {createServer} from 'node:net';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
const release='0.10.1';
const dist=resolve('build/distributions'),jar=dist+'/FanCraftLobby-'+release+'.jar';
mkdirSync('cache/npc',{recursive:true});
const cwd=mkdtempSync(resolve('cache/npc/actors-'));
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
const file='modules/npc/config.yml';
const perms='configs/permissions.yml';
const original=read(file);
const rights=read(perms);
write(perms,rights.replace('default-permissions: []','default-permissions: [fcl.npc.edit]'));
write('modules/shared/test.yml','config-version: 1\nactions:\n  fcl:action/hello: ["message:Hi"]\n');
const styled=original.replace('type: mannequin',`type: mannequin
    skin: {name: Steve, png: body.png, cape: cape.png}
    look: viewer
    range: 5
    glow: gold
    poses: [wave, sneak, sit, sleep, stand]
    interval: 400ms
    equipment: {main-hand: compass, helmet: diamond_helmet}
    route: [[9, 65, 11]]
    particle: end_rod
    sound: entity.experience_orb.pickup
    enter: fcl:action/hello
    leave: fcl:action/hello
    persistent-first: true
    first: fcl:action/hello`)+`
  fcl:npc/item:
    type: item_display
    item: diamond
    name: Test
    position: [10, 65, 12]
    distance: 4
    cooldown: 1s
    click: fcl:action/main
  fcl:npc/block:
    type: block_display
    block: stone
    name: Block
    position: [11, 65, 12]
    distance: 4
    cooldown: 1s
  fcl:npc/title:
    type: text_display
    name: Hello
    position: [12, 65, 12]
    distance: 4
    cooldown: 1s
`;
write(file,styled);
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
  client.send('2');
  await client.wait(/CLIENT 2,0,/);
  for(const packet of ['EntityEquipment','EntityHeadLook','EntityAnimation','Particle','Teams','EntityRotation'])
    await client.wait(new RegExp('PACKET '+packet+'Packet'));
  await diag(/npcTurns=[1-9]\d* npcEvents=4 npcMoves=[1-9]\d* npcFrames=[1-9]/);
  await act('far',0,700);
  await diag(/npcEvents=5 /);
  await act('near',0,700);
  await diag(/npcEvents=6 /);
  const firstMark=client.output.length;
  client.send('0');
  await client.wait(/CLIENT 0,0,/,firstMark);
  await sleep(600);
  const rejoin=client.output.length;
  client.send('2');
  await client.wait(/CLIENT 2,0,/,rejoin);
  await sleep(750);
  await diag(/npcEvents=8 /);
  console.log('PASS persistent first approach across reconnects');
  console.log('PASS per-viewer packets, gear, glow, wave, movement, first/enter/leave');
  write(file,styled.replace('glow: gold','glow: unknown'));
  await reload(/REJECTED/);
  await diag(/sceneParts=6 /);
  write(file,styled);
  for (const op of ['create demo','name demo Guide','bind demo right fcl:action/main','move demo','glow demo aqua','skin demo Steve','poses demo sneak,wave','equip demo main-hand compass','delete demo confirm']){
    if(op==='move demo') await act('move');
    const mark=server.output.length;
    await act('fcl npc '+op);
    await server.wait(/NPC EDIT actor=/,mark);
  }
  assert.doesNotMatch(read(file),/fcl:npc\/demo/);
  write(perms,rights);
  await reload();
  const saved=read(file);
  await act('fcl npc create blocked',0,800);
  assert.equal(read(file),saved);
  write(file,original);
  await reload();
  await diag(/sceneParts=3 .*npcTurns=0 npcEvents=0 npcMoves=0 npcFrames=0 .*entities=7 /);
  assert.doesNotMatch(server.output,/ ERROR |Exception in thread/);
  console.log('PASS editing, permission revocation, invalid reload, entity cleanup');
  client.stdin.end();
  server.send('stop');
  await server.wait(/STOPPED/).catch(()=>assert.equal(server.exitCode,0));
} finally {
  for (const child of children) if(child.exitCode===null) child.kill();
}
