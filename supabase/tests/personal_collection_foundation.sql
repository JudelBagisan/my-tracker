-- Run as a database administrator on the development project, in ONE request.
-- All fixtures, helper functions and writes roll back. No email or password is created.
begin;
set local statement_timeout = '30s';
create temporary table f04_users (slot text primary key, id uuid not null);
insert into f04_users values ('a', gen_random_uuid()), ('b', gen_random_uuid());
create temporary table f04_results (label text primary key);
create temporary table f04_original_collections (id uuid primary key);
grant select on f04_users, f04_original_collections to authenticated, anon;
grant insert on f04_results, f04_original_collections to authenticated, anon;

create function pg_temp.check_true(condition boolean, label text)
returns void language plpgsql security invoker as $$
begin
    if condition is distinct from true then raise exception 'FAIL: %', label; end if;
    insert into pg_temp.f04_results values (label);
end;
$$;
create function pg_temp.check_rejected(command text, expected_state text, label text)
returns void language plpgsql security invoker as $$
declare actual_state text;
begin
    begin
        execute command;
    exception when others then
        get stacked diagnostics actual_state = returned_sqlstate;
    end;
    if actual_state is distinct from expected_state then
        raise exception 'FAIL: % (expected %, got %)', label, expected_state, coalesce(actual_state, 'success');
    end if;
    insert into pg_temp.f04_results values (label);
end;
$$;

insert into auth.users(id, aud, role)
    select id, 'authenticated', 'authenticated' from pg_temp.f04_users;

set local role anon;
do $$ begin
    perform pg_temp.check_rejected('select * from public.profiles', '42501', 'anon cannot read profiles');
    perform pg_temp.check_rejected('select * from public.collections', '42501', 'anon cannot read collections');
    perform pg_temp.check_rejected('select * from public.memberships', '42501', 'anon cannot read memberships');
    perform pg_temp.check_rejected('select public.initialize_personal_collections()', '42501', 'anon cannot initialize');
end $$;
reset role;

set local role authenticated;
do $$ begin
    perform set_config('request.jwt.claims', '{}', true);
    perform pg_temp.check_true((select count(*) = 0 from public.profiles), 'missing subject sees no profiles');
    perform pg_temp.check_true((select count(*) = 0 from public.collections), 'missing subject sees no collections');
    perform pg_temp.check_rejected('select public.initialize_personal_collections()', '42501', 'missing subject cannot initialize');
end $$;

do $$
declare user_a uuid := (select id from pg_temp.f04_users where slot = 'a');
begin
    perform set_config('request.jwt.claims', jsonb_build_object('sub', user_a, 'role', 'authenticated')::text, true);
    perform public.initialize_personal_collections();
    insert into pg_temp.f04_original_collections select id from public.collections;
    perform public.initialize_personal_collections();
    perform pg_temp.check_true((select count(*) = 1 from public.profiles), 'A gets one profile after retry');
    perform pg_temp.check_true((select count(*) = 2 from public.collections), 'A gets exactly two collections after retry');
    perform pg_temp.check_true((select count(*) = 2 from public.memberships), 'A gets exactly two owner memberships after retry');
    perform pg_temp.check_true((select count(*) = 2 from public.collections c join pg_temp.f04_original_collections o using (id)), 'retry preserves collection identifiers');
    perform pg_temp.check_true((select count(distinct kind) = 2 from public.collections), 'personal book and calendar have distinct types');
    perform pg_temp.check_true((select bool_and(user_id = user_a and role = 'owner') from public.memberships), 'initial memberships belong only to owner');
    update public.profiles set display_name = 'Test name', timezone = 'Asia/Tokyo' where id = user_a;
    update public.collections set name = 'Renamed book' where kind = 'expense_book';
    perform public.initialize_personal_collections();
    perform pg_temp.check_true((select display_name = 'Test name' and timezone = 'Asia/Tokyo' and revision = 2 from public.profiles), 'retry preserves profile edits and server revision');
    perform pg_temp.check_true((select name = 'Renamed book' and revision = 2 from public.collections where kind = 'expense_book'), 'retry preserves collection edits and server revision');
    perform pg_temp.check_rejected('update public.profiles set timezone = ''Definitely/Invalid''', '22023', 'invalid timezone is rejected');
    perform pg_temp.check_rejected('update public.collections set name = ''   ''', '23514', 'blank collection name is rejected');
    perform pg_temp.check_rejected('update public.profiles set revision = 900', '42501', 'client cannot forge profile revision');
    perform pg_temp.check_rejected('update public.collections set revision = 900', '42501', 'client cannot forge collection revision');
    perform pg_temp.check_rejected('update public.collections set kind = ''calendar''', '42501', 'client cannot change collection type');
    perform pg_temp.check_rejected('update public.collections set is_personal = false', '42501', 'client cannot reclassify personal collection');
    perform pg_temp.check_rejected('update public.collections set deleted_at = now()', '42501', 'client cannot bypass future deletion protocol');
    perform pg_temp.check_rejected('update public.collections set id = gen_random_uuid()', '42501', 'client cannot change collection identity');
    perform pg_temp.check_rejected('update public.memberships set role = ''editor''', '42501', 'client cannot change membership roles');
    perform pg_temp.check_rejected('delete from public.memberships', '42501', 'client cannot remove owner membership');
    perform pg_temp.check_rejected('delete from public.collections', '42501', 'client cannot hard-delete collections');
    perform pg_temp.check_rejected('delete from public.profiles', '42501', 'client cannot hard-delete profiles');
    perform pg_temp.check_rejected(format('insert into public.collections(owner_id,kind,name,is_personal) values (%L,''calendar'',''Shared'',false)', user_a), '42501', 'shared collection creation is not enabled');
    perform pg_temp.check_rejected(format('insert into public.collections(owner_id,kind,name) values (%L,''calendar'',''Duplicate'')', user_a), '23505', 'unique personal identity prevents duplicate calendar');
