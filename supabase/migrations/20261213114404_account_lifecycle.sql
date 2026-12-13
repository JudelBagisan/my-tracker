-- F28. Profile reads and edits remain subject to the caller's own-row policies.
create function public.account_profile(p_name text default null, p_zone text default null)
returns jsonb language plpgsql security invoker set search_path = '' as $$
declare actor uuid := auth.uid();
begin
    if actor is null then raise insufficient_privilege; end if;
    if (p_name is null) <> (p_zone is null) then raise invalid_parameter_value; end if;
    if p_name is not null then
        insert into public.profiles(id,display_name,timezone) values(actor,btrim(p_name),p_zone)
        on conflict(id) do update set display_name=excluded.display_name, timezone=excluded.timezone;
    elsif not exists (select 1 from public.profiles where id=actor) then
        insert into public.profiles(id) values(actor) on conflict(id) do nothing;
    end if;
    return (select jsonb_build_object('name',display_name,'zone',timezone) from public.profiles where id=actor);
end $$;

-- No new column grants. Only the owner RPC may move a shared collection to a current editor.
create or replace function app_private.guard_collection_write()
returns trigger language plpgsql security invoker set search_path = '' as $$
begin
    if new.id is distinct from old.id or new.kind is distinct from old.kind
        or new.is_personal is distinct from old.is_personal or new.created_at is distinct from old.created_at then
        raise check_violation;
    end if;
    if old.owner_id is distinct from new.owner_id and
        (old.is_personal or old.deleted_at is not null or auth.uid() is distinct from old.owner_id or
         not exists(select 1 from public.memberships where collection_id=old.id and user_id=new.owner_id and role='editor'))
    then raise check_violation; end if;
    new.updated_at := statement_timestamp();
    new.revision := old.revision + 1;
    return new;
end $$;

alter table app_private.membership_audit drop constraint membership_audit_action_check,
    add constraint membership_audit_action_check check
        (action in ('issued','revoked','accepted','role_changed','removed','transferred'));

create function app_private.transfer_collection(p_collection uuid,p_editor uuid)
returns void language plpgsql security definer set search_path = '' as $$
declare actor uuid := auth.uid();
begin
    if actor is null or actor=p_editor or not exists (
        select 1 from public.collections where id=p_collection and owner_id=actor and not is_personal
    ) then raise insufficient_privilege; end if;
    -- Serialize against deletion of the incoming owner before locking the collection.
    perform 1 from public.profiles where id=p_editor for key share;
    perform app_private.lock_collection_owner(p_collection);
    perform 1 from public.memberships where collection_id=p_collection and user_id=p_editor and role='editor' for update;
    if not found then raise insufficient_privilege; end if;
    update public.collections set owner_id=p_editor where id=p_collection;
    update public.memberships set role=case when user_id=actor then 'editor' else 'owner' end
        where collection_id=p_collection and user_id in (actor,p_editor);
    update app_private.invitations set revoked_at=clock_timestamp()
        where collection_id=p_collection and revoked_at is null and accepted_at is null;
    insert into app_private.membership_audit(collection_id,actor_id,action,member_id)
        values(p_collection,actor,'transferred',p_editor);
end $$;

create function app_private.delete_my_account(p_confirm_user uuid)
returns text language plpgsql security definer set search_path = '' as $$
declare actor uuid := auth.uid();
    claims jsonb := current_setting('request.jwt.claims',true)::jsonb;
begin
    if actor is null or p_confirm_user is distinct from actor then raise insufficient_privilege; end if;
    if not exists (select 1 from auth.sessions s where s.id=(claims->>'session_id')::uuid
        and s.user_id=actor and s.created_at > clock_timestamp()-interval '5 minutes'
        and (s.not_after is null or s.not_after>clock_timestamp())
        and claims->'amr' @> '[{"method":"password"}]'::jsonb)
    then return 'reauth'; end if;
    perform 1 from public.profiles where id=actor for update;
    perform 1 from public.collections where owner_id=actor order by id for update;
    -- Separate statement after waiting: see any membership accepted before acquiring the lock.
    if exists (select 1 from public.collections c join public.memberships m on m.collection_id=c.id
        where c.owner_id=actor and m.user_id<>actor) then return 'transfer_required'; end if;
    delete from auth.users where id=actor;
    if not found then raise insufficient_privilege; end if;
    return 'deleted';
end $$;

create function public.transfer_collection(p_collection uuid,p_editor uuid)
returns void language sql security invoker set search_path = '' as $$
    select app_private.transfer_collection(p_collection,p_editor) $$;
create function public.delete_my_account(p_confirm_user uuid)
returns text language sql security invoker set search_path = '' as $$
    select app_private.delete_my_account(p_confirm_user) $$;

revoke all on function public.account_profile(text,text),public.transfer_collection(uuid,uuid),
    app_private.transfer_collection(uuid,uuid),public.delete_my_account(uuid),app_private.delete_my_account(uuid)
    from public,anon,authenticated,service_role;
grant execute on function public.account_profile(text,text),public.transfer_collection(uuid,uuid),
    app_private.transfer_collection(uuid,uuid),public.delete_my_account(uuid),app_private.delete_my_account(uuid)
    to authenticated;
