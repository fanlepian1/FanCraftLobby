import {version as projectVersion} from '../version.mjs';
// Build a clean archive from explicit inputs. Never copy live configuration or IP databases.
import {execFileSync} from 'node:child_process';
import {mkdirSync,copyFileSync,readFileSync,writeFileSync,mkdtempSync,cpSync} from 'node:fs';
import {resolve,dirname,join} from 'node:path';
import {createHash} from 'node:crypto';
import assert from 'node:assert/strict';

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
const current=v08||process.argv.includes('--v07');
const version=latest?projectVersion:v100?'1.0.0':v18?'0.18.0':v17?'0.17.0':v16?'0.16.0':v15?'0.15.0':v14?'0.14.0':v13?'0.13.0':v12?'0.12.0':v11?'0.11.0':v101?'0.10.1':v10?'0.10.0':v09?'0.9.0':v08?'0.8.0':current?'0.7.0':'0.6.0', out=resolve('build/distributions');
const cache=v08?'cache/acceptance':current?'cache/governance':'cache/features';
mkdirSync(cache,{recursive:true});
const staging=mkdtempSync(resolve(cache,'release-'));
const results=[];
for(const [name,folder] of Object.entries({
  FanCraftLobby:'lobby','FCL-GSit':'lobby/extensions','FCL-IP2Region':'lobby/extensions',
  FanCraftVelocity:'velocity/plugins','FanCraftBridge-Paper':'paper/plugins',
  'FanCraftBridge-Fabric':'fabric/mods','FanCraftLobby-API':'sdk'
})){
  const file=name+'-'+version+'.jar';
  const source=join(folder==='sdk'?'lobby/api/build/libs':out,file);
  const dest=folder+'/'+file;
  const content=execFileSync('jar',['tf',source],{encoding:'utf8',maxBuffer:8388608}).split(/\r?\n/);
  const forbidden=/^(org\/bukkit|net\/fabricmc|com\/velocitypowered|org\/junit|cn\/fancraft\/bench)\/|\.(db|secret|xdb|hprof)$/;
  assert.ok(!content.some(n=>forbidden.test(n)),name);
  if(name==='FanCraftLobby') assert.ok(!content.some(n=>/^(cn\/fancraft\/(gsit|ip2region)|org\/lionsoul)\//.test(n)));
  if(name.startsWith('FCL-')){
    assert.ok(content.includes('fclextension.yml'));
    assert.ok(!content.some(n=>/^(net\/minestom|cn\/fancraft\/lobby|org\/yaml)\//.test(n)));
  }
  mkdirSync(join(staging,folder),{recursive:true});
  copyFileSync(source,join(staging,dest));
  results.push(createHash('sha256').update(readFileSync(source)).digest('hex')+'  '+dest);
}
if(v08){
  const dest=join(staging,'sdk/acceptance');
  mkdirSync(dest,{recursive:true});
  for(const source of ['build/poc/lib/load.jar','works/poc/Fixture.java',
          ...(v100?['works/acceptance/UpgradeMap.java']:[]),
          ...(v18?['works/perf18/Hotspots.java','works/acceptance/gate.mjs']:[]),
          ...['setup','world','run','report','matrix','audit','report.test'].map(n=>'works/acceptance/'+n+'.mjs')]){
    const file=source.split('/').pop();
    copyFileSync(source,join(dest,file));
    results.push(createHash('sha256').update(readFileSync(source)).digest('hex')+'  sdk/acceptance/'+file);
  }
}
if(v17){
  const template='works/ops17/template';
  for(const file of ['README.md','build.gradle.kts','settings.gradle.kts','src/main/java/example/WelcomeStats.java',
        'src/main/resources/config.yml','src/main/resources/fclextension.yml']){
    const dest='sdk/template/'+file;
    mkdirSync(dirname(join(staging,dest)),{recursive:true});
    copyFileSync(join(template,file),join(staging,dest));
    results.push(createHash('sha256').update(readFileSync(join(template,file))).digest('hex')+'  '+dest);
  }
}
writeFileSync(join(staging,'SHA256.txt'),results.join('\n')+'\n');
for(const name of ['docs','velocity/src/main/resources/servers.yml','lobby/bootstrap/src/main/resources/hub']){
  mkdirSync(dirname(join(staging,name)),{recursive:true});
  cpSync(name,join(staging,name),{recursive:true});
}
if(v13){
  cpSync('wiki',join(staging,'wiki'),{recursive:true});
  copyFileSync('README.md',join(staging,'README.md'));
}
if(current){
  cpSync('works/governance/example',join(staging,'sdk/example'),{recursive:true});
  cpSync('lobby/services/src/main/resources/defaults/configs/security.yml',join(staging,'sdk/security-example.yml'));
}
if(latest){
  writeFileSync(join(staging,'README.txt'),[
    'FanCraftLobby '+version+' · Java 25 · Minecraft Java 1.21.11',
    '第一次开服请阅读 README.md，进入 lobby/，执行 java -jar FanCraftLobby-'+version+'.jar --init',
    '本机体验使用 --local，正式服请先阅读 wiki/velocity.md 并配置代理与后端。',
    '按任务阅读 wiki/README.md，按配置文件名查阅 wiki/reference.md。',
    '性能复测见 wiki/performance.md，扩展开发见 wiki/sdk.md，源码构建见 wiki/development.md。',
    '请保留自己的地图、配置和数据库。IP2Region 的 XDB 需要自行提供。',''
  ].join('\n'));
}else writeFileSync(join(staging,'README.txt'),'FanCraftLobby '+version+(v100?'':' Dev')+' · Java 25 · Minecraft 1.21.11\n'+(v101?'Fabric 子服桥支持 1.20.1～1.21.11 和 26.1～26.4.1，按游戏版本选择 Java。\n':'')+'先阅读 '+(v13?'README.md 开服指南和 wiki/README.md 配置索引。\n进阶文档见 '+(v100?'docs/38-正式发布与部署验收.md、':'')+(v18?'docs/37-性能优化与发布验收.md、':'')+(v17?'docs/36-核心扩展与运维.md、':'')+(v16?'docs/35-群组服与跨服.md、':'')+(v15?'docs/34-大厅核心与场景.md、':'')+(v14?'docs/33-聊天公告与消息.md、':'')+'docs/32-玩家管理与权限.md、':'')+(v12?'docs/31-展示系统.md、':'')+(v11?'docs/30-动作条件与变量.md、':'')+(v101?'docs/29-Fabric多版本桥.md、':'')+(v10?'docs/28-GUI菜单与物品.md、':'')+(v09?'docs/27-NPC系统.md、':'')+(v08?'docs/26-第八阶段部署与验收.md、':'')+(current?'docs/25-第七阶段运维与扩展.md、':'')+'docs/24-第六阶段大厅功能.md 和 docs/23-第五阶段跨服.md。\n仅部署各端的 JAR。标准大厅在 lobby/ 下，移除不需要的 extensions/*.jar 即可。\nIP2Region 数据库需另行配置。请勿把测试环境的离线登录配置用于生产。\n');
const zip=join(out,'FanCraftLobby-'+version+(v100?'.zip':'-dev.zip'));
execFileSync('jar',['--create','--no-manifest','--file',zip,'-C',staging,'.']);
if(latest){
  const sums=[zip,join(out,'FanCraftLobby-'+version+'.jar')].map(file=>
    createHash('sha256').update(readFileSync(file)).digest('hex')+'  '+file.split(/[\\/]/).pop());
  writeFileSync(join(out,'SHA256SUMS.txt'),sums.join('\n')+'\n');
}
console.log('PASS package',zip,results.length,'artifacts');