end $$;

do $$
declare
    user_a uuid := (select id from pg_temp.f04_users where slot = 'a');
    user_b uuid := (select id from pg_temp.f04_users where slot = 'b');
    other_collection uuid := (select id from pg_temp.f04_original_collections limit 1);
    affected integer;
begin
    perform set_config('request.jwt.claims', jsonb_build_object('sub', user_b, 'role', 'authenticated')::text, true);
    perform public.initialize_personal_collections();
    perform public.initialize_personal_collections();
    perform pg_temp.check_true((select count(*) = 1 from public.profiles), 'B sees only one profile');
    perform pg_temp.check_true((select count(*) = 2 from public.collections), 'B sees only two collections');
    perform pg_temp.check_true((select count(*) = 2 from public.memberships), 'B sees only own memberships');
    perform pg_temp.check_true((select count(*) = 0 from public.collections where owner_id = user_a), 'B cannot read A collections');
    perform pg_temp.check_true((select count(*) = 0 from public.profiles where id = user_a), 'B cannot read A profile');
    update public.collections set name = 'Attack' where owner_id = user_a;
    get diagnostics affected = row_count;
    perform pg_temp.check_true(affected = 0, 'B cannot rename A collections');
    update public.profiles set display_name = 'Attack' where id = user_a;
    get diagnostics affected = row_count;
    perform pg_temp.check_true(affected = 0, 'B cannot edit A profile');
    perform pg_temp.check_rejected(format('update public.collections set owner_id = %L', user_a), '42501', 'B cannot transfer collection ownership');
    perform pg_temp.check_rejected(format('update public.profiles set id = %L', user_a), '42501', 'B cannot transfer profile identity');
    perform pg_temp.check_rejected(format('insert into public.collections(owner_id,kind,name) values (%L,''calendar'',''Attack'')', user_a), '42501', 'B cannot insert collections for A');
    perform pg_temp.check_rejected(format('insert into public.profiles(id) values (%L)', user_a), '42501', 'B cannot insert A profile');
    perform pg_temp.check_rejected(format('insert into public.memberships(collection_id,user_id,role) values (%L,%L,''owner'')', other_collection, user_b), '42501', 'B cannot join A collection');
    perform pg_temp.check_rejected(format('insert into public.memberships(collection_id,user_id,role) select id,%L,''editor'' from public.collections limit 1', user_a), '42501', 'B cannot grant A collaborator access');
    perform pg_temp.check_rejected('insert into public.memberships(collection_id,user_id,role) select id,owner_id,''editor'' from public.collections limit 1', '42501', 'self-insert cannot choose editor role');

    perform set_config('request.jwt.claims', jsonb_build_object('sub', user_a, 'role', 'authenticated')::text, true);
    perform pg_temp.check_true((select count(*) = 0 from public.collections where owner_id = user_b), 'A cannot read B collections');
    update public.collections set name = 'Attack' where owner_id = user_b;
    get diagnostics affected = row_count;
    perform pg_temp.check_true(affected = 0, 'A cannot rename B collections');
    perform pg_temp.check_true((select name = 'Renamed book' from public.collections where kind = 'expense_book'), 'rejected attacks leave owner data intact');
end $$;
reset role;

do $$ begin
    perform pg_temp.check_true((select count(*) = 2 from public.profiles where id in (select id from pg_temp.f04_users)), 'exactly two fixture profiles exist');
    perform pg_temp.check_true((select count(*) = 4 from public.collections where owner_id in (select id from pg_temp.f04_users)), 'exactly four fixture collections exist');
    perform pg_temp.check_true((select count(*) = 4 from public.memberships where user_id in (select id from pg_temp.f04_users)), 'exactly four fixture memberships exist');
    perform pg_temp.check_true((select bool_and(relrowsecurity and relforcerowsecurity) from pg_class where oid in ('public.profiles'::regclass,'public.collections'::regclass,'public.memberships'::regclass)), 'RLS enabled and forced on all exposed tables');
    perform pg_temp.check_true((select not prosecdef and proconfig @> array['search_path=""'] from pg_proc where oid='public.initialize_personal_collections()'::regprocedure), 'initialization is invoker with fixed search path');
end $$;
select jsonb_build_object('passed', count(*), 'checks', jsonb_agg(label order by label), 'fixtures', 'rolled back after this result') as test_result from pg_temp.f04_results;
rollback;
