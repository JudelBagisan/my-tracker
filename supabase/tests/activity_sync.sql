-- Rollback-only RPC checks for F18.
begin;
set local statement_timeout='30s';
create temporary table agenda_accounts(a uuid, b uuid);
insert into agenda_accounts values(gen_random_uuid(), gen_random_uuid());
grant select on agenda_accounts to authenticated;
insert into auth.users(id,aud,role)
    select a,'authenticated','authenticated' from agenda_accounts
    union all select b,'authenticated','authenticated' from agenda_accounts;
set local role authenticated;
do $$
declare
    actor uuid; other_actor uuid; cal uuid; op uuid:=gen_random_uuid(); event_id uuid:=gen_random_uuid();
    body jsonb; ack jsonb; page jsonb; removal jsonb;
begin
    select a,b into actor,other_actor from pg_temp.agenda_accounts;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',actor,'role','authenticated')::text,true);
    select id into strict cal from public.initialize_personal_collections() where kind='calendar';
    body:=jsonb_build_object('action','upsert_activity','version',1,'id',event_id,'calendar_id',cal,
        'expected_revision',null,'title','Holiday','location','','notes','','activity_date','2026-12-31',
        'starts_at',null,'ends_at',null,'timezone',null,'status','SCHEDULED','reminder',true);
    ack:=public.apply_activity(op,body);
    if ack->>'revision' is distinct from '1' or ack->>'cursor' is distinct from '1' or
        public.apply_activity(op,body) is distinct from ack then raise exception 'Creation or replay'; end if;
    if public.apply_activity(op,body||'{"title":"Other"}')->>'status' is distinct from 'invalid'
        then raise exception 'Operation reuse'; end if;
    if public.apply_activity(gen_random_uuid(),body)->>'status' is distinct from 'conflict'
        then raise exception 'Stale creation'; end if;
    body:=body||jsonb_build_object('expected_revision',1,'activity_date',null,'timezone','Asia/Manila',
        'status','CANCELED','starts_at','2026-12-31T15:45:00Z','ends_at','2026-12-31T16:15:00Z');
    if public.apply_activity(gen_random_uuid(),body||'{"ends_at":"2026-12-31T15:00:00Z"}')->>'status'
        is distinct from 'invalid' then raise exception 'Invalid end'; end if;
    if public.apply_activity(gen_random_uuid(),body)->>'revision' is distinct from '2' then raise exception 'Update'; end if;
    page:=public.pull_activities(cal,0,1);
    if jsonb_array_length(page)<>1 or page#>>'{0,activity,activity_date}' is distinct from '2026-12-31'
        or (page#>'{0,activity}') ? 'reminder' then raise exception 'Snapshot or privacy'; end if;
    removal:=jsonb_build_object('action','delete_activity','version',1,'id',event_id,'calendar_id',cal,'expected_revision',2);
    if public.apply_activity(gen_random_uuid(),removal)->>'revision' is distinct from '3'
        then raise exception 'Delete'; end if;
    if public.apply_activity(gen_random_uuid(),body||'{"expected_revision":3}')->>'status' is distinct from 'conflict'
        then raise exception 'Resurrection'; end if;
    page:=public.pull_activities(cal,1,10);
    if jsonb_array_length(page)<>2 or page#>>'{0,activity,status}' is distinct from 'CANCELED'
        or page#>>'{1,activity,deleted_at}' is null or public.pull_activities(cal,3,10)<>'[]'::jsonb
        then raise exception 'Cursor or cancellation'; end if;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',other_actor,'role','authenticated')::text,true);
    perform public.initialize_personal_collections();
    begin
        perform public.pull_activities(cal,0,10);
        raise exception 'Unauthorized read';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.apply_activity(op,body);
        raise exception 'Unauthorized write';
    exception when insufficient_privilege then null;
    end;
end $$;
reset role;
select 'Activity RPC validation, replay, cancellation, deletion, isolation and cursor tests passed' as result;
rollback;
