// Real proxy, offline protocol clients, isolated loopback only. See wiki/network.md.
import {spawn,execFileSync} from 'node:child_process';
import {readFileSync,writeFileSync,mkdirSync,copyFileSync,appendFileSync,mkdtempSync} from 'node:fs';
import {randomBytes} from 'node:crypto';
import {createServer} from 'node:net';
import {resolve} from 'node:path';
import {setTimeout as sleep} from 'node:timers/promises';
import {createRequire} from 'node:module';
import assert from 'node:assert/strict';

const dist=resolve('build/distributions'), fixture=resolve('cache/network'), root=resolve('cache/network16');
const mc=createRequire(root+'/package.json')('minecraft-protocol');
const dir=mkdtempSync(root+'/via-');
console.log(dir);
process.chdir(dir);
const read=p=>readFileSync(p,'utf8'), write=writeFileSync;
const random=()=>randomBytes(32).toString('hex');
const secret=random(), nodes=['lobby'], ports={}, tokens={}, children=[];
for(const key of [...nodes,'control','proxy']){
  const s=createServer();
  await new Promise(ok=>s.listen(0,'127.0.0.1',ok));
  ports[key]=s.address().port;
  await new Promise(ok=>s.close(ok));
}
for(const key of nodes) tokens['FCL_TOKEN_'+key.toUpperCase()]=random();

mkdirSync('proxy/plugins/fancraft',{recursive:true});
mkdirSync('lobby');
mkdirSync('proxy/plugins/viaversion');
write('proxy/plugins/viaversion/config.yml','velocity-servers:\n  lobby: 774\n');
for(const plugin of ['LP','ViaVersion-5.13.2','ViaBackwards-5.13.2'])
  copyFileSync(root+'/'+plugin+'.jar','proxy/plugins/'+plugin+'.jar');
copyFileSync(dist+'/FanCraftVelocity-1.0.1.jar','proxy/plugins/FCL.jar');
copyFileSync(dist+'/FanCraftLobby-1.0.1.jar','lobby/server.jar');
execFileSync('java',['-jar','server.jar','--init'],{cwd:'lobby'});
write('lobby/configs/network.yml','config-version: 1\nport: '+ports.lobby+'\n');
write('lobby/config.yml','config-version: 1\nserver-id: lobby\nmax-players: 50\n');
// A real page change must invalidate the old click even when Via strips stateId.
const menus='lobby/modules/menu/config.yml';
write(menus,read(menus).replace(/^  fcl:menu\/servers:[\s\S]*/m,`  fcl:menu/servers:
    title: Servers
    rows: 1
    pages:
      slots: [0]
      entries:
        - {item: fcl:item/survival}
        - {item: fcl:item/fabric}
    slots:
      "1": {item: fcl:item/home, click: "@next"}
      "2": {item: fcl:item/back, click: fcl:action/back}
`));
write('lobby/configs/permissions.yml',`config-version: 1
administrators: []
default-permissions: []
groups:
  probe: {proxy: true, allow: [fcl.test.probe]}
`);
write('proxy/forwarding.secret',secret);
write('proxy/velocity.toml',read(fixture+'/default-velocity.toml')
 .replace('0.0.0.0:25565','127.0.0.1:'+ports.proxy).replace('online-mode = true','online-mode = false')
 .replace('force-key-authentication = true','force-key-authentication = false').replace('"NONE"','"MODERN"')
 .replace('login-ratelimit = 3000','login-ratelimit = 0')
 .replace('bungee-plugin-message-channel = true','bungee-plugin-message-channel = false')
 .replace(/\[servers\][\s\S]*?\[advanced\]/,'[servers]\n'+nodes.map(n=>n+' = "127.0.0.1:'+ports[n]+'"').join('\n')+'\ntry = ["lobby"]\n[forced-hosts]\n[advanced]'));

write('proxy/plugins/fancraft/servers.yml',`port: ${ports.control}
mode: LOCAL
lobby: lobby
servers:
  lobby: {visible: false, bridge: REQUIRED}
permission-groups: [probe]
`);
function run(key,args,env={},cwd=key){
  const proc=spawn('java',['-XX:ActiveProcessorCount=2','-XX:+UseSerialGC','-Xmx'+(key==='proxy'?'512m':'256m'),...args],
    {cwd,env:{...process.env,...env},windowsHide:true});
  const file=key+'-test.log';
  write(file,'');
  proc.output='';
  proc.stdin.on('error',()=>{});
  proc.say=line=>proc.stdin.write(line+'\n');
  for(const stream of [proc.stdout,proc.stderr]){
    stream.setEncoding('utf8');
    stream.on('data',s=>{proc.output+=s;appendFileSync(file,s)});
  }
  proc.wait=async (re,ms=30000,start=0)=>{
    for(let end=Date.now()+ms;Date.now()<end;){
      if(re.test(proc.output.slice(start))) return;
      if(proc.exitCode!==null) break;
      await sleep(200);
    }
    throw Error(key+' did not reach '+re+' (see '+file+')');
  };
  proc.stop=async()=>{
    if(proc.exitCode!==null) return;
    if(key==='client') proc.stdin.end(); else proc.say(key==='proxy'?'shutdown':'stop');
    for(let i=0;i<80 && proc.exitCode===null;i++) await sleep(150);
    if(proc.exitCode===null) proc.kill();
  };
  children.push(proc);
  return proc;
}

