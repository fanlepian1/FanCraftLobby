import {version as projectVersion} from '../version.mjs';
// Local integration only. Requires the EULA-accepted fixtures described in docs/23.
import {spawn,execFileSync} from 'node:child_process';
import {readFileSync,writeFileSync,mkdirSync,copyFileSync,appendFileSync,unlinkSync,existsSync,lstatSync,readdirSync} from 'node:fs';
import {randomBytes} from 'node:crypto';
import {createServer,connect} from 'node:net';
import {resolve} from 'node:path';
import {setTimeout as sleep} from 'node:timers/promises';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';

const dist=resolve('build/distributions'), clients=resolve('build/poc/lib/*');
const fixtureArg=process.argv.find(arg=>arg.startsWith('--fixture='));
const fixture=fixtureArg?resolve(fixtureArg.slice(10),'region'):null;
process.chdir('cache/network');
const read=p=>readFileSync(p,'utf8'), write=writeFileSync;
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
const v06=v07||process.argv.includes('--v06');
const release=latest?projectVersion:v100?'1.0.0':v18?'0.18.0':v17?'0.17.0':v16?'0.16.0':v15?'0.15.0':v14?'0.14.0':v13?'0.13.0':v12?'0.12.0':v11?'0.11.0':v101?'0.10.1':v10?'0.10.0':v09?'0.9.0':v08?'0.8.0':v07?'0.7.0':'0.6.0';
const jar=name=>dist+'/FanCraft'+name+(v06?'-'+release+'.jar':'-0.5.0.jar');
const random=()=>randomBytes(32).toString('hex');
const secret=random(), nodes=['lobby','waiting','survival','fabric'], ports={}, tokens={};
const children=[];
let restoreWorld;
const links=new Map();
const blocked=new Set();
for(const key of [...nodes,'control','proxy']){
  const s=createServer();
  await new Promise(ok=>s.listen(0,'127.0.0.1',ok));
  ports[key]=s.address().port;
  await new Promise(ok=>s.close(ok));
}
for(const key of nodes) tokens['FCL_TOKEN_'+key.toUpperCase()]=random();
for(const dir of ['lobby','waiting','proxy/plugins/fancraft','paper/plugins','fabric/mods','fabric/config'])
  mkdirSync(dir,{recursive:true});
for(const key of ['lobby','waiting']){
  // Keep the running JVM's class path independent of subsequent Gradle builds.
  copyFileSync(jar('Lobby'),key+'/integration-lobby.jar');
  execFileSync('java',['-jar','integration-lobby.jar','--init'],{cwd:key});
  if(v06){
    mkdirSync(key+'/extensions/FCL-IP2Region',{recursive:true});
    for(const mod of ['GSit','IP2Region']) copyFileSync(dist+'/FCL-'+mod+'-'+release+'.jar',key+'/extensions/FCL-'+mod+'.jar');
    if(existsSync('../features/test.xdb')) copyFileSync('../features/test.xdb',key+'/extensions/FCL-IP2Region/ip2region_v4.xdb');
  }
  write(key+'/configs/network.yml','config-version: 1\nport: '+ports[key]+'\n');
  write(key+'/config.yml','config-version: 1\nserver-id: '+key+'\nmax-players: 50\n');
  for(const [src,dst] of [['lobby','shared/lobby'],['menu','menu/config']])
    copyFileSync('../../lobby/bootstrap/src/main/resources/hub/'+src+'.yml',key+'/modules/'+dst+'.yml');
}
copyFileSync(jar('Velocity'),'proxy/plugins/FCL.jar');
copyFileSync(jar('Bridge-Paper'),'paper/plugins/FCL.jar');
copyFileSync(jar('Bridge-Fabric'),'fabric/mods/FCL.jar');
for(const key of ['paper','fabric']){
  assert.match(read(key+'/eula.txt'),/^eula=true/m);
  write(key+'/server.properties','server-ip=127.0.0.1\nserver-port='+ports[key==='paper'?'survival':key]+
    '\nonline-mode=false\nenforce-secure-profile=false\nlevel-type=minecraft:flat\nview-distance=3\nsimulation-distance=3\ngenerate-structures=false\npause-when-empty-seconds=-1\nmax-players=20\n');
}
write('fabric/config/FabricProxy-Lite.toml','secret = "'+secret+'"\n');
write('paper/config/paper-global.yml','proxies:\n  velocity:\n    enabled: true\n    online-mode: false\n    secret: '+secret+'\n');
write('proxy/forwarding.secret',secret);
write('proxy/velocity.toml',read('default-velocity.toml')
 .replace('0.0.0.0:25565','127.0.0.1:'+ports.proxy).replace('online-mode = true','online-mode = false')
 .replace('force-key-authentication = true','force-key-authentication = false').replace('"NONE"','"MODERN"')
 .replace('login-ratelimit = 3000','login-ratelimit = 0')
 .replace('bungee-plugin-message-channel = true','bungee-plugin-message-channel = false')
 .replace(/\[servers\][\s\S]*?\[advanced\]/,'[servers]\n'+nodes.map(n=>n+' = "127.0.0.1:'+ports[n]+'"').join('\n')+'\ntry = ["lobby"]\n[forced-hosts]\n[advanced]'));
