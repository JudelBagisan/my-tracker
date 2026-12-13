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
      create table auth.sessions(id uuid primary key,user_id uuid references auth.users(id) on delete cascade,
        created_at timestamptz,not_after timestamptz);
      create function auth.uid() returns uuid language sql stable as $$
        select (current_setting('request.jwt.claims',true)::jsonb->>'sub')::uuid $$;
      grant usage on schema auth to authenticated;`)
    for (const name of fs.readdirSync('supabase/migrations').filter(n=>n.endsWith('.sql')).sort())
      await admin.query(fs.readFileSync('supabase/migrations/'+name,'utf8'))
    await admin.query(fs.readFileSync('supabase/tests/activity_storage.sql','utf8'))
    console.log('PASS activity model and isolation')
    await admin.query(fs.readFileSync('supabase/tests/activity_sync.sql','utf8'))
    console.log('PASS activity history, replay and isolation')
    await admin.query(fs.readFileSync('supabase/tests/membership_invitations.sql','utf8'))
    console.log('PASS invitation lifecycle, isolation and audit')
    await admin.query(fs.readFileSync('supabase/tests/collaborative_access.sql','utf8'))
    console.log('PASS shared access matrix, isolation and revocation')
    await admin.query(fs.readFileSync('supabase/tests/account_lifecycle.sql','utf8'))
    console.log('PASS profile privacy, transfer and account deletion')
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
    const { id: calendar } = (await a.query("select id from public.collections where kind='calendar'")).rows[0]
    const event = { id: randomUUID(), calendar_id: calendar, version: 1, action: 'upsert_activity',
      expected_revision: null, title: 'Visit', activity_date: '2026-12-31', starts_at: null, ends_at: null,
      timezone: null, status: 'SCHEDULED', notes: '', location: '' }
    const save = async (client, body, key = randomUUID()) =>
      (await client.query('select public.apply_activity($1,$2) as ack', [key, body])).rows[0].ack
    const history = async (client, after = 0) =>
      (await client.query('select public.pull_activities($1,$2,10) as page', [calendar, after])).rows[0].page
    const key = randomUUID()
    const created = await Promise.all([save(a, event, key), save(b, event, key)])
    assert.equal(created[0].revision, 1)
    assert.deepEqual(created[0], created[1])
    const changed = { ...event, expected_revision: 1, title: 'Revised' }
    const race = await Promise.all([save(a, changed), save(b, { ...changed, title: 'Other' })])
    assert.deepEqual(race.map(r => r.status).sort(), ['applied', 'conflict'])
    assert.equal((await history(a)).length, 2)
    await a.query('begin')
    const canceled = await save(a, { ...changed, expected_revision: 2, status: 'CANCELED' })
    assert.equal(canceled.cursor, 3)
    assert.deepEqual(await history(b, 2), [])
    await a.query('commit')
    assert.equal((await history(b, 2))[0].activity.status, 'CANCELED')
    const removed = await save(b, { ...event, action: 'delete_activity', expected_revision: 3 })
    assert.equal(removed.cursor, 4)
    assert.ok((await history(a, 3))[0].activity.deleted_at)
    assert.deepEqual(await history(a), await history(b))
    console.log('PASS concurrent calendar writes, lost receipt, cancellation and removal')
    const sharedBook = randomUUID()
    await a.query("select public.create_shared_collection($1,'expense_book','Race')", [sharedBook])
    const { invite } = (await a.query("select public.create_invitation($1,'editor') as invite", [sharedBook])).rows[0]
    const actors = [randomUUID(), randomUUID()]
    await admin.query('insert into auth.users(id) values ($1),($2)', actors)
    for (const [i, client] of [a,b].entries()) {
      await client.query("select set_config('request.jwt.claims',$1,false)", [JSON.stringify({sub:actors[i]})])
    }
    const results = await Promise.allSettled([a,b].map(client =>
      client.query('select public.accept_invitation($1)', [invite.token])))
    assert.equal(results.filter(r => r.status === 'fulfilled').length, 1)
    assert.equal(results.find(r => r.status === 'rejected').reason.code, '22023')
    const winner = actors[results.findIndex(r => r.status === 'fulfilled')]
    assert.deepEqual((await admin.query("select user_id from public.memberships where collection_id=$1 and role<>'owner'", [sharedBook])).rows,
      [{user_id:winner}])
    assert.deepEqual((await admin.query("select actor_id from app_private.membership_audit where invitation_id=$1 and action='accepted'", [invite.id])).rows,
      [{actor_id:winner}])
    console.log('PASS concurrent acceptance admits exactly one member')
    // The editor waits on an uncommitted removal. Once the lock is released it must recheck the role.
    const editor = [a,b][actors.indexOf(winner)]
    await admin.query('begin')
    await admin.query('set local role authenticated')
    await admin.query('select public.remove_member($1,$2)', [sharedBook,winner])
    const pendingEdit = editor.query('select public.apply_expense($1,$2)', [randomUUID(), {...change(), book_id:sharedBook}])
    const denied = assert.rejects(pendingEdit, {code:'42501'})
    const lockCheck = await admin.query('select $1::int = any(pg_blocking_pids($2)) as waiting from pg_sleep(0.15)',
      [admin.processID,editor.processID])
    assert.equal(lockCheck.rows[0].waiting, true)
    await admin.query('commit')
    await denied
    assert.equal((await admin.query('select id from public.expenses where book_id=$1',[sharedBook])).rowCount, 0)
    console.log('PASS removed editor cannot write after owner commits revocation')
    console.log('Passed concurrent commit ordering, cursor visibility, stale writes and duplicate requests.')
  } finally { await Promise.allSettled([a.end(),b.end(),admin.end()]) }
}
main().catch(e=>{ console.error(e.message); process.exitCode=1 })
