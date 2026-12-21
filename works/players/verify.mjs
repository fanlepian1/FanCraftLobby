import {spawn,execFileSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,writeFileSync,readFileSync,appendFileSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {createServer} from 'node:net';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
const release='0.17.0';
const dist=resolve('build/distributions'),jar=dist+'/FanCraftLobby-'+release+'.jar';
mkdirSync('cache/players',{recursive:true});
const cwd=mkdtempSync(resolve('cache/players/probe-'));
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
const policy=`config-version: 1
administrators: []
default-permissions: []
groups:
  member: {allow: [fcl.badge.star]}
  staff: {weight: 20, inherits: [member], allow: [fcl.vanish, fcl.players.manage, fcl.players.mute, fcl.players.unmute]}
default-groups: [staff]
titles:
  star: {text: "VIEW_STAR_member", permission: fcl.badge.star}
`;
write('configs/permissions.yml',policy);
write('modules/shared/first.yml',`config-version: 1
actions:
  fcl:action/first_join:
    - "message:VIEW_NEW_%player_name%"
    - {type: preference, key: sounds, value: "off"}
`);
execFileSync('java',['-jar',jar,'--check'],{cwd});
try {
  const server=start('server',['-jar',jar,'--local']);
  await server.wait(/READY FanCraft/);
  const client=start('client',['-cp',resolve('build/poc/lib/*'),'cn.fancraft.bench.Load',String(port),'--display']);
  client.send('2');
  await client.wait(/CLIENT 2,0,/);
  const act=async(cmd,id=0)=>{ client.send('act '+id+' '+cmd);await sleep(520); };
  const diag=async(pattern)=>{
    const mark=server.output.length;
    server.send('fcl diagnostics');
    return server.wait(pattern,mark);
  };
  await client.wait(/DISPLAY 0 SystemChatPacket VIEW_NEW_FclProbe0/);
  await act('badge star');
  await client.wait(/DISPLAY 1 PlayerInfoUpdatePacket VIEW_STAR_member/);
  await diag(/badges=1/);
  await act('settings sidebar off');
  await act('settings holograms off');
  await diag(/holoViews=1 .*boards=1 engineUsers=2/);
  await act('playerctl mute FclProbe1');
  await diag(/muted=1/);
  await act('say muted',1);
  await diag(/chats=0 /);
  await act('playerctl unmute FclProbe1');
  await act('say allowed',1);
  await diag(/chats=1 /);
  await act('vanish',1);
  await diag(/vanished=1/);
  const visible=async n=>{
    const at=client.output.length;
    client.send('hub visible');
    await client.wait(new RegExp('VISIBLE '+n),at);
  };
  await visible(0);
  const reload=async(text,expected)=>{
    const mark=server.output.length;
    write('configs/permissions.yml',text);
    server.send('fcl reload permissions');
    await server.wait(expected,mark);
  };
  await reload(policy.replace('[member]','[staff]'),/REJECTED/);
  await diag(/vanished=1 .*badges=1/);
  await reload(policy.replace('[staff]','[]'),/RELOAD OK/);
  await diag(/vanished=0 .*badges=0/);
  await visible(1);
  await act('vanish');
  await diag(/vanished=0/);
  await reload(policy,/RELOAD OK/);
  client.send('0');
  await client.wait(/CLIENT 0,0,/);
  // The socket close is asynchronous. Wait for both sessions to leave before reconnecting.
  const disconnected=server.output.length;
  for(let i=0;i<30;i++){
    server.send('fcl diagnostics');
    await sleep(100);
    if(/DIAGNOSTICS .*online=0 .*engineUsers=0 /.test(server.output.slice(disconnected))) break;
  }
  assert.match(server.output.slice(disconnected),/DIAGNOSTICS .*online=0 .*engineUsers=0 /);
  const at=client.output.length;
  client.send('1');
  await client.wait(/CLIENT 1,0,/,at);
  await sleep(600);
  await diag(/holoViews=0 .*boards=0 engineUsers=1 .*vanished=0 muted=0 .*badges=1/);
  assert.doesNotMatch(client.output.slice(at),/VIEW_NEW_/);
  assert.doesNotMatch(server.output,/ ERROR |Exception in thread/);
  console.log('PASS first join, badge, preferences, mute, vanish, reload rollback, live revocation and reconnect');
  client.stdin.end();
  server.send('stop');
  await server.wait(/STOPPED/).catch(()=>assert.equal(server.exitCode,0));
} finally {
  for (const child of children) if(child.exitCode===null) child.kill();
}
