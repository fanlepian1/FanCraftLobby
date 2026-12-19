// Fetch the pinned test fixtures. Never enable the EULA on behalf of a new operator.
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {mkdirSync,readFileSync,copyFileSync,existsSync,writeFileSync} from 'node:fs';
import assert from 'node:assert/strict';
import {resolve} from 'node:path';
const cache=resolve('cache/network');
mkdirSync(cache,{recursive:true});
process.chdir(cache);
function get(file,url,sha) {
  if(!existsSync(file)) execFileSync('curl',['-fsSL','--retry','2',url,'-o',file],{stdio:'inherit'});
  assert.equal(createHash('sha256').update(readFileSync(file)).digest('hex'),sha.toLowerCase(),file);
}
for(const dir of ['paper/cache','paper/config','fabric/libs','fabric/mods']) mkdirSync(dir,{recursive:true});
assert.ok(existsSync('velocity.jar'),'Run gradlew assemble first');
execFileSync('jar',['xf','velocity.jar','default-velocity.toml']);
const paper='2b1e11c038d4ea44d7932c3bbd00c41b120f7e5b7824dd008fdc4dd18e5e8db1';
get('dist1','https://fill-data.papermc.io/v1/objects/'+paper+'/paper-1.21.11-133.jar',paper);
get('mc0','https://piston-data.mojang.com/v1/objects/64bb6d763bed0a9f1d632ec347938594144943ed/server.jar',
 'F83B8E093865806F931C7E34AAE41B177D4C076335263DD124C75D6D65DD1726');
copyFileSync('mc0','paper/cache/mojang_1.21.11.jar');
copyFileSync('mc0','fabric/server.jar');
get('fabric/mods/fabric-api.jar','https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/0.141.7+1.21.11/fabric-api-0.141.7+1.21.11.jar',
 '63BCF20CF433FD6EADE427BE0303827B0B84C2BC48669A40037276C5E339C6BE');
get('fabric/mods/FabricProxy-Lite.jar','https://cdn.modrinth.com/data/8dI2tmqs/versions/nR8AIdvx/FabricProxy-Lite-2.11.0.jar',
 'EBC7ABEAF6C03AC619C701EBB332DE6966C6D83EDFABF02434720C8FC3D03CDC');
const libs={
 'org.ow2.asm:asm:9.9':'03D99A74AD1EE5C71334EF67437F4EF4FE3488CAA7C96D8645ABC73C8E2017D4',
 'org.ow2.asm:asm-analysis:9.9':'6A15D28E8BD29BA4FD5BCA4BAF9B50E8FBA2D7B51FBF78CFA0C875A7214C678B',
 'org.ow2.asm:asm-commons:9.9':'DB2F6F26150BBE7C126606B4A1151836BCC22A1E05A423B3585698BECE995FF8',
 'org.ow2.asm:asm-tree:9.9':'42178F3775C9C63F9E5E1446747D29B4ECA4D91BD6E75E5C43CFA372A47D38C6',
 'org.ow2.asm:asm-util:9.9':'3842E13CFE324EE9AB7CDC4914BE9943541EAD397C17E26DAF0B8A755BEDE717',
 'net.fabricmc:sponge-mixin:0.17.0+mixin.0.8.7':'E7889FCD185E4199052DCBCF0FE2128581CBF8630AEA7FEB37429667B1BA49A9',
 'net.fabricmc:intermediary:1.21.11':'886DA9B21BF26B24A18960EC868612630821F161D7E8B23CD64BBAA51298CABC',
 'net.fabricmc:fabric-loader:0.18.4':'EA300B841949A290641DB8C137E3DA205462A089A7472D8F1657179FD23BCF4A'
};
for(const [coord,sha] of Object.entries(libs)){
  const [group,id,v]=coord.split(':');
  get('fabric/libs/'+id+'.jar','https://maven.fabricmc.net/'+group.replaceAll('.','/')+'/'+id+'/'+v+'/'+id+'-'+v+'.jar',sha);
}
for(const key of ['paper','fabric']){
  const path=key+'/eula.txt';
  if(!existsSync(path)) writeFileSync(path,'# https://aka.ms/MinecraftEULA\neula=false\n');
}
console.log('Fixtures verified. Both test servers require an accepted EULA before verify.mjs can start.');
