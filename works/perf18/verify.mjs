// Run after packaging. Check the exact binaries measured for this development build.
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {existsSync,mkdirSync,mkdtempSync,readFileSync,readdirSync} from 'node:fs';
import {dirname,join,resolve} from 'node:path';

const stable=process.argv.includes('--v100');
const version=stable?'1.0.0':'0.18.0';
const zip=resolve('build/distributions/FanCraftLobby-'+version+(stable?'.zip':'-dev.zip'));
mkdirSync('cache/perf18',{recursive:true});
const cwd=mkdtempSync(resolve('cache/perf18/package-'));
const run=(bin,...args)=>execFileSync(bin,args,{cwd,encoding:'utf8',windowsHide:true,timeout:120000});
const read=name=>readFileSync(join(cwd,name),'utf8');
const sha=path=>createHash('sha256').update(readFileSync(join(cwd,path))).digest('hex');
const names=run('jar','tf',zip).trim().split(/\r?\n/);
for(const path of names){
  assert(!/^[A-Za-z]:|^\/|\\|(?:^|\/)\.\.(?:\/|$)|\.(?:db|sqlite|jfr|hprof|log|xdb|secret|pem|key)$/i.test(path),path);
}
assert.equal(new Set(names).size,names.length);
run('jar','xf',zip);
const entries=new Set();
for(const line of read('SHA256.txt').trim().split(/\r?\n/)){
  const [hash,path]=line.split('  ');
  assert(names.includes(path) && !entries.has(path),path);
  assert.equal(sha(path),hash,path);
  entries.add(path);
}
assert.equal(entries.size,stable?25:24);
for(const path of names.filter(p=>p.endsWith('.jar'))) assert(entries.has(path),path);
const pages=['README.md',stable?'docs/38-正式发布与部署验收.md':'docs/37-性能优化与发布验收.md',
  ...readdirSync(join(cwd,'wiki')).filter(f=>f.endsWith('.md')).map(f=>'wiki/'+f)];
for(const page of pages){
  for(const [,target] of read(page).matchAll(/\]\(([^)]+)\)/g)){
    const file=target.split('#')[0];
    if(file && !/^https?:/.test(file)) assert(existsSync(join(cwd,dirname(page),file)),page+' -> '+file);
  }
}
const host='lobby/FanCraftLobby-'+version+'.jar';
if(stable){
  const data=JSON.parse(read('docs/results/debian-'+version+'.json'));
  assert.equal(sha(host),data.jarSHA256,'host changed since benchmark');
  assert.equal(sha('sdk/acceptance/load.jar'),data.clientSHA256,'load client changed');
  assert(data.localPassed && data.runs.length>=3 && data.runs.some(r=>r.seconds>=1800));
  for(const r of data.runs) assert(r.tick.count>0 && r.tick.p99UpperMs>0 && r.tick.p99UpperMs<=40
    && r.tick.tps>=19 && r.tick.meanMs<=10 && r.allStagesPeakMiB<=380 && r.recovered
    && !r.badSamples && !r.peakPressure);
  run('javac','-proc:none','-classpath',host,'-d','check-map','sdk/acceptance/UpgradeMap.java');
}else{
  const reports=['','-repeat','-180s'].map(s=>'docs/results/performance-'+version+s+'.json');
  for(const file of reports){
    const report=JSON.parse(read(file));
    assert.equal(sha(host),report.meta.jarSHA256,'host changed since benchmark');
    assert.equal(sha('sdk/acceptance/load.jar'),report.meta.clientSHA256,'load client changed');
    assert(report.localBudget.passed);
  }
  run(process.execPath,'sdk/acceptance/gate.mjs',...reports.slice(0,2));
}
const fabric=JSON.parse(read('docs/results/fabric-'+version+'.json'));
assert.equal(sha('fabric/mods/'+fabric.artifact),fabric.sha256);
assert.equal(fabric.checks.length,25);
run(process.execPath,'--test','sdk/acceptance/report.test.mjs');
run('javac','-proc:none','-classpath',host,'-d','check-sdk','sdk/template/src/main/java/example/WelcomeStats.java');
for(const args of [['--init'],['--check'],['--doctor','--local'],['--world-check']]){
  execFileSync('java',['-jar',host.slice(6),...args],{cwd:join(cwd,'lobby'),windowsHide:true,timeout:120000});
}
console.log('PASS release ZIP,',entries.size,'checksums, links, benchmark fingerprints, SDK, CLI and local gate');
