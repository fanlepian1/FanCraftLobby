// Export the trace from an existing benchmark. No web service or chart dependency.
import {readFileSync, writeFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {resolve, join} from 'node:path';

const tag=process.argv[2]??'';
if(!/^[\w-]+$/.test(tag)) throw Error('expected run id');
const dir=resolve(fileURLToPath(new URL('../../cache/poc/',import.meta.url)),tag);
const {metric}=JSON.parse(readFileSync(join(dir,'summary.json')));
const rows=readFileSync(join(dir,'samples.csv'),'utf8').trim().split(/\r?\n/).slice(1)
    .filter(row=>row.startsWith('active50,')).map(row=>{
        const r=row.split(',').map(Number);
        return {time:r[1],resident:r[2]/2**20,heap:r[12]/2**20};
    });
const height=Math.max(400,Math.ceil(rows.reduce((m,r)=>Math.max(m,r.resident),0)/100)*100);
const tx=m=>76+856*m/(rows.at(-1).time-rows[0].time);
const ty=n=>350-260*n/height;
const poly=key=>rows.map(r=>tx(r.time-rows[0].time).toFixed(1)+','+ty(r[key]).toFixed(1)).join(' ');
const xlabels=Array.from({length:7},(_,i)=> {
    const ms=i*(rows.at(-1).time-rows[0].time)/6;
    return '<text x="'+tx(ms)+'" y="378" text-anchor="middle">'+(ms/60000).toFixed(1)+'</text>';
}).join('');
let grid='';
for(let n=0;n<=height;n+=100)grid+='<path stroke="#dce3eb" d="M76 '+ty(n)+'h856"/><text x="60" text-anchor="end" y="'+(ty(n)+5)+'">'+n+'</text>';
writeFileSync(join(dir,'active50.svg'),`<svg xmlns="http://www.w3.org/2000/svg" width="980" height="422" viewBox="0 0 980 422">
<title>FanCraftLobby · 50 active protocol clients · ${metric} and heap (MiB)</title>
<rect width="980" height="422" fill="#fafcfe" rx="12"/>
<g font-family="Segoe UI, Arial, sans-serif" font-size="15" fill="#29445b">
<text x="32" y="38" font-weight="bold" font-size="22">FanCraftLobby  /  50 active clients</text>
<text x="32" y="68">MiB</text>
<text x="480" y="38" fill="#1759b4">${metric}</text>
<text x="630" y="38" fill="#008060">Used heap</text>
<text x="770" y="38" fill="#ba511c">Budget · 380 MiB</text>
${grid}${xlabels}
<path d="M76 ${ty(380)}h856" stroke="#ba511c" stroke-dasharray="7,4" stroke-width="2"/>
<polyline points="${poly('resident')}" stroke-width="2" stroke="#1759b4" fill="none"/>
<polyline points="${poly('heap')}" stroke-width="1" stroke="#008060" fill="none"/>
<text x="504" y="407" text-anchor="middle">Minutes since start of 50-player window</text>
</g></svg>\n`);
