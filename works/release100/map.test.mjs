import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdirSync,mkdtempSync,writeFileSync,readFileSync,existsSync,rmSync} from 'node:fs';
import {execFileSync} from 'node:child_process';
import {resolve} from 'node:path';
import {deflateSync,inflateSync} from 'node:zlib';

const join=(...xs)=>Buffer.concat(xs.map(x=>typeof x==='number'?Buffer.from([x]):x));
const name=s=>join(0,s.length,Buffer.from(s));
const list=(key,tag)=>join(9,name(key),10,0,0,0,1,tag,0);
const text=(key,value)=>join(8,name(key),name(value));
function chunk(block) {
  const entry=join(text('Name',block),10,name('Properties'),text('axis','x'),0);
  return join(10,name(''),text('Other','minecraft:chain'),
    list('sections',join(10,name('block_states'),list('palette',entry),0)),0);
}

test('offline conversion preserves properties and unrelated NBT, refuses existing targets and invalid offsets',t=>{
  mkdirSync('cache/release100',{recursive:true});
  const cwd=mkdtempSync(resolve('cache/release100/upgrade-'));
  t.after(()=>rmSync(cwd,{recursive:true,force:true}));
  mkdirSync(cwd+'/source/region',{recursive:true});
  const jar=resolve('build/distributions/FanCraftLobby-1.0.0.jar');
  execFileSync('javac',['-proc:none','-cp',jar,'-d',cwd,'works/acceptance/UpgradeMap.java']);
  const run=dest=>execFileSync('java',['-cp',jar+(process.platform==='win32'?';':':')+cwd,'UpgradeMap','source',dest],
    {cwd,encoding:'utf8',stdio:'pipe'});
  const data=deflateSync(chunk('minecraft:chain'));
  const file=Buffer.alloc(12288);
  file.writeUInt32BE(513);
  file.writeUInt32BE(1234,4096);
  file.writeUInt32BE(data.length+1,8192);
  file[8196]=2;
  data.copy(file,8197);
  const path='/region/r.-1.0.mca';
  writeFileSync(cwd+'/source'+path,file);
  assert.match(run('new'),/changedChunks=1/);
  assert.deepEqual(readFileSync(cwd+'/source'+path),file);
  const out=readFileSync(cwd+'/new'+path);
  assert.equal(out.readUInt32BE(4096),1234);
  // Compound tag iteration order may vary between JVM invocations.
  const converted=inflateSync(out.subarray(8197));
  assert.equal(converted.length,chunk('minecraft:iron_chain').length);
  for(const tag of [text('Name','minecraft:iron_chain'),text('Other','minecraft:chain'),text('axis','x')])
    assert(converted.includes(tag));
  assert.throws(()=>run('new'));
  assert.throws(()=>run('source/nested'));
  file.writeUInt32BE(257);
  writeFileSync(cwd+'/source'+path,file);
  assert.throws(()=>run('broken'));
  assert(!existsSync(cwd+'/broken'));
});
