import {spawn,execFileSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,writeFileSync,readFileSync,appendFileSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {createServer} from 'node:net';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
const release='0.17.0';
const dist=resolve('build/distributions'),jar=dist+'/FanCraftLobby-'+release+'.jar';
mkdirSync('cache/messages',{recursive:true});
const cwd=mkdtempSync(resolve('cache/messages/probe-'));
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
default-permissions: [fcl.announce, fcl.chat.vip]
`);
const chat='modules/chat/config.yml',notice='modules/announcement/config.yml';
write(chat,`config-version: 1
mode: local
max-length: 96
cooldown-ms: 100
repeat-ms: 15000
burst: 12
window: 10s
blocked-words: ["spam"]
format: "%player_name% › %chat_message%"
hover: "%player_name%"
styles:
  - condition: {type: permission, permission: fcl.chat.vip}
    format: "VIEW_VIP_member %player_name% › %chat_message%"
channels:
  - {id: nearby, radius: 4}
  - {id: staff, permission: fcl.staff}
feedback:
  mention: {text: "VIEW_MENTION_test"}
  filtered: {text: "VIEW_FILTER_test"}
  denied: {text: "VIEW_DENIED_test"}
  limited: {text: "VIEW_LIMIT_test"}
`);
const messages=`config-version: 1
messages:
  - id: hello
    text: "VIEW_DEFAULT_test"
    translations: {fr: "VIEW_FRENCH_test"}
  - id: important
    important: true
    text: "VIEW_IMPORTANT_test"
  - id: hidden
    text: "VIEW_HIDDEN_test"
    condition: {type: permission, permission: fcl.secret}
  - id: top
    type: bossbar
    duration: 2200ms
    priority: 90
    text: "VIEW_TOP_test"
  - id: low
    type: bossbar
    duration: 1s
    text: "VIEW_LOW_test"
  - id: banner
    type: title
    text: "VIEW_TITLE_test"
  - id: bannerbar
    type: actionbar
    text: "VIEW_ACT_test"
  - id: rotate
    text: "VIEW_ROTATE_test"
`;
write(notice,messages);
execFileSync('java',['-jar',jar,'--check'],{cwd});
try {
  const server=start('server',['-jar',jar,'--local']);
  await server.wait(/READY FanCraft/);
  const client=start('client',['-cp',resolve('build/poc/lib/*'),'cn.fancraft.bench.Load',String(port),'--display']);
  client.send('3');
  await client.wait(/CLIENT 3,0,/);
  const act=async(msg,i=0)=>{client.send('act '+i+' '+msg);await sleep(390)};
  const pattern=(key,id)=>new RegExp('DISPLAY '+id+' [a-zA-Z]+ VIEW_'+key+'_');
  const expect=(key,id=0,mark=0)=>client.wait(pattern(key,id),mark);
  const absent=(key,id,mark=0)=>assert.doesNotMatch(client.output.slice(mark),pattern(key,id));
  const reload=async(body,re=/RELOAD OK/)=>{
    write(notice,body);
    const pos=server.output.length;
    server.send('fcl reload announcement');
    await server.wait(re,pos);
  };
  await act('say VIEW_PUBLIC_test @FclProbe1');
  await expect('PUBLIC',2);await expect('MENTION',1);await expect('VIP');
  absent('MENTION',2);
  await act('say VIEW_ALTERNATE_test');
  await act('say VIEW_PUBLIC_test @FclProbe1');
  await expect('LIMIT');
  await act('say Ｓ p A m VIEW_BAD_test');
  await expect('FILTER');absent('BAD',2);
  await act('channel staff');
  await expect('DENIED');
  await act('channel nearby');
  await act('far',1);
  await act('say VIEW_NEAR_test');
  await expect('NEAR',2);absent('NEAR',1);
  await act('near',1);
  await act('msg FclProbe1 VIEW_SECRET_test');
  await expect('SECRET',1);absent('SECRET',2);
  await act('reply VIEW_ANSWER_test',1);
  await expect('ANSWER');absent('ANSWER',2);
  await act('ignore FclProbe0',1);
  await act('msg FclProbe1 VIEW_BLOCK_test');
  await act('say VIEW_IGNORE_test');
  await expect('IGNORE',2);absent('IGNORE',1);absent('BLOCK',1);
  console.log('PASS rank styles, mentions, near, permissions, filter, repeats, private reply and ignore');
  await act('language fr',1);
  await act('settings announcements off',2);
  server.send('fcl announce hello');
  await server.wait(/ANNOUNCE OK id=hello/);
  await expect('FRENCH',1);await expect('DEFAULT');absent('DEFAULT',2);
  await act('announce important');
  await expect('IMPORTANT',2);
  await act('announce hidden');absent('HIDDEN',0);
  await act('announce top');await expect('TOP');
  await act('announce low');absent('LOW',0);
  await expect('LOW');
  await act('announce banner');await expect('TITLE');
  await act('announce bannerbar');await expect('ACT');
  await act('announce low');
  const preempt=client.output.length;
  await act('announce top');
  await expect('TOP',0,preempt);
  await reload(messages+'rotation: [missing]\n',/REJECTED/);
  await reload(messages+'rotation: [rotate]\ninterval: 1s\n');
  await expect('ROTATE');absent('ROTATE',2);
  await reload(messages);
  console.log('PASS localized announcements, opt out, conditions, important delivery, BossBar queue, title, actionbar and rotation');
  client.send('0');
  await client.wait(/CLIENT 0,0,/);
  const mark=client.output.length;
  client.send('2');
  await client.wait(/CLIENT 2,0,/,mark);
  await act('announce hello');
  await expect('FRENCH',1,mark);
  await act('say VIEW_AFTER_test');
  await expect('AFTER',0,mark);absent('AFTER',1,mark);
  await act('unignore FclProbe0',1);
  await act('say VIEW_BACK_test');
  await expect('BACK',1,mark);
  assert.doesNotMatch(server.output,/ ERROR |Exception in thread/);
  console.log('PASS reconnect language and persistent ignore');
  client.stdin.end();
  server.send('stop');
  await server.wait(/STOPPED/).catch(()=>assert.equal(server.exitCode,0));
} finally {
  for (const child of children) if(child.exitCode===null) child.kill();
}
