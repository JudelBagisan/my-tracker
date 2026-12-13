-- F23. Synthetic users only, no email, no committed fixtures.
begin;
set local statement_timeout='30s';
create temporary table invite_actors(a uuid,b uuid,c uuid,cal uuid,expired jsonb);
insert into invite_actors(a,b,c) values(gen_random_uuid(),gen_random_uuid(),gen_random_uuid());
grant select,update on invite_actors to authenticated;
insert into auth.users(id,aud,role)
    select unnest(array[a,b,c]),'authenticated','authenticated' from invite_actors;
set local role authenticated;
do $$
declare
    actors pg_temp.invite_actors%rowtype;
    target uuid; book uuid; editor jsonb; viewer jsonb; canceled jsonb; result jsonb;
begin
    select * into strict actors from pg_temp.invite_actors;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',actors.a,'role','authenticated')::text,true);
    select id into strict target from public.initialize_personal_collections() where kind='calendar';
    begin perform public.create_invitation(target,'editor'); raise exception 'Personal invitation';
    exception when invalid_parameter_value then null; end;
    target:=public.create_shared_collection(gen_random_uuid(),'calendar','Calendar');
    select id into strict book from public.collections where kind='expense_book';
    begin perform public.create_invitation(target,'owner'); raise exception 'Owner invitation';
    exception when invalid_parameter_value then null; end;
    begin perform public.create_invitation(target,'editor',31); raise exception 'Excess lifetime';
    exception when invalid_parameter_value then null; end;
    begin perform public.remove_member(target,actors.a); raise exception 'Removed owner';
    exception when invalid_parameter_value then null; end;
    begin perform public.set_member_role(target,actors.a,'editor'); raise exception 'Demoted owner';
    exception when invalid_parameter_value then null; end;
    editor:=public.create_invitation(target,'editor');
    viewer:=public.create_invitation(target,'viewer',1);
    canceled:=public.create_invitation(target,'viewer');
    update pg_temp.invite_actors set cal=target,expired=public.create_invitation(target,'viewer');
    result:=public.list_invitations(target);
    if jsonb_array_length(result)<>4 or result::text like '%token%' then raise exception 'Unsafe invitation list'; end if;
    begin perform public.accept_invitation(editor->>'token'); raise exception 'Self acceptance';
    exception when invalid_parameter_value then null; end;
    begin perform public.revoke_invitation(book,(canceled->>'id')::uuid); raise exception 'Wrong collection';
    exception when invalid_parameter_value then null; end;
    perform public.revoke_invitation(target,(canceled->>'id')::uuid);
    perform set_config('request.jwt.claims',jsonb_build_object('sub',actors.b,'role','authenticated')::text,true);
    begin perform public.accept_invitation(repeat('z',64)); raise exception 'Invalid token';
    exception when invalid_parameter_value then null; end;
    begin perform public.accept_invitation(canceled->>'token'); raise exception 'Revoked token';
    exception when invalid_parameter_value then null; end;
    result:=public.accept_invitation(editor->>'token');
    if result is distinct from jsonb_build_object('collection_id',target,'role','editor') then raise exception 'Editor role'; end if;
    begin perform public.accept_invitation(viewer->>'token'); raise exception 'Duplicate member';
    exception when invalid_parameter_value then null; end;
    begin perform public.create_invitation(target,'viewer'); raise exception 'Editor invited';
    exception when insufficient_privilege then null; end;
    begin perform public.list_members(target); raise exception 'Editor listed members';
    exception when insufficient_privilege then null; end;
    begin perform public.list_invitations(target); raise exception 'Editor listed codes';
    exception when insufficient_privilege then null; end;
    begin perform public.revoke_invitation(target,(viewer->>'id')::uuid); raise exception 'Editor revoked';
    exception when insufficient_privilege then null; end;
    begin perform public.set_member_role(target,actors.b,'owner'); raise exception 'Editor self promotion';
    exception when insufficient_privilege then null; end;
    begin perform public.remove_member(target,actors.a); raise exception 'Editor removed owner';
    exception when insufficient_privilege then null; end;
    begin perform 1 from app_private.invitations; raise exception 'Direct token access';
    exception when insufficient_privilege then null; end;
    begin perform 1 from app_private.membership_audit; raise exception 'Direct audit access';
    exception when insufficient_privilege then null; end;
    if public.pull_activities(target,0,10)<>'[]'::jsonb then raise exception 'Expected an empty calendar'; end if;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',actors.c,'role','authenticated')::text,true);
    begin perform public.accept_invitation(editor->>'token'); raise exception 'Reused token';
    exception when invalid_parameter_value then null; end;
    perform public.accept_invitation(viewer->>'token');
    perform set_config('request.jwt.claims',jsonb_build_object('sub',actors.a,'role','authenticated')::text,true);
    if jsonb_array_length(public.list_members(target))<>3 then raise exception 'Unexpected membership'; end if;
    begin perform public.set_member_role(target,actors.b,'owner'); raise exception 'Transferred ownership';
    exception when invalid_parameter_value then null; end;
    perform public.set_member_role(target,actors.b,'viewer');
    perform public.remove_member(target,actors.c);
    if not (public.list_members(target) @> jsonb_build_array(jsonb_build_object('role','viewer','user_id',actors.b)))
        or jsonb_array_length(public.list_members(target))<>2 then raise exception 'Roles or removal'; end if;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',actors.c,'role','authenticated')::text,true);
    begin perform public.accept_invitation(viewer->>'token'); raise exception 'Rejoined with used code';
    exception when invalid_parameter_value then null; end;
end $$;
reset role;
update app_private.invitations i set created_at=clock_timestamp()-interval '2 days',expires_at=clock_timestamp()-interval '1 day'
    from pg_temp.invite_actors t where i.id=(t.expired->>'id')::uuid and i.collection_id=t.cal and i.created_by=t.a;
do $$
declare t pg_temp.invite_actors%rowtype;
begin
    select * into strict t from pg_temp.invite_actors;
    if not exists (select 1 from app_private.invitations where collection_id=t.cal
        and token_hash=sha256(convert_to(t.expired->>'token','UTF8'))) then raise exception 'Hash mismatch'; end if;
    if (select count(*) from app_private.membership_audit where collection_id=t.cal)<>9
        or (select count(*) from app_private.membership_audit where collection_id=t.cal and action='accepted'
            and actor_id=member_id and actor_id in (t.b,t.c))<>2
        or exists(select 1 from app_private.membership_audit where collection_id=t.cal and action<>'accepted' and actor_id<>t.a)
        then raise exception 'Audit mismatch'; end if;
end $$;
set local role authenticated;
do $$
declare t pg_temp.invite_actors%rowtype;
begin
    select * into strict t from pg_temp.invite_actors;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',t.c,'role','authenticated')::text,true);
    begin perform public.accept_invitation(t.expired->>'token'); raise exception 'Expired code';
    exception when invalid_parameter_value then null; end;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',t.a,'role','authenticated')::text,true);
    if public.list_invitations(t.cal)<>'[]'::jsonb then raise exception 'Inactive codes still listed'; end if;
end $$;
reset role;
select 'PASS membership, invitation expiry, role checks and auditing' as result;
rollback;
