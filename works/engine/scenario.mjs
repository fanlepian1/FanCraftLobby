// 复用上一阶段相同的 50 人负载。内存窗口结束后再执行物品交互，便于区分两类测量。
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {setTimeout as delay} from 'node:timers/promises';

export function checkVariables(path) {
    const db=new DatabaseSync(path('data/local-test.db'),{readOnly:true});
    try {
        const rows=db.prepare("select name,value from players join player_variables using(uuid) where namespace='fcl' and key='inspections'").all();
        assert.equal(rows.length,1);
        assert.equal(rows[0].name,'FclProbe0');
        assert.equal(rows[0].value.trim(),'1');
    } finally {db.close()}
}

export async function test({client,command,read,write,path}) {
    const file='modules/shared/engine.yml', permissions='configs/permissions.yml';
    const defaults=read(file);
    const inspect=()=>command('diagnostics',/DIAGNOSTICS [^\r\n]*chunks=\d+/);
    const state=async pattern=>{
        for(let i=0;i<20;i++) {
            await delay(120);
            const line=await inspect();
            if(pattern.test(line)) return;
            if(i===19) assert.match(line,pattern);
        }
    };
    await state(/engineUsers=50 pending=0 actionsOk=50 denied=0 failed=0/);
    client.send('demo');
    await state(/actionsOk=50 denied=1 failed=0/);
    write(permissions,read(permissions).replace('default-permissions: []','default-permissions: [fcl.demo, fcl.action.give]'));
    write(file,defaults.replace('give:fcl:item/compass','give:fcl:item/missing'));
    await command('reload',/REJECTED .*missing/);
    client.send('demo');
    await state(/actionsOk=50 denied=2 failed=0/);
    write(file,defaults);
    await command('reload',/RELOAD OK/);
    client.send('demo');
    await state(/actionsOk=51 denied=2 failed=0/);
    client.send('use');
    await state(/pending=0 actionsOk=52 denied=2 failed=0/);
    checkVariables(path);
    write(file,defaults.replace('delay:2t','delay:10s').replace('player.inspections','session.test'));
    await command('reload',/RELOAD OK/);
    await delay(1100);
    client.send('use');
    await state(/pending=1 actionsOk=52/);
    write(file,defaults);
    await command('reload',/RELOAD OK/);
    await state(/pending=0 actionsOk=52 denied=2 failed=0 cancelled=1/);
    console.log('PASS engine / atomic reload / command permissions / compass / saved variable / delay cancellation');
}