let client;
try {
  const proxy=run('proxy',['-jar',fixture+'/velocity.jar'],tokens);
  await proxy.wait(/CONTROL ready/,120000);
  const main=run('lobby',['-jar','server.jar'],{FCL_FORWARDING_SECRET:secret,FCL_NODE_ID:'lobby',
    FCL_NODE_TOKEN:tokens.FCL_TOKEN_LOBBY,FCL_CONTROL_URI:'ws://127.0.0.1:'+ports.control});
  await proxy.wait(/PING lobby ONLINE READY/);
  async function diagnostics(pattern) {
    for(let i=0;i<24;i++){
      const at=main.output.length;
      main.say('fcl diagnostics');
      await sleep(500);
      if(pattern.test(main.output.slice(at)))return;
    }
    throw Error('diagnostics missing '+pattern);
  }
  const tests=process.argv.length>2?process.argv.slice(2):['1.21.11','1.20.1','1.20.4','1.21.1','1.21.4','1.21.8','26.1'];
  let errors=0;
  for (const [i,version] of tests.entries()){
    const username='FclVia'+i;
    try {
      let opened=false,logged=false,issue,view;
      client=mc.createClient({username,auth:'offline',version,host:'127.0.0.1',port:ports.proxy});
      client.on('error',err=>issue=err.message);
      client.on('end',reason=>issue??=reason);
      client.on('kicked',reason=>issue=JSON.stringify(reason));
      client.on('login',()=>logged=true);
      client.on('position',p=>client.write('teleport_confirm',{teleportId:p.teleportId}));
      client.on('chunk_batch_finished',()=>client.write('chunk_batch_received',{chunksPerTick:12}));
      client.on('open_window',()=>opened=true);
      client.on('window_items',p=>{if(p.windowId>0) view=p});
      for(let j=0;j<120 && !logged && !issue;j++)await sleep(100);
      assert.ok(logged,String(issue??'no login'));
      await diagnostics(/engineUsers=1 /);
      const start=proxy.output.length;
      proxy.say('fclnet status');
      await proxy.wait(/protocols=\{\d+=1\}/,4000,start);
      const protocol=Number(proxy.output.slice(start).match(/protocols=\{(\d+)=1\}/)[1]);
      client.chat('/servers');
      for(let j=0;j<50 && (!opened || !view) && !issue;j++)await sleep(100);
      assert.ok(opened && view,String(issue??'no menu'));
      if (['1.21.1','1.21.4','1.21.11'].includes(version)) {
        const legacy=version!=='1.21.11';
        const click=({windowId,stateId},slot)=>client.write('window_click',{
          windowId,stateId,slot,mouseButton:0,mode:0,changedSlots:[],cursorItem:legacy?{itemCount:0}:null
        });
        const first=view;
        click(first,1);
        for(let j=0;j<50 && view.stateId===first.stateId && !issue;j++)await sleep(100);
        assert.notEqual(view.stateId,first.stateId,'page did not change');
        assert.equal(view.windowId!==first.windowId,legacy,'unexpected window rotation');
        const second=view;
        click(first,2);
        for(let j=0;j<50 && view===second && !issue;j++)await sleep(100);
        assert.notEqual(view,second,'no stale click resync');
        assert.equal(view.windowId,second.windowId,'stale click opened another menu');
        assert.equal(view.stateId,second.stateId,'stale click changed the page');
        click(view,2);
        for(let j=0;j<50 && view.windowId===second.windowId && !issue;j++)await sleep(100);
        assert.notEqual(view.windowId,second.windowId,'valid back click rejected');
        console.log('PASS page, stale click, back',version);
      }
      console.log('PASS menu',version,client.version,protocol);
      assert.equal(client.version,version);
      assert.equal(protocol,createRequire(root+'/package.json')('minecraft-data')(version).version.version,'proxy should report the original protocol');
      if(i===0){
        await diagnostics(/engineUsers=1 .*proxyRoles=0/);
        proxy.say('lpv user '+username+' permission set fcl.group.probe true');
        await diagnostics(/engineUsers=1 .*proxyRoles=1/);
        proxy.say('lpv user '+username+' permission unset fcl.group.probe');
        await diagnostics(/engineUsers=1 .*proxyRoles=0/);
        console.log('PASS LuckPerms live grant and revocation');
      }
    } catch(err){console.error('FAIL',version,err.message);errors++}
    finally {client?.end();client=null;await diagnostics(/engineUsers=0 /)}
  }
  assert.equal(errors,0);
} finally {
  client?.end();
  await Promise.all(children.map(p=>p.stop()));
}
