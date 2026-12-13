-- F23. Membership management only. Record policies and sync endpoints stay owner-only.
create table app_private.invitations (
    id uuid primary key default gen_random_uuid(),
    collection_id uuid not null references public.collections(id) on delete cascade,
    token_hash bytea not null unique check (octet_length(token_hash)=32),
    role text not null check (role in ('editor','viewer')),
    created_by uuid not null,
    created_at timestamptz not null default clock_timestamp(),
    expires_at timestamptz not null,
    accepted_by uuid,
    accepted_at timestamptz,
    revoked_at timestamptz,
    check (expires_at > created_at),
    check ((accepted_at is null) = (accepted_by is null)),
    check (accepted_at is null or (accepted_at < expires_at and revoked_at is null and accepted_by <> created_by))
);
create index invitations_collection_expiry on app_private.invitations(collection_id,expires_at);

-- Preserve historical actor IDs even if an account is later removed. No token, email or profile snapshot.
create table app_private.membership_audit (
    id bigint generated always as identity primary key,
    collection_id uuid not null references public.collections(id) on delete cascade,
    actor_id uuid not null,
    action text not null check (action in ('issued','revoked','accepted','role_changed','removed')),
    invitation_id uuid,
    member_id uuid,
    previous_role text check (previous_role in ('editor','viewer')),
    new_role text check (new_role in ('editor','viewer')),
    happened_at timestamptz not null default clock_timestamp()
);
create index membership_audit_collection on app_private.membership_audit(collection_id,id);
alter table app_private.invitations enable row level security;
alter table app_private.membership_audit enable row level security;
revoke all on app_private.invitations, app_private.membership_audit from public,anon,authenticated,service_role;
revoke all on sequence app_private.membership_audit_id_seq from public,anon,authenticated,service_role;
create policy no_client_invitations on app_private.invitations for all to public using (false) with check (false);
create policy no_client_audit on app_private.membership_audit for all to public using (false) with check (false);

-- All mutations lock the collection first, including acceptance. Always recheck the code after waiting.
create function app_private.lock_collection_owner(p_collection uuid) returns uuid
language plpgsql security invoker set search_path = '' as $$
declare actor uuid := auth.uid();
begin
    if actor is null then raise insufficient_privilege; end if;
    perform 1 from public.collections c join public.memberships m
        on m.collection_id=c.id and m.user_id=c.owner_id and m.role='owner'
        where c.id=p_collection and c.owner_id=actor and c.deleted_at is null for update of c,m;
    if not found then raise insufficient_privilege; end if;
    return actor;
end $$;
revoke all on function app_private.lock_collection_owner(uuid) from public,anon,authenticated,service_role;

create function app_private.create_invitation(p_collection uuid,p_role text,p_days integer) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    actor uuid;
    code text;
    invite app_private.invitations%rowtype;
begin
    actor := app_private.lock_collection_owner(p_collection);
    if p_role is null or p_role not in ('editor','viewer') or p_days is null or p_days not between 1 and 30 then
        raise exception 'Invalid role or lifetime' using errcode='22023';
    end if;
    code := replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
    insert into app_private.invitations(collection_id,token_hash,role,created_by,expires_at)
        values (p_collection,sha256(convert_to(code,'UTF8')),p_role,actor,clock_timestamp()+make_interval(days=>p_days))
        returning * into invite;
    insert into app_private.membership_audit(collection_id,actor_id,action,invitation_id,new_role)
        values (p_collection,actor,'issued',invite.id,p_role);
    return jsonb_build_object('id',invite.id,'collection_id',p_collection,'role',p_role,
        'token',code,'expires_at',invite.expires_at);
end $$;

