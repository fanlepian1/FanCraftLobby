import {createHash} from 'node:crypto';
import {readdirSync,readFileSync} from 'node:fs';
import {resolve} from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';

function fingerprint(path) {
    const hash=createHash('sha256');
    for(const name of readdirSync(path('worlds/test/region')).sort())
        hash.update(name).update(readFileSync(path('worlds/test/region/'+name)));
    return hash.digest('hex');
}
export async function prepare({read,write,path,launch,cp}) {
    const file='modules/world/config.yml';
    write(file,read(file).replace('idle-seconds: 15','idle-seconds: 5'));
    if(!process.argv.includes('--anvil')) return 'generated';
    const fixture=launch('fixture',['--enable-native-access=ALL-UNNAMED','-Xmx256m','-cp',cp,
        resolve('works/poc/Fixture.java'),path('worlds/test')]);
    await fixture.finish(0);
    write(file,read(file).replace('source: generated','source: test'));
    return fingerprint(path);
}

export async function test({client,command,read,write}) {
    const inspect=async()=>{
        const line=await command('diagnostics',/DIAGNOSTICS [^\r\n]+chunks=\d+/);
        return values(line);
    };
    const input=async command=>{client.send('hub '+command);await delay(270)};
    await input('pause');
    await delay(750);
    const initial=await inspect();
    assert(initial.npcClicks>0 && initial.hotbarUses>0 && initial.clicks>0,JSON.stringify(initial));
    assert.equal(initial.failed,0);
    assert.equal(initial.menus,0);
    const file='modules/menu/config.yml';
    const good=read(file);
    write(file,good.replace('item: fcl:item/home','item: fcl:item/missing'));
    await command('reload',/REJECTED .*missing/);
    write(file,good);
    client.send('use');
    await client.wait(/WINDOW \d+ \d+ 27/,4500);
    await delay(300);
    assert.equal((await inspect()).menus,1);
    for(const key of ['stale','drag','swap']) await input(key);
    const guarded=await inspect();
    assert.equal(guarded.menus,1);
    assert.equal(guarded.returns,initial.returns);
    assert(guarded.blocked>=initial.blocked+3);
    await input('servers');
    await client.wait(/WINDOW \d+ \d+ 5\b/,3000);
    await input('back');
    await client.wait(/WINDOW \d+ \d+ 27/,3000);
    await input('home');
    await client.wait(/TELEPORT 8\.5,65\.0,8\.5/,3500);
    const home=await inspect();
    assert.equal(home.returns,1);
    assert.equal(home.menus,0);
    await input('visible');
    await client.wait(/VISIBLE 49\b/,3500);
    await input('menu');
    await input('toggle');
    await input('visible');
    await client.wait(/VISIBLE 0\b/,3500);
    await delay(450);
    await input('show');
    await input('visible');
    await client.wait(/VISIBLE 49\b/,3500);
    await delay(450);
    await input('hide');
    await input('menu');
    assert.equal((await inspect()).menus,1);
    await command('reload',/RELOAD OK/);
    await delay(500);
    const reloaded=await inspect();
    assert.equal(reloaded.menus,(process.argv.includes('--v07')||process.argv.includes('--v08')||process.argv.includes('--v09')||process.argv.includes('--v10')||process.argv.includes('--v101')||process.argv.includes('--v11')||process.argv.includes('--v12')||process.argv.includes('--v13')||process.argv.includes('--v14')||process.argv.includes('--v15')||process.argv.includes('--v16')||process.argv.includes('--v17')||process.argv.includes('--v18')||process.argv.includes('--v100')||process.argv.includes('--current'))?1:0);
    assert.equal(reloaded.hidden,1);
    write(file,good.replace('rows: 3','rows: 3\n    permission: fcl.menu.restricted'));
    await command('reload',/RELOAD OK/);
    await delay(300);
    await input('menu');
    assert.equal((await inspect()).menus,0);
    write(file,good);
    await command('reload',/RELOAD OK/);
    await delay(300);
    await input('outside');
    await client.wait(/TELEPORT 8\.5,65\.0,8\.5/,3500);
    await input('void');
    await client.wait(/TELEPORT 8\.5,65\.0,8\.5/,3500);
    const final=await inspect();
    assert(final.rescues>=initial.rescues+2,JSON.stringify(final));
    assert(final.unloaded>0,JSON.stringify(final));
    assert.equal(final.failed,0);
    console.log('PASS NPC / hotbar / page history / stale and invalid clicks / home / visibility / reload / rescue / unload');
    return {initial,final};
}

export function values(line) {
    return Object.fromEntries([...line.matchAll(/(\w+)=(\d+(?:\.\d+)?)/g)].map(([,k,v])=>[k,Number(v)]));
}

export function finish({map,path,read}) {
    if(map!=='generated') assert.equal(fingerprint(path),map);
    assert.doesNotMatch(read('server.txt'),/ ERROR |Exception in thread/);
    const db=new DatabaseSync(path('data/local-test.db'),{readOnly:true});
    try {
        const rows=db.prepare("SELECT value FROM player_variables WHERE namespace='fcl' AND key='hub_visibility'").all();
        assert.equal(rows.length,1);
        assert.equal(rows[0].value.trim(),'hidden');
    } finally {db.close()}
    console.log('PASS visibility persisted / map '+map);
}
