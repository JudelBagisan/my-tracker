// Run against a fresh, disposable loopback PostgreSQL instance only.
// Set PGPORT, PGUSER, PGPASSWORD, and NODE_PATH pointing at a local install of pg.
const { Client } = require('pg')
const { randomUUID } = require('node:crypto')
const fs = require('node:fs')
const assert = require('node:assert/strict')
const connect = () => new Client({ host: '127.0.0.1', database: 'postgres', port: Number(process.env.PGPORT) })
async function main() {
  const [admin, a, b] = [connect(), connect(), connect()]
  try {
    await Promise.all([admin.connect(),a.connect(),b.connect()])
    await admin.query(`create role authenticated; create role anon; create role service_role;
      create schema auth; create table auth.users(id uuid primary key,aud text,role text);
      create function auth.uid() returns uuid language sql stable as $$
        select (current_setting('request.jwt.claims',true)::jsonb->>'sub')::uuid $$;
      grant usage on schema auth to authenticated;`)
    for (const name of fs.readdirSync('supabase/migrations').filter(n=>n.endsWith('.sql')).sort())
      await admin.query(fs.readFileSync('supabase/migrations/'+name,'utf8'))
    await admin.query(fs.readFileSync('supabase/tests/activity_storage.sql','utf8'))
    console.log('PASS activity model and isolation')
    const user = randomUUID()
    await admin.query('insert into auth.users(id) values ($1)',[user])
    for (const client of [a,b]) {
      await client.query('set role authenticated')
      await client.query("select set_config('request.jwt.claims',$1,false)",[JSON.stringify({sub:user})])
    }
    const {id:book}=(await a.query("select id from public.initialize_personal_collections() where kind='expense_book'")).rows[0]
    const change=()=>({id:randomUUID(),book_id:book,action:'upsert_expense',version:1,expected_revision:null,
      date:'2026-12-12',currency:'PHP',payment_method:'CASH',note:'',
      items:[{id:randomUUID(),name:'Test',unit_price_centavos:12,quantity:2}]})
    const write=async(client,body,op=randomUUID())=>(await client.query('select public.apply_expense($1,$2) as ack',[op,body])).rows[0].ack
    const page=async(cursor)=>(await admin.query('select public.pull_expenses($1,$2,1) as page',[book,cursor])).rows[0].page
    await admin.query("select set_config('request.jwt.claims',$1,false)",[JSON.stringify({sub:user})])
    await a.query('begin')
    const first=change(), ack=await write(a,first)
    assert.equal(ack.status,'applied')
    const second=write(b,change())
    const blocked = await admin.query('select $1::int = any(pg_blocking_pids($2)) as waiting from pg_sleep(0.15)',[a.processID,b.processID])
    assert.equal(blocked.rows[0].waiting,true)
    assert.deepEqual(await page(0),[])
    await a.query('commit')
    assert.equal((await second).cursor,2)
    assert.equal((await page(0))[0].cursor,1)
    assert.equal((await page(1))[0].cursor,2)
    const edit={...first,expected_revision:ack.revision,note:'edit'}
    const edits=await Promise.all([write(a,edit),write(b,{...edit,note:'competing'})])
    assert.deepEqual(edits.map(r=>r.status).sort(),['applied','conflict'])
    const op=randomUUID(), same=change()
    const retries=await Promise.all([write(a,same,op),write(b,same,op)])
    assert.equal(retries[0].cursor,4)
    assert.deepEqual(retries[0],retries[1])
    assert.deepEqual(await page(4),[])
    console.log('Passed concurrent commit ordering, cursor visibility, stale writes and duplicate requests.')
  } finally { await Promise.allSettled([a.end(),b.end(),admin.end()]) }
}
main().catch(e=>{ console.error(e.message); process.exitCode=1 })