write('proxy/plugins/fancraft/servers.yml',read('../../velocity/src/main/resources/servers.yml')
 .replace('25580',ports.control).replace('waiting: []','waiting: [waiting]').replace('order: 2, bridge: AUTO','order: 2, bridge: REQUIRED'));
const probe='proxy/plugins/PermissionProbe.jar', markerFile='proxy/grant-probe';
if(v13){
  assert(!existsSync(probe) && !existsSync(markerFile));
  mkdirSync('probe',{recursive:true});
  execFileSync('javac',['-proc:none','-cp','velocity.jar','-d','probe','../../works/players/PermissionProbe.java']);
  write('probe/velocity-plugin.json',JSON.stringify({id:'permissionprobe',name:'PermissionProbe',version:'1',main:'fixture.PermissionProbe'}));
  const servers='proxy/plugins/fancraft/servers.yml';
  write(servers,read(servers).replace('permission-groups: []','permission-groups: [probe]'));
  write('lobby/configs/permissions.yml',`config-version: 1
administrators: []
default-permissions: []
groups:
  probe: {proxy: true, allow: [fcl.test.probe]}
`);
}
if(v14){
  if (v15) write('lobby/modules/region/config.yml',`config-version: 1
regions:
  transport:
    min: [18,64,8]
    max: [19,67,9]
    portal: {type: group, target: survival, countdown: 500ms}
`);
  const servers='proxy/plugins/fancraft/servers.yml';
  write(servers,read(servers).replace('chat-servers: []','chat-servers: [lobby, survival, fabric]'));
  const chat='lobby/modules/chat/config.yml';
  write(chat,read('../../lobby/bootstrap/src/main/resources/hub/chat.yml').replace('channels:', 'channels:\n  - {id: global}'));
}
function run(key,args,env={},cwd=key){
  const proc=spawn('java',['-XX:ActiveProcessorCount=2','-XX:+UseSerialGC','-Xmx'+(['paper','fabric'].includes(key)?'750m':'256m'),...args],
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
// Drop only the control socket. Game traffic and Minecraft ping remain live.
for(const name of ['survival','fabric']){
  const sockets=new Set();
  const gate=createServer(socket=>{
    if(blocked.has(name)) return socket.destroy();
    const upstream=connect(ports.control,'127.0.0.1');
    sockets.add(socket);
    socket.on('error',()=>socket.destroy());
    upstream.on('error',()=>socket.destroy());
    socket.on('close',()=>{sockets.delete(socket); upstream.destroy()});
    upstream.on('close',()=>socket.destroy());
    socket.pipe(upstream).pipe(socket);
  });
  await new Promise(ok=>gate.listen(0,'127.0.0.1',ok));
  links.set(name,{gate,sockets});
}
const env=id=>({FCL_CONTROL_URI:'ws://127.0.0.1:'+(links.get(id)?.gate.address().port??ports.control),FCL_NODE_ID:id,FCL_NODE_TOKEN:tokens['FCL_TOKEN_'+id.toUpperCase()]});
const hub=id=>run(id,['-Xms64m','-Xmx160m','-XX:TieredStopAtLevel=1','-XX:CICompilerCount=2','-Xss512k','-jar','integration-lobby.jar'],{...env(id),FCL_FORWARDING_SECRET:secret});
try {
  if(v08 && fixture){
    const name='test-'+random().slice(0,12);
    assert(lstatSync(fixture).isDirectory());
    const target='lobby/worlds/'+name+'/region';
    mkdirSync(target,{recursive:true});
    for(const file of readdirSync(fixture)){
      if(!/^r\.-?\d+\.-?\d+\.mca$/.test(file)) continue;
      assert(lstatSync(fixture+'/'+file).isFile());
      copyFileSync(fixture+'/'+file,target+'/'+file);
    }
    const config='lobby/modules/world/config.yml';
    const original=read(config);
    assert.match(original,/^source: generated\r?$/m);
    restoreWorld=()=>write(config,original);
    write(config,original.replace(/^source: generated/m,'source: '+name));
    const result=execFileSync('java',['-jar',jar('Lobby'),'--world-check'],{cwd:'lobby',encoding:'utf8'});
    assert.match(result,/WORLD OK/);
    console.log('PASS Anvil',result.match(/digest=[0-9a-f]{64}/)[0]);
  }
  if(v13) execFileSync('jar',['cf',probe,'-C','probe','.']);
  const proxy=run('proxy',['-jar','../velocity.jar'],tokens);
  await proxy.wait(/CONTROL ready/);
  let main=hub('lobby');
  const waiting=hub('waiting');
  const paper=run('paper',['-jar','../dist1','nogui'],env('survival'));
  const fabric=run('fabric',['-cp','libs/*','net.fabricmc.loader.impl.launch.server.FabricServerLauncher','nogui'],env('fabric'));
  await Promise.all([paper.wait(/Done \(/,90000),fabric.wait(/Done \(/,90000),main.wait(/READY FanCraft/),waiting.wait(/READY FanCraft/)]);
  for(const id of nodes) await proxy.wait(new RegExp('authenticated '+id));
  async function diagnostics(pattern,timeout=30000){
    for(let end=Date.now()+timeout;Date.now()<end;){
      const at=main.output.length;
      main.say('fcl diagnostics');
      await sleep(1000);
      if(pattern.test(main.output.slice(at))) return;
    }
    throw Error('diagnostics missing '+pattern);
  }
  await diagnostics(/survival=READY\/AUTHENTICATED\/tps=\d.*fabric=READY\/AUTHENTICATED\/tps=\d/);
  console.log('PASS two bridges and empty lobby');
  if(v16){
    const file='proxy/plugins/fancraft/servers.yml',good=read(file);
    async function manage(cmd,re){
      const start=proxy.output.length;
      proxy.say('fclnet '+cmd);
      await proxy.wait(re,6000,start);
    }
    await manage('status',/NODE survival READY AUTHENTICATED 0\/20 paper/);
    await manage('check',/NETWORK check OK/);
    write(file,good+'\nrecovery-batch: 0\n');
    await manage('reload',/NETWORK reload rejected/);
    await manage('status',/NODE fabric READY AUTHENTICATED 0\/20 fabric/);
    write(file,good.replace('order: 1,','order: 1, maintenance: true,'));
    await manage('reload',/NETWORK reload OK/);
    await diagnostics(/survival=MAINTENANCE\/AUTHENTICATED/);
    write(file,good.replace('survival: LEAST','survival: BALANCED'));
    await manage('reload',/NETWORK reload OK/);
    await diagnostics(/survival=READY\/AUTHENTICATED/);
    console.log('PASS hot reload, invalid config rollback, platforms and capacity');
  }
  for(const [name,link] of links){
    blocked.add(name);
    for(const socket of link.sockets) socket.destroy();
  }
  await diagnostics(/survival=READY\/MISSING\/tps=null.*fabric=REQUIRED\/MISSING\/tps=null/);
  console.log('PASS AUTO and REQUIRED while both game ports are online');
  blocked.clear();
  await diagnostics(/survival=READY\/AUTHENTICATED\/tps=\d.*fabric=READY\/AUTHENTICATED\/tps=\d/,45000);
  console.log('PASS reconnect');
  if(process.argv.includes('--load')){
    const load=run('load',['-cp',clients,'cn.fancraft.bench.Load',String(ports.proxy),'--network'],{},'.');
    load.say('50');
    await load.wait(/CLIENT 50,0,/,40000);
    load.say('hub exercise');
    const samples=[];
    for(let i=0;i<20;i++){
      const mark=main.output.length;
      main.say(v08?'fcl sample':'fcl diagnostics');
      await sleep(1000);
      const line=main.output.slice(mark).split('\n').find(s=>s.includes(v08?'SAMPLE windowNanos=':'DIAGNOSTICS'));
      assert.match(line,/online=50 .*engineUsers=50/);
      samples.push(Object.fromEntries([...line.matchAll(/(network|workingSetBytes|rssBytes|ticks|windowNanos|gcCount|gcMs|directBytes|pressure|displayFactor|pressureSamples|samplePeakBytes|heapUsedMiB|npcClicks|clicks|hotbarUses|menus|online|failed)=(\d+)/g)].map(m=>[m[1],Number(m[2])])));
    }
    assert.ok(samples.at(-1).clicks>0);
    assert.doesNotMatch(load.output,/Exception/);
    write('load.json',JSON.stringify(samples,null,2));
    console.log('PASS load',Math.max(...samples.map(s=>s.workingSetBytes??s.rssBytes))/1048576);
    load.say('0');
    await diagnostics(/online=0 .*engineUsers=0/);
    load.stdin.end();
    await sleep(5500);
  }
  const client=run('client',['-cp',clients,'cn.fancraft.bench.Load',String(ports.proxy),v14?'--display':'--network'],{},'.');
  client.say('1');
  await client.wait(/spawn /,15000);
  if(v13){
    write(markerFile,'test');
    await diagnostics(/engineUsers=1 .*proxyRoles=1/);
    unlinkSync(markerFile);
    await diagnostics(/engineUsers=1 .*proxyRoles=0/);
    console.log('PASS Velocity role grant and live revocation');
  }
  if (v14) {
    client.say('3');
    await client.wait(/CLIENT 3,0,/,20000);
    await diagnostics(/engineUsers=3 /);
    client.say('act 0 global VIEW_LOBBY_test');
    await client.wait(/DISPLAY 1 SystemChatPacket VIEW_LOBBY_test/);
    client.say('act 2 global VIEW_REFUSED_test');
    await sleep(800);
    assert.doesNotMatch(client.output,/DISPLAY 2 .*VIEW_LOBBY_test|DISPLAY .*VIEW_REFUSED_test/);
  }
  async function click(key){
    for(const action of ['menu','servers']){
      const mark=client.output.length;
      client.say('hub '+action);
      await client.wait(/WINDOW /,6000,mark);
      await sleep(350);
    }
    client.say('hub '+key);
  }
  // Simulate maintenance while players are still in the lobby.
  const marker='paper/plugins/FanCraftBridge/maintenance';
  mkdirSync('paper/plugins/FanCraftBridge',{recursive:true});
  assert.ok(!existsSync(marker));
  write(marker,'integration');
  try {
    await diagnostics(/survival=MAINTENANCE/);
    const at=proxy.output.length;
    await click('paper');
    await sleep(1200);
    assert.doesNotMatch(proxy.output.slice(at),/FclProbe0 -> survival/);
    client.say('hub pause');
    await sleep(500);
  } finally { unlinkSync(marker); }
  await diagnostics(/survival=READY/);
  console.log('PASS maintenance refusal and recovery');
  await click('paper');
  await proxy.wait(/TRANSFER .* survival SUCCESS/,15000);
  console.log('PASS paper');
  function lastServer(){
    const db=new DatabaseSync('lobby/data/fancraft.db',{readOnly:true});
    try {return db.prepare('SELECT last_server FROM players WHERE name=?').get('FclProbe0').last_server}
    finally {db.close()}
  }
  await sleep(2500);
  assert.equal(lastServer(),'survival');
  if (v14) {
    client.say('act 0 fclglobal VIEW_PAPER_test');
    await client.wait(/DISPLAY 1 SystemChatPacket VIEW_PAPER_test/);
    client.say('act 1 global VIEW_FROMHUB_test');
    await client.wait(/DISPLAY 0 SystemChatPacket VIEW_FROMHUB_test/);
    assert.doesNotMatch(client.output,/DISPLAY 2 .*VIEW_(PAPER|FROMHUB)_test/);
    if(v16){
      await sleep(1800);
      client.say('act 0 fclmsg FclProbe1 VIEW_DIRECT_test');
      await client.wait(/DISPLAY 1 SystemChatPacket VIEW_DIRECT_test/,6000);
      client.say('act 1 fclreply VIEW_REPLY_test');
      await client.wait(/DISPLAY 0 SystemChatPacket VIEW_REPLY_test/,6000);
      client.say('act 1 fclignore FclProbe0');
      await sleep(1800);
      client.say('act 0 fclreply VIEW_IGNORED_test');
      await sleep(600);
      client.say('act 1 fclunignore FclProbe0');
      await sleep(400);
      client.say('act 1 fclprivacy off');
      await sleep(900);
      client.say('act 0 fclreply VIEW_DISABLED_test');
      await sleep(600);
      client.say('act 1 fclprivacy on');
      await sleep(1300);
      client.say('act 0 fclnotice VIEW_NOTICE_test');
      await client.wait(/DISPLAY 1 SystemChatPacket VIEW_NOTICE_test/,6000);
      assert.doesNotMatch(client.output,/DISPLAY 2 .*VIEW_(DIRECT|REPLY|NOTICE)_test|DISPLAY .*VIEW_(DISABLED|IGNORED)_test/);
      console.log('PASS direct, reply, ignore, opt-out, notice and bystander isolation');
    }
    client.say('1');
    await diagnostics(/engineUsers=0 /);
    console.log('PASS Velocity global chat, permission isolation and Paper round trip');
  }
  const before=proxy.output.length;
  await paper.stop();
  await proxy.wait(/FclProbe0 -> lobby.*connected/,15000,before);
  await sleep(2000);
  if (v15) client.say('act 0 far');
  else await click('fabric');
  await proxy.wait(/TRANSFER .* fabric SUCCESS/,15000);
  console.log(v15?'PASS return and group portal to Fabric with Paper offline':'PASS return and fabric');
  await sleep(2500);
  assert.equal(lastServer(),'fabric');
  await main.stop();
  await sleep(2000);
  await fabric.stop();
  await proxy.wait(/WAIT entered waiting/);
  main=hub('lobby');
  const recovery=proxy.output.length;
  await proxy.wait(/FclProbe0 -> lobby.*connected/,40000,recovery);
  await sleep(1500);
  await diagnostics(/online=1 .*engineUsers=1/);
  assert.equal(lastServer(),'fabric');
  assert.match(client.output,/CLIENT 1,0,/);
  assert.doesNotMatch(client.output,/Exception/);
  console.log('PASS waiting and automatic recovery');
  if(v08){
    const beforeDrain=proxy.output.length;
    await waiting.stop();
    await proxy.wait(/CONTROL disconnected waiting/,20000,beforeDrain);
    await sleep(5500);
    const mark=proxy.output.length,clientMark=client.output.length;
    await main.stop();
    await proxy.wait(/connected player.*FclProbe0.*has disconnected/,20000,mark);
    await client.wait(/CLIENT 0,1,/,10000,clientMark);
    await sleep(2000);
    assert.doesNotMatch(proxy.output.slice(mark),/WAIT entered|FclProbe0 -> (?:waiting|lobby) has connected/);
    console.log('PASS exhausted waiting chain, client disconnected without redirection loop');
  }
} finally {
  for(const {gate,sockets} of links.values()){
    gate.close();
    for(const socket of sockets) socket.destroy();
  }
  try {await Promise.all(children.reverse().map(p=>p.stop()));} finally {restoreWorld?.();if(v13) for(const path of [probe,markerFile]) if(existsSync(path)) unlinkSync(path)}
}
