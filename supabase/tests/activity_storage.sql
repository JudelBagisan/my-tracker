-- F17 fixtures exist only inside this rolled-back transaction.
begin;
set local statement_timeout = '30s';
create temporary table activity_fixture(actor uuid, other_actor uuid, timed uuid, floating uuid);
insert into activity_fixture values(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),gen_random_uuid());
grant select on activity_fixture to authenticated;
insert into auth.users(id,aud,role)
  select actor,'authenticated','authenticated' from activity_fixture
  union all select other_actor,'authenticated','authenticated' from activity_fixture;
set local role authenticated;
do $$
declare f record;
begin
    select * into f from pg_temp.activity_fixture;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',f.actor,'role','authenticated')::text,true);
    perform public.initialize_personal_collections();
    perform set_config('request.jwt.claims',jsonb_build_object('sub',f.other_actor,'role','authenticated')::text,true);
    perform public.initialize_personal_collections();
end $$;
reset role;
do $$
declare
    f record; cal uuid; book uuid; change text;
begin
    select * into f from pg_temp.activity_fixture;
    select id into strict cal from public.collections where owner_id=f.actor and kind='calendar';
    select id into strict book from public.collections where owner_id=f.actor and kind='expense_book';
    insert into public.activities(id,calendar_id,title,created_by,starts_at,ends_at,timezone)
        values (f.timed,cal,'Visit',f.actor,'2026-12-31 23:30+08','2027-01-01 00:15+08','Asia/Manila');
    insert into public.activities(id,calendar_id,title,created_by,activity_date)
        values (f.floating,cal,'Holiday',f.actor,'2027-01-01');
    foreach change in array array[
        'title=''''','status=''INVALID''','activity_date=current_date','timezone=null','timezone=''Bad/City''',
        'ends_at=starts_at','ends_at=starts_at-interval ''1 minute''','starts_at=null',
        'id=gen_random_uuid()',format('calendar_id=%L',book),format('created_by=%L',f.other_actor)
    ] loop
        begin
            execute 'update public.activities set ' || change || ' where id=$1' using f.timed;
            raise exception 'Bad update accepted %',change;
        exception when check_violation then null;
        end;
    end loop;
    begin
        insert into public.activities(id,calendar_id,title,created_by,activity_date)
            values (gen_random_uuid(),book,'Invalid',f.actor,current_date);
        raise exception 'Accepted expense book';
    exception when check_violation then null;
    end;
    update public.activities set status='COMPLETED' where id=f.timed;
    if has_table_privilege('anon','public.activities','SELECT,INSERT,UPDATE,DELETE')
        or has_table_privilege('authenticated','public.activities','INSERT,UPDATE,DELETE') then
        raise exception 'Unsafe grants';
    end if;
end $$;
set local role authenticated;
do $$
declare f record;
begin
    select * into f from pg_temp.activity_fixture;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',f.actor,'role','authenticated')::text,true);
    if not exists (select from public.activities where id=f.timed and status='COMPLETED' and revision=2
        and (starts_at at time zone timezone) = timestamp '2026-12-31 23:30') or not exists
        (select from public.activities where id=f.floating and activity_date=date '2027-01-01') then
        raise exception 'Owner read failed';
    end if;
    begin
        delete from public.activities where id=f.timed;
        raise exception 'Direct write allowed';
    exception when insufficient_privilege then null;
    end;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',f.other_actor,'role','authenticated')::text,true);
    if exists (select from public.activities where id in (f.timed,f.floating)) then
        raise exception 'Cross-account disclosure';
    end if;
end $$;
reset role;
update public.activities set deleted_at=now() where id=(select timed from activity_fixture);
set local role authenticated;
do $$
declare f record;
begin
    select * into f from pg_temp.activity_fixture;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',f.actor,'role','authenticated')::text,true);
    if exists (select from public.activities where id=f.timed) then raise exception 'Visible tombstone'; end if;
end $$;
reset role;
select 'Activity validation, privileges, owner isolation and deletion passed' as outcome;
rollback;
