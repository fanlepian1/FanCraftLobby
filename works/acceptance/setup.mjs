import {copyFileSync,existsSync,lstatSync,mkdirSync,mkdtempSync,readFileSync,readdirSync,writeFileSync} from 'node:fs';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {resolve,join,delimiter} from 'node:path';
import {fileURLToPath} from 'node:url';
import assert from 'node:assert/strict';

const home=fileURLToPath(new URL('.',import.meta.url));
const packaged=existsSync(join(home,'load.jar'));
const dist=packaged?resolve(home,'../../lobby'):resolve('build/distributions');
export const jar=join(dist,'FanCraftLobby-0.10.1.jar');
export const client=packaged?join(home,'load.jar'):resolve('build/poc/lib/load.jar');
export const cp=client+delimiter+jar;
export const java=process.env.JAVA_HOME?join(process.env.JAVA_HOME,'bin','java'):'java';
export const sha=path=>createHash('sha256').update(readFileSync(path)).digest('hex');
export const cache=resolve('cache/acceptance');
export function sandbox() {
  mkdirSync(cache,{recursive:true});
  const cwd=mkdtempSync(join(cache,'trial-'));
  const path=name=>join(cwd,name);
  const run=(...args)=>execFileSync(java,['-XX:ActiveProcessorCount=4','-Xmx256m',...args],
      {cwd,encoding:'utf8',timeout:300000,windowsHide:true,stdio:['ignore','pipe','pipe']});
  const cli=(...args)=>run('-jar',jar,...args);
  const write=(name,text)=>writeFileSync(path(name),text);
  const read=name=>readFileSync(path(name),'utf8');
  assert.match(cli('--init'),/CONFIG OK/);
  return {cwd,path,run,cli,write,read};
}

export function stage(env,map,spawn=[8.5,65,8.5],full=true) {
  const {path,run,read,write}=env;
  const dst=path('worlds/candidate');
  mkdirSync(path('worlds'),{recursive:true});
  if (map) {
    const src=resolve(map,'region');
    assert(lstatSync(src).isDirectory(),'invalid region directory');
    mkdirSync(join(dst,'region'),{recursive:true});
    for(const name of readdirSync(src)) {
      if(!/^r\.-?\d+\.-?\d+\.mca$/.test(name)) continue;
      const file=join(src,name);
      assert(lstatSync(file).isFile(),'expected regular region file');
      copyFileSync(file,join(dst,'region',name));
    }
  } else {
    run('--enable-native-access=ALL-UNNAMED','-cp',cp,packaged?join(home,'Fixture.java'):resolve('works/poc/Fixture.java'),dst);
  }
  const [x,y,z]=spawn;
  assert(spawn.length===3 && spawn.every(Number.isFinite) && y>=-60 && y<=310);
  const point=(a,b,c)=>JSON.stringify([x+a,y+b,z+c]);
  const save=(mod,body)=>{
    const dir='staging/test/modules/'+mod;
    mkdirSync(path(dir),{recursive:true});
    write(dir+'/config.yml',body);
  };
  const world=read('modules/world/config.yml').replace('source: generated','source: candidate')
    .replace('[8.5, 65, 8.5, 0, 0]',JSON.stringify([x,y,z,0,0]))
    .replace('min-y: 0','min-y: -64').replace('max-y: 140','max-y: 319')
    .replace('rescue-y: 36','rescue-y: '+Math.max(-64,Math.floor(y)-28));
  save('world',world);
  if(!full) {
    for (const mod of ['npc','hologram']) save(mod,read('modules/'+mod+'/config.yml'));
    return;
  }
  const ring=(i,n,r,h)=>point(Math.round(r*Math.sin(i*2*Math.PI/n)),h,Math.round(r*Math.cos(i*2*Math.PI/n)));
  const many=(n,f)=>Array.from({length:n},(_,i)=>f(i)).join('');
  save('npc','config-version: 1\nnpcs:\n'+many(25,i=>
    `  fcl:npc/test${i}:
    type: ${i<15?'mannequin':'villager'}
    position: ${i===0?point(0,0,3):ring(i,25,10,0)}
    distance: 6
    name: "Guide ${i}"
    cooldown: 350ms
    click: fcl:action/main
`));
  save('hologram','config-version: 1\nholograms:\n'+many(20,i=>
    `  fcl:hologram/test${i}:
    position: ${ring(i,20,12,4)}
    lines: ["FanCraft ${i}", "Online %server_online%", "Max %server_max%", "Welcome"]
`));
  write('modules/hotbar/config.yml',read('modules/hotbar/config.yml')+'  "3": fcl:item/home\n  "7": fcl:item/navigator\n');
  const ids=['main','servers','third','fourth','fifth'];
  write('modules/shared/load.yml','config-version: 1\nactions:\n'+ids.slice(2).map(id=>
    '  fcl:action/'+id+': ["open-menu:fcl:menu/'+id+'"]\n').join(''));
  write('modules/menu/config.yml','config-version: 1\nmain: fcl:menu/main\nmenus:\n'+many(5,i=>
    `  fcl:menu/${ids[i]}:
    title: "Lobby ${i}"
    rows: 6
    slots:
      "11": {item: fcl:item/servers, click: fcl:action/servers}
      "2": {item: fcl:item/navigator, click: fcl:action/third}
      "0": {item: fcl:item/back, click: fcl:action/back}
      "4": {item: fcl:item/navigator, click: fcl:action/fourth}
      "5": {item: fcl:item/navigator, click: fcl:action/fifth}
      "53": {item: fcl:item/close, click: fcl:action/close}
`));
}
export function official(env) {
  for (const id of ['GSit','IP2Region']) {
    const file='FCL-'+id+'-0.10.1.jar';
    copyFileSync(join(dist,packaged?'extensions':'',file),env.path('extensions/'+file));
  }
  const xdb=resolve('cache/features/test.xdb');
  if(existsSync(xdb)){
    mkdirSync(env.path('extensions/FCL-IP2Region'),{recursive:true});
    copyFileSync(xdb,env.path('extensions/FCL-IP2Region/ip2region_v4.xdb'));
    return sha(xdb);
  }
  return null;
}
