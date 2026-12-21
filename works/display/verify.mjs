import {spawn,execFileSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,writeFileSync,readFileSync,appendFileSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {createServer} from 'node:net';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
const release='0.16.0';
const dist=resolve('build/distributions'),jar=dist+'/FanCraftLobby-'+release+'.jar';
mkdirSync('cache/display',{recursive:true});
const cwd=mkdtempSync(resolve('cache/display/probe-'));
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
write('modules/hologram/config.yml',`config-version: 1
holograms:
  fcl:hologram/welcome:
    position: [8.5, 66.4, 10.5]
    personal: true
    right: "@next"
    pages:
      - lines:
          - "VIEW_FIRST_%player_name%"
          - {text: "VIEW_RANK_%rank_name%", rank: {source: visits}}
          - {item: fcl:item/navigator}
      - lines: ["VIEW_SECOND_%player_name%"]
`);
const board=`config-version: 1
enabled: true
refresh: 200ms
titles: ["VIEW_BASE_%player_name%"]
lines: ["wait"]
profiles:
  - id: live
    condition: {type: compare, key: server_online, op: ge, value: 2}
    titles: ["VIEW_BOARD_%player_name%"]
    lines:
      - {text: "Visits", right: "%player_visits%"}
      - {text: "VIEW_HIDDEN_test", condition: {type: permission, permission: fcl.secret}}
`;
write('modules/scoreboard/config.yml',board);
write('modules/tablist/config.yml',`config-version: 1
enabled: true
follow-visibility: true
show-self: true
refresh: 200ms
headers: ["VIEW_TAB_%player_name%"]
footers: ["Welcome"]
name: "%player_name%"
groups: [{priority: 5, prefix: "VIEW_GROUP_member"}]
sort: [-priority, name]
`);
execFileSync('java',['-jar',jar,'--check'],{cwd});
try {
  const server=start('server',['-jar',jar,'--local']);
  await server.wait(/READY FanCraft/);
  const client=start('client',['-cp',resolve('build/poc/lib/*'),'cn.fancraft.bench.Load',String(port),'--display']);
  client.send('2');
  await client.wait(/CLIENT 2,0,/);
  for(let i=0;i<2;i++) for(const field of ['FIRST','BOARD','TAB','RANK','GROUP'])
    await client.wait(new RegExp('DISPLAY '+i+' \\w+ VIEW_'+field+'_'+(['RANK','GROUP'].includes(field)?'':'FclProbe'+i)));
  const diagnostics=async()=>{
    const mark=server.output.length;
    server.send('fcl diagnostics');
    const line=await server.wait(/[^\n]*holoViews=2[^\n]*/,mark);
    return ['boardChanges','tabRows','tabHeaders','holoUpdates','holoClicks'].map(k=>Number(line.match(new RegExp(k+'=(\\d+)'))[1]));
  };
  await sleep(1000);
  const before=await diagnostics();
  await sleep(1300);
  assert.deepEqual(await diagnostics(),before);
  client.send('hub hologram');
  await client.wait(/DISPLAY 0 EntityMetaDataPacket VIEW_SECOND_FclProbe0/);
  assert.equal((await diagnostics())[4],1);
  write('modules/scoreboard/config.yml',board.replace('VIEW_BOARD','VIEW_NEW'));
  server.send('fcl reload scoreboard');
  await client.wait(/VIEW_NEW_FclProbe1/);
  assert.doesNotMatch(client.output,/DISPLAY 1 \w+ VIEW_SECOND|DISPLAY 0 \w+ VIEW_(?:FIRST|BOARD|TAB|NEW)_FclProbe1|DISPLAY 1 \w+ VIEW_(?:FIRST|BOARD|TAB|NEW)_FclProbe0|VIEW_HIDDEN/);
  assert.doesNotMatch(server.output,/ ERROR |Exception in thread/);
  console.log('PASS per-viewer isolation, ranks, conditions, groups, static diffs, page click and board reload');
  client.stdin.end();
  server.send('stop');
  await server.wait(/STOPPED/).catch(()=>assert.equal(server.exitCode,0));
} finally {
  for (const child of children) if(child.exitCode===null) child.kill();
}
