import {version as projectVersion} from '../version.mjs';
// Run after packaging. Check the exact binaries measured for this development build.
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {existsSync,mkdirSync,mkdtempSync,readFileSync,readdirSync} from 'node:fs';
import {dirname,join,resolve} from 'node:path';

const latest=process.argv.includes('--current');
const stable=latest||process.argv.includes('--v100');
const version=latest?projectVersion:stable?'1.0.0':'0.18.0';
const zip=resolve('build/distributions/FanCraftLobby-'+version+(stable?'.zip':'-dev.zip'));
mkdirSync('cache/perf18',{recursive:true});
const cwd=mkdtempSync(resolve('cache/perf18/package-'));
const run=(bin,...args)=>execFileSync(bin,args,{cwd,encoding:'utf8',windowsHide:true,timeout:120000});
const read=name=>readFileSync(join(cwd,name),'utf8');
const sha=path=>createHash('sha256').update(readFileSync(join(cwd,path))).digest('hex');
const names=run('jar','tf',zip).trim().split(/\r?\n/);
for(const path of names){
  assert(!/^(docs|wiki)\//i.test(path),'Local documentation in release ZIP: '+path);
  assert(!/^[A-Za-z]:|^\/|\\|(?:^|\/)\.\.(?:\/|$)|\.(?:db|sqlite|jfr|hprof|log|xdb|secret|pem|key)$/i.test(path),path);
}
assert.equal(new Set(names).size,names.length);
run('jar','xf',zip);
assert.equal(read('LICENSE'),readFileSync('LICENSE','utf8'),'Release license differs from repository');
const entries=new Set();
for(const line of read('SHA256.txt').trim().split(/\r?\n/)){
  const [hash,path]=line.split('  ');
  assert(names.includes(path) && !entries.has(path),path);
  assert.equal(sha(path),hash,path);
  entries.add(path);
}
assert.equal(entries.size,stable?25:24);
for(const path of names.filter(p=>p.endsWith('.jar'))) assert(entries.has(path),path);
const pages=['README.md','sdk/template/README.md'];
for(const page of pages){
  for(const [,target] of read(page).matchAll(/\]\(([^)]+)\)/g)){
    const file=target.split('#')[0];
    if(file && !/^https?:/.test(file)) assert(existsSync(join(cwd,dirname(page),file)),page+' -> '+file);
  }
}
const host='lobby/FanCraftLobby-'+version+'.jar';
if(latest){
  assert.equal(sha(host),createHash('sha256').update(readFileSync('build/distributions/FanCraftLobby-'+version+'.jar')).digest('hex'));
  assert(read('sdk/acceptance/setup.mjs').includes('FanCraftLobby-'+version+'.jar'));
  assert(read('sdk/acceptance/run.mjs').includes("version:'"+version+"'"));
  assert(read('README.md').includes('v'+version));
  run('javac','-proc:none','-classpath',host,'-d','check-map','sdk/acceptance/UpgradeMap.java');
}else if(stable){
  const data=JSON.parse(readFileSync('docs/results/debian-'+version+'.json','utf8'));
  assert.equal(sha(host),data.jarSHA256,'host changed since benchmark');
  assert.equal(sha('sdk/acceptance/load.jar'),data.clientSHA256,'load client changed');
  assert(data.localPassed && data.runs.length>=3 && data.runs.some(r=>r.seconds>=1800));
  for(const r of data.runs) assert(r.tick.count>0 && r.tick.p99UpperMs>0 && r.tick.p99UpperMs<=40
    && r.tick.tps>=19 && r.tick.meanMs<=10 && r.allStagesPeakMiB<=380 && r.recovered
    && !r.badSamples && !r.peakPressure);
  run('javac','-proc:none','-classpath',host,'-d','check-map','sdk/acceptance/UpgradeMap.java');
}else{
  const reports=['','-repeat','-180s'].map(s=>resolve('docs/results/performance-'+version+s+'.json'));
  for(const file of reports){
    const report=JSON.parse(readFileSync(file,'utf8'));
    assert.equal(sha(host),report.meta.jarSHA256,'host changed since benchmark');
    assert.equal(sha('sdk/acceptance/load.jar'),report.meta.clientSHA256,'load client changed');
    assert(report.localBudget.passed);
  }
  run(process.execPath,'sdk/acceptance/gate.mjs',...reports.slice(0,2));
}
if(!latest){
  const fabric=JSON.parse(readFileSync('docs/results/fabric-'+version+'.json','utf8'));
  assert.equal(sha('fabric/mods/'+fabric.artifact),fabric.sha256);
  assert.equal(fabric.checks.length,25);
}
run(process.execPath,'--test','sdk/acceptance/report.test.mjs');
run('javac','-proc:none','-classpath',host,'-d','check-sdk','sdk/template/src/main/java/example/WelcomeStats.java');
for(const args of [['--init'],['--check'],['--doctor','--local'],['--world-check']]){
  execFileSync('java',['-jar',host.slice(6),...args],{cwd:join(cwd,'lobby'),windowsHide:true,timeout:120000});
}
if(latest){
  const defaults=new Map();
  for(const file of readdirSync(join(cwd,'lobby'),{recursive:true})){
    const path=file.replaceAll('\\','/');
    if(path.endsWith('.yml') && /^(config\.yml|configs\/|modules\/)/.test(path))
      defaults.set(path,read('lobby/'+path));
  }
  assert.equal(defaults.size,27,'Update the list of generated lobby files');
  for(const extension of ['FCL-GSit','FCL-IP2Region']){
    const jar=join(cwd,'lobby/extensions/'+extension+'-'+version+'.jar');
    const dir=join(cwd,extension);
    mkdirSync(dir);
    execFileSync('jar',['xf',jar,'config.yml'],{cwd:dir,windowsHide:true});
    defaults.set('extensions/'+extension+'/config.yml',read(extension+'/config.yml'));
  }
  const template='sdk/template/src/main/resources/';
  defaults.set('Velocity · plugins/fancraft/servers.yml',read('velocity/src/main/resources/servers.yml'));
  defaults.set('SDK · '+template+'fclextension.yml',read(template+'fclextension.yml'));
  defaults.set('extensions/WelcomeStats/config.yml',read(template+'config.yml'));
  defaults.set('extensions/Greeter/config.yml',read('sdk/example/config.yml'));
  assert.equal(defaults.size,33);
  const sections=existsSync('wiki/reference.md')
    ? readFileSync('wiki/reference.md','utf8').replaceAll('\r','').split('\n## ')
    : null;
  for(const [path,value] of defaults){
    assert(value.trim(),path+' is empty');
    if(!sections) continue;
    const section=sections.find(part=>part.includes('\n`'+path+'`'));
    const example=section?.match(/```yaml\n([\s\S]*?)\n```/)?.[1];
    assert.equal(example,value.replaceAll('\r','').trim(),'wiki/reference.md -> '+path);
  }
  console.log('PASS',defaults.size,'configuration files',sections?'and local Wiki examples':'(no local Wiki)');
}
console.log('PASS release ZIP,',entries.size,'checksums, links, SDK, CLI and acceptance tests');