create function app_private.accept_invitation(p_token text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    actor uuid := auth.uid();
    fingerprint bytea;
    invite app_private.invitations%rowtype;
    target uuid;
    accepted timestamptz;
begin
    if actor is null then raise insufficient_privilege; end if;
    if p_token is null or octet_length(p_token) <> 64 or p_token !~ '^[a-f0-9]{64}$' then
        raise exception 'Invitation unavailable' using errcode='22023';
    end if;
    fingerprint := sha256(convert_to(p_token,'UTF8'));
    select collection_id into target from app_private.invitations where token_hash=fingerprint;
    perform 1 from public.collections c join public.memberships m
        on m.collection_id=c.id and m.user_id=c.owner_id and m.role='owner'
        where c.id=target and c.deleted_at is null and c.owner_id<>actor for update of c,m;
    if not found then raise exception 'Invitation unavailable' using errcode='22023'; end if;
    select * into invite from app_private.invitations
        where collection_id=target and token_hash=fingerprint for update;
    accepted := clock_timestamp();
    if invite.id is null or invite.accepted_at is not null or invite.revoked_at is not null
        or accepted >= invite.expires_at or exists(select 1 from public.memberships
            where collection_id=target and user_id=actor) then
        raise exception 'Invitation unavailable' using errcode='22023';
    end if;
    insert into public.profiles(id) values(actor) on conflict(id) do nothing;
    insert into public.memberships(collection_id,user_id,role) values(target,actor,invite.role);
    update app_private.invitations set accepted_at=accepted,accepted_by=actor where id=invite.id;
    insert into app_private.membership_audit(collection_id,actor_id,action,invitation_id,member_id,new_role)
        values(target,actor,'accepted',invite.id,actor,invite.role);
    return jsonb_build_object('collection_id',target,'role',invite.role);
end $$;

create function app_private.revoke_invitation(p_collection uuid,p_invitation uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare actor uuid;
begin
    actor := app_private.lock_collection_owner(p_collection);
    update app_private.invitations set revoked_at=clock_timestamp()
        where id=p_invitation and collection_id=p_collection and accepted_at is null
          and revoked_at is null and expires_at>clock_timestamp();
    if not found then raise exception 'Invitation unavailable' using errcode='22023'; end if;
    insert into app_private.membership_audit(collection_id,actor_id,action,invitation_id)
        values (p_collection,actor,'revoked',p_invitation);
end $$;

create function app_private.change_member(p_collection uuid,p_user uuid,p_role text,p_remove boolean) returns void
language plpgsql security definer set search_path = '' as $$
declare actor uuid; previous text;
begin
    actor := app_private.lock_collection_owner(p_collection);
    if p_user is null or p_user=actor or p_remove is null or
        (not p_remove and (p_role is null or p_role not in ('editor','viewer'))) or
        (p_remove and p_role is not null) then
        raise exception 'Invalid member change' using errcode='22023';
    end if;
    select role into previous from public.memberships where collection_id=p_collection
        and user_id=p_user and role in ('editor','viewer') for update;
    if not found then raise exception 'Member unavailable' using errcode='22023'; end if;
    if p_remove then
        delete from public.memberships where collection_id=p_collection and user_id=p_user;
    elsif previous=p_role then
        return;
    else
        update public.memberships set role=p_role where collection_id=p_collection and user_id=p_user;
    end if;
    insert into app_private.membership_audit(collection_id,actor_id,action,member_id,previous_role,new_role)
        values (p_collection,actor,case when p_remove then 'removed' else 'role_changed' end,p_user,previous,p_role);
end $$;

create function app_private.membership_list(p_collection uuid,p_invites boolean) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare actor uuid := auth.uid();
begin
    if actor is null or not exists (select 1 from public.collections c join public.memberships m
        on m.collection_id=c.id and m.user_id=c.owner_id and m.role='owner'
        where c.id=p_collection and c.owner_id=actor and c.deleted_at is null) then
        raise insufficient_privilege;
    end if;
    if p_invites then
        return (select coalesce(jsonb_agg(jsonb_build_object('id',i.id,'role',i.role,
            'created_at',i.created_at,'expires_at',i.expires_at) order by i.created_at,i.id),'[]'::jsonb)
            from app_private.invitations i where i.collection_id=p_collection and i.revoked_at is null
            and i.accepted_at is null and i.expires_at>statement_timestamp());
    end if;
    return (select coalesce(jsonb_agg(jsonb_build_object('user_id',m.user_id,'role',m.role,
        'display_name',p.display_name,'joined_at',m.created_at) order by (m.role='owner') desc,m.created_at,m.user_id),'[]'::jsonb)
        from public.memberships m join public.profiles p on p.id=m.user_id where m.collection_id=p_collection);
end $$;

create function public.create_invitation(p_collection uuid,p_role text,p_days integer default 7) returns jsonb
language sql security invoker set search_path = '' as $$ select app_private.create_invitation(p_collection,p_role,p_days) $$;
create function public.accept_invitation(p_token text) returns jsonb
language sql security invoker set search_path = '' as $$ select app_private.accept_invitation(p_token) $$;
create function public.revoke_invitation(p_collection uuid,p_invitation uuid) returns void
language sql security invoker set search_path = '' as $$ select app_private.revoke_invitation(p_collection,p_invitation) $$;
create function public.set_member_role(p_collection uuid,p_user uuid,p_role text) returns void
language sql security invoker set search_path = '' as $$ select app_private.change_member(p_collection,p_user,p_role,false) $$;
create function public.remove_member(p_collection uuid,p_user uuid) returns void
language sql security invoker set search_path = '' as $$ select app_private.change_member(p_collection,p_user,null,true) $$;
create function public.list_members(p_collection uuid) returns jsonb
language sql stable security invoker set search_path = '' as $$ select app_private.membership_list(p_collection,false) $$;
create function public.list_invitations(p_collection uuid) returns jsonb
language sql stable security invoker set search_path = '' as $$ select app_private.membership_list(p_collection,true) $$;

revoke all on function app_private.create_invitation(uuid,text,integer),app_private.accept_invitation(text),
    app_private.revoke_invitation(uuid,uuid),app_private.change_member(uuid,uuid,text,boolean),
    app_private.membership_list(uuid,boolean),public.create_invitation(uuid,text,integer),
    public.accept_invitation(text),public.revoke_invitation(uuid,uuid),public.set_member_role(uuid,uuid,text),
    public.remove_member(uuid,uuid),public.list_members(uuid),public.list_invitations(uuid)
    from public,anon,authenticated,service_role;
grant execute on function app_private.create_invitation(uuid,text,integer),app_private.accept_invitation(text),
    app_private.revoke_invitation(uuid,uuid),app_private.change_member(uuid,uuid,text,boolean),
    app_private.membership_list(uuid,boolean),public.create_invitation(uuid,text,integer),
    public.accept_invitation(text),public.revoke_invitation(uuid,uuid),public.set_member_role(uuid,uuid,text),
    public.remove_member(uuid,uuid),public.list_members(uuid),public.list_invitations(uuid)
    to authenticated;
comment on table public.memberships is 'F23: owner management and single-use invitations. Membership alone does not grant access to records until F24.';
