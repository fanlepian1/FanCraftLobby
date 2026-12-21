import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {readFileSync} from 'node:fs';

const matrix=JSON.parse(readFileSync(new URL('./versions.json',import.meta.url)));
const artifact='FanCraftBridge-Fabric-0.18.0.jar';
const sha256=createHash('sha256').update(readFileSync('build/distributions/'+artifact)).digest('hex');
const checks=Object.entries(matrix).map(([v,expected])=>{
  const {sha,...row}=JSON.parse(readFileSync('cache/fabric/'+v+'/result.json'));
  assert.equal(sha,sha256,v);
  assert.equal(row.v,v);
  assert.equal(row.java,expected.java);
  assert.equal(row.apiVersion,expected.apiVersion);
  assert.equal(row.loader,'0.20.1');
  assert.equal(row.tick,v.startsWith('26.')?'getAverageTickTimeNanos':
    ['1.20.1','1.20.2'].includes(v)?'method_3830':'method_54832');
  assert(row.tps>0 && row.tps<=20 && row.mspt>0 && row.mspt<1000 && row.uptimeSeconds>0 && row.heapMiB>0);
  assert(row.platform==="fabric" && row.players===0 && row.capacity>0 && row.heapLimitMiB>=row.heapMiB);
  assert(row.whitelistChanged && row.maintenanceChanged);
  return row;
});
console.log(JSON.stringify({artifact,sha256,checks},null,2));
