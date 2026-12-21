import {spawn,execFileSync} from 'node:child_process';
import {mkdtempSync,mkdirSync,writeFileSync,readFileSync,appendFileSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {createServer} from 'node:net';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
const release='0.16.0';
const dist=resolve('build/distributions'),jar=dist+'/FanCraftLobby-'+release+'.jar';
mkdirSync('cache/gui',{recursive:true});
const cwd=mkdtempSync(resolve('cache/gui/forms-'));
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
write('configs/security.yml',read('configs/security.yml').replace('[]','[MenuProbe]'));
execFileSync('javac',['-proc:none','-cp',jar,'-d',path('classes'),'works/gui/MenuProbe.java']);
write('classes/fclextension.yml','name: MenuProbe\nversion: 1.0.0\napi-version: "0.7"\nmain: fixture.MenuProbe\n');
execFileSync('jar',['cf',path('extensions/MenuProbe.jar'),'-C',path('classes'),'.']);
write('configs/permissions.yml',read('configs/permissions.yml').replace('default-permissions: []','default-permissions: [fcl.gui.test]'));
write('modules/hotbar/config.yml',read('modules/hotbar/config.yml')+`
profiles:
  - condition: {type: permission, permission: fcl.gui.test}
    slots:
      "2":
        item: fcl:item/home
        states:
          - condition: {type: permission, permission: fcl.gui.test}
            item: fcl:item/held
`);
const forms=['anvil','book','sign','dialog'];
write('modules/shared/gui.yml',`config-version: 1
items:
  fcl:item/held:
    material: compass
    on-held: fcl:action/held
    use: fcl:action/held
    cooldown: 3s
  fcl:item/head:
    material: player_head
    head: {name: Steve}
    enchantments: {unbreaking: 2}
    hide-attributes: true
  fcl:item/dye:
    material: leather_helmet
    dye: "#FF0066"
    unbreakable: true
    hide-tooltip: true
actions:
  fcl:action/held: ["message:SUBMIT_held"]
  fcl:action/search: ["open-menu:fcl:menu/search"]
  fcl:action/submit: ["message:SUBMIT_%argument%"]
  fcl:action/ping: ["message:ping"]
`+forms.map(id=>'  fcl:action/'+id+': ["open-menu:fcl:menu/'+id+'"]\n').join(''));
const file='modules/menu/config.yml';
const source=`config-version: 1
main: fcl:menu/main
templates:
  base:
    rows: 2
    fill: filler
components:
  filler: {item: fcl:item/head, frames: [fcl:item/dye], provider: MenuProbe}
menus:
  fcl:menu/search: {type: anvil, title: Search, search: fcl:menu/main}
  fcl:menu/servers: {type: hopper, title: Backup}
  fcl:menu/main:
    extends: base
    title: GUI
    on-open: fcl:action/ping
    outside: fcl:action/ping
    pages:
      slots: [0]
      remember: true
      provider: MenuProbe
      entries:
        - {item: fcl:item/dye, keywords: red}
        - {item: fcl:item/home, keywords: home}
    slots:
      "7": {item: fcl:item/home, click: fcl:action/search}
      "1": {item: fcl:item/home, click: "@next"}
      "2":
        item: fcl:item/head
        number-1: {action: fcl:action/ping, cooldown: 3s}
        offhand: fcl:action/ping
        drop: fcl:action/ping
        control-drop: fcl:action/ping
        middle: fcl:action/ping
        double: fcl:action/ping
        right: {action: fcl:action/ping, condition: {type: permission, permission: test.denied}}
`+forms.map((id,i)=>'      "'+(i+3)+'": {item: fcl:item/head, click: fcl:action/'+id+'}\n').join('')+
forms.map(id=>`  fcl:menu/${id}:
    type: ${id}
    title: Input
    submit: fcl:action/submit
    format: username
    limit: 8
`+(id==='dialog'?'    fallback: fcl:menu/servers\n':'')).join('');
write(file,source);
const flow='modules/shared/flow.yml';
const script=`config-version: 1
derived:
  multiple: {op: multiply, args: [{read: var_session_value}, 3]}
conditions:
  fcl:condition/check:
    type: extension
    provider: MenuProbe
    name: valid
    input: {op: number, args: [{read: argument}]}
actions:
  fcl:action/compute:
    condition: {type: compare, key: action_source, value: command}
    steps:
      - {type: set, key: session.value, value: {op: number, args: [{read: argument}]}}
      - {type: call, group: fcl:action/child, with: {read: calc_multiple}}
      - {type: require, condition: {type: compare, key: argument, value: "7"}}
      - "message:flow_ok"
  fcl:action/child:
    - "delay:150ms"
    - type: extension
      provider: MenuProbe
      name: save
      input: {read: argument}
      on-success: ["message:ok"]
      on-rejected: ["message:rejected", stop]
`;
write(flow,script);
const routes='modules/command/config.yml';
write(routes,read(routes)+`
  - name: compute
    argument: number
    cooldown-ms: 0
    delay-ms: 100
    condition: fcl:condition/check
    action: fcl:action/compute
`);
execFileSync('java',['-jar',jar,'--check'],{cwd});
try {
  const server=start('server',['-jar',jar,'--local']);
  await server.wait(/READY FanCraft/);
  const client=start('client',['-cp',resolve('build/poc/lib/*'),'cn.fancraft.bench.Load',String(port),'--features']);
  const gui=async cmd=>{client.send('hub gui '+cmd);await sleep(200)};
  const expect=async(cmd,re)=>{
    const mark=client.output.length;
    client.send('hub '+cmd);
    return client.wait(re,mark);
  };
  const menu=()=>expect('menu',/WINDOW \d+ (\d+) 18/);
  client.send('1');
  await client.wait(/CLIENT 1,0,/);
  async function reloadFlow(body,re){
    write(flow,body);
    const mark=server.output.length;
    server.send('fcl reload shared');
    await server.wait(re,mark);
    await sleep(400);
  }
  async function compute(n,allowed){
    const mark=server.output.length;
    client.send('act 0 compute '+n);
    if(allowed) await server.wait(/ACTION save 21/,mark);
    await sleep(650);
    assert.equal((server.output.slice(mark).match(/ACTION save/g)??[]).length,allowed?1:0);
  }
  await compute(8,false);
  await compute(7,true);
  await reloadFlow(script.replace('var_session_value','calc_multiple'),/REJECTED/);
  await compute(7,true);
  await reloadFlow(script.replace('name: valid','name: disabled'),/RELOAD OK/);
  await compute(7,false);
  await reloadFlow(script,/RELOAD OK/);
  await compute(7,true);
  console.log('PASS command argument, named rule, expression, delayed extension, rollback and live shared reload');
  const old=(await menu()).split(' ')[2];
  const next=await expect('gui PICKUP 1 0',/WINDOW \d+ (\d+) 18/);
  assert.notEqual(next.split(' ')[2],old);
  await server.wait(/GUI EVENT fcl:menu\/main on-page 2/);
  await server.wait(/GUI FRAME fcl:item\/head/);
  for(const cmd of ['SWAP 2 0 '+old,'SWAP 2 0','SWAP 2 0','SWAP 2 40','THROW 2 0','THROW 2 1','CLONE 2 2','PICKUP_ALL 2 0','PICKUP 2 1','PICKUP -999 0','QUICK_CRAFT 2 0']) await gui(cmd);
  let mark=server.output.length;
  server.send('fcl diagnostics');
  assert.match(await server.wait(/DIAGNOSTICS [^\r\n]+chunks=\d+/,mark),/clicks=8 blocked=4 /);
  console.log('PASS pagination, stale state, bindings, cooldown, denied condition, drag protection');
  for (const [i,id] of forms.entries()){
    if(i) await menu();
    await expect('gui PICKUP '+(i+3)+' 0',[/WINDOW \d+ \d+ 3/,/FORM slot 0/,/FORM sign/,/FORM dialog/][i]);
    if(!i) await gui('name anvil');
    const answer=i?id+' '+id:'PICKUP 2 0';
    await expect('gui '+answer,/ANSWER SUBMIT_/);
    await gui(answer);
  }
  await menu();
  await expect('gui PICKUP 4 0',/FORM slot 0/);
  await gui('book over_length');
  assert.equal(client.output.match(/ANSWER SUBMIT_/g)?.length,4);
  console.log('PASS anvil, book, sign, dialog, duplicate and invalid submissions');
  mark=server.output.length;
  const position=client.output.length;
  client.send('act 0 opengui');
  await server.wait(/GUI EVENT fcl:menu\/main on-open 2/,mark);
  await client.wait(/WINDOW \d+ \d+ 18/,position);
  await expect('gui PICKUP 7 0',/WINDOW \d+ \d+ 3/);
  await gui('name red');
  await expect('gui PICKUP 2 0',/WINDOW \d+ \d+ 18/);
  await gui('close');
  await server.wait(/GUI EVENT fcl:menu\/main on-close 1/);
  client.send('act 0 seat');
  await client.wait(/ANSWER SUBMIT_held/);
  client.send('use');
  await sleep(350);
  assert.equal(client.output.match(/ANSWER SUBMIT_held/g)?.length,1);
  console.log('PASS extension API, page memory, search, hotbar profile, conditional held event and cooldown');
  write(file,source.replace('    fill: filler','    fill: filler\n    slots:\n      "8": {item: fcl:item/head, frames: [fcl:item/dye], refresh: 300ms}'));
  mark=server.output.length;
  server.send('fcl reload');
  await server.wait(/RELOAD OK/,mark);
  const frame=await menu();
  const redraw=await client.wait(/WINDOW \d+ \d+ 18/,client.output.length);
  assert.notEqual(frame,redraw);
  assert.doesNotMatch(server.output,/ ERROR |Exception in thread/);
  console.log('PASS animation and live reload');
  client.stdin.end();
  server.send('stop');
  await server.wait(/STOPPED/).catch(()=>assert.equal(server.exitCode,0));
} finally {
  for (const child of children) if(child.exitCode===null) child.kill();
}
