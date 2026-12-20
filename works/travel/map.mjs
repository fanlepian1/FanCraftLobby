import {sandbox,stage,sha} from '../acceptance/setup.mjs';
import {mkdirSync,writeFileSync} from 'node:fs';
import {deflateSync} from 'node:zlib';
import assert from 'node:assert/strict';

const env=sandbox(),{path,cli,read,write}=env;
console.log(env.cwd);
stage(env);
const join=(...blocks)=>Buffer.concat(blocks);
const b=n=>Buffer.from([n]);
const i=n=>{const x=Buffer.alloc(4);x.writeInt32BE(n);return x};
const d=n=>{const x=Buffer.alloc(8);x.writeDoubleBE(n);return x};
const str=s=>{const x=Buffer.from(s);return join(i(x.length).subarray(2),x)};
const field=(key,value)=>join(b(8),str(key),str(value));
const item=(key,name)=>join(b(10),str(key),field('id','minecraft:'+name),b(0));
const entities=['armor_stand','item_frame','glow_item_frame','painting','text_display','block_display','item_display','creeper'].map((type,index)=>
  join(field('id','minecraft:'+type),b(9),str('Pos'),b(6),i(3),d(7+index),d(66),d(8),
     field('text','Static'),item('Item','diamond'),item('item','stone'),
     b(10),str('block_state'),field('Name','minecraft:stone'),b(0),b(0)));
const payload=deflateSync(join(b(10),str(''),b(9),str('Entities'),b(10),i(entities.length),...entities,b(0)));
const region=Buffer.alloc(12288);
region.writeInt32BE(513);
join(i(payload.length+1),b(2),payload).copy(region,8192);
mkdirSync(path('worlds/candidate/entities'));
const file=path('worlds/candidate/entities/r.0.0.mca');
writeFileSync(file,region);
const before=sha(file);
const staged='staging/test/modules/world/config.yml',base=read(staged);
write(staged,base.replace('decoration-limit: 0','decoration-limit: 7'));
assert.match(cli('--world-check','test'),/decorations=7 artLoaded=7 artSkipped=1/);
write(staged,base.replace('decoration-limit: 0','decoration-limit: 6'));
assert.throws(()=>cli('--world-check','test'),/decoration-limit/);
assert.equal(sha(file),before);
console.log('PASS static decorations, skipped mob, bounded import, read-only source');
