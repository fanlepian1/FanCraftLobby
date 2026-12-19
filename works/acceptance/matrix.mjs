// Serial comparisons keep one variable different from A3. No concurrent pressure drivers.
import {spawn} from 'node:child_process';
import {createInterface} from 'node:readline';
import {fileURLToPath} from 'node:url';
import {once} from 'node:events';
import {join} from 'node:path';
import {readFileSync,writeFileSync,mkdirSync,mkdtempSync} from 'node:fs';
import {parseArgs} from 'node:util';
import assert from 'node:assert/strict';
import {cache} from './setup.mjs';

const str={type:'string'};
const {values:o}=parseArgs({options:{seconds:str,warmup:str,map:str,spawn:str,fixture:str,cases:str}});
assert(!(o.map&&o.fixture) && Boolean(o.map)===Boolean(o.spawn));
const cases=(o.cases??'A3,A4,A5,B3,C3').split(',');
assert(cases.every(c=>/^[ABC][345]$/.test(c)) && new Set(cases).size===cases.length);
mkdirSync(cache,{recursive:true});
const dir=mkdtempSync(join(cache,'matrix-'));
console.log(dir);
let fixture=o.fixture,reference;
const results=[];
for(const id of cases) {
  const args=[fileURLToPath(new URL('run.mjs',import.meta.url)),'--seconds='+(o.seconds??1800),'--view='+id[1],'--gc='+id[0]];
  if(o.warmup) args.push('--warmup='+o.warmup);
  if(o.map) args.push('--map='+o.map,'--spawn='+o.spawn);
  else if(fixture) args.push('--fixture='+fixture);
  const child=spawn(process.execPath,args,{stdio:['ignore','pipe','inherit'],windowsHide:true});
  const done=once(child,'exit');
  let trial;
  for await(const line of createInterface({input:child.stdout})){
    trial??=line;
    console.log(id,line);
  }
  const [code]=await done;
  assert.equal(code,0,id+' failed');
  const {meta,notes,steady,gcWholeRun}=JSON.parse(readFileSync(join(trial,'report.json'),'utf8'));
  const signature=[meta.jarSHA256,meta.clientSHA256,meta.scene,meta.xdb,meta.seconds,meta.warmup];
  reference??=signature;
  assert.deepEqual(signature,reference,'input changed during comparison');
  if(!o.map) fixture??=join(trial,'worlds/candidate');
  results.push({id,meta,notes,steady,gcWholeRun});
  writeFileSync(join(dir,'matrix.json'),JSON.stringify(results,null,2)+'\n');
}
console.log('Completed',results.length,'cases in',dir);
