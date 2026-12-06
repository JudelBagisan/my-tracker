-- F04: owner-only foundation. Apply atomically through the migration runner.
-- No application data, invitations, or collaborator access is introduced here.
create schema if not exists app_private;
revoke all on schema app_private from public, anon, authenticated;

create table public.profiles (
    id uuid primary key references auth.users(id) on delete cascade,
    display_name text not null default '' check (char_length(display_name) <= 80),
    timezone text not null default 'Asia/Manila' check (char_length(timezone) between 1 and 100),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    revision bigint not null default 1 check (revision > 0)
);

create table public.collections (
    id uuid primary key default gen_random_uuid(),
    owner_id uuid not null references public.profiles(id) on delete cascade,
    kind text not null check (kind in ('expense_book', 'calendar')),
    name text not null check (char_length(btrim(name)) between 1 and 80),
    is_personal boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    revision bigint not null default 1 check (revision > 0),
    deleted_at timestamptz
);
-- The personal identity survives future tombstones; retries must not create replacements.
create unique index collections_personal_kind_key on public.collections(owner_id, kind) where is_personal;
create index collections_owner_id_idx on public.collections(owner_id);

create table public.memberships (
    collection_id uuid not null references public.collections(id) on delete cascade,
    user_id uuid not null references public.profiles(id) on delete cascade,
    role text not null check (role in ('owner', 'editor', 'viewer')),
    created_at timestamptz not null default now(),
    primary key (collection_id, user_id)
);
create index memberships_user_id_idx on public.memberships(user_id, collection_id);

create function app_private.guard_profile_write()
returns trigger language plpgsql security invoker set search_path = '' as $$
begin
    if not exists (select 1 from pg_catalog.pg_timezone_names z where z.name = new.timezone) then
        raise exception 'Unknown timezone' using errcode = '22023';
    end if;
    if tg_op = 'UPDATE' then
        if new.id is distinct from old.id or new.created_at is distinct from old.created_at then
            raise exception 'Profile identity is immutable' using errcode = '23514';
        end if;
        new.updated_at := statement_timestamp();
        new.revision := old.revision + 1;
    end if;
    return new;
end;
$$;

create function app_private.guard_collection_write()
returns trigger language plpgsql security invoker set search_path = '' as $$
begin
    if new.id is distinct from old.id or new.owner_id is distinct from old.owner_id
        or new.kind is distinct from old.kind or new.is_personal is distinct from old.is_personal
        or new.created_at is distinct from old.created_at then
        raise exception 'Collection identity and ownership are immutable' using errcode = '23514';
    end if;
    new.updated_at := statement_timestamp();
    new.revision := old.revision + 1;
    return new;
end;
$$;

revoke all on function app_private.guard_profile_write(), app_private.guard_collection_write()
    from public, anon, authenticated, service_role;
create trigger profiles_guard before insert or update on public.profiles
    for each row execute function app_private.guard_profile_write();
create trigger collections_guard before update on public.collections
    for each row execute function app_private.guard_collection_write();

alter table public.profiles enable row level security;
alter table public.profiles force row level security;
alter table public.collections enable row level security;
alter table public.collections force row level security;
alter table public.memberships enable row level security;
alter table public.memberships force row level security;

-- Remove project defaults before granting the narrow F04 API surface.
revoke all on public.profiles, public.collections, public.memberships from public, anon, authenticated;
grant usage on schema public to authenticated;
grant select on public.profiles, public.collections, public.memberships to authenticated;
grant insert (id, display_name, timezone) on public.profiles to authenticated;
grant update (display_name, timezone) on public.profiles to authenticated;
grant insert (id, owner_id, kind, name, is_personal) on public.collections to authenticated;
grant update (name) on public.collections to authenticated;
grant insert (collection_id, user_id, role) on public.memberships to authenticated;

create policy profiles_read_own on public.profiles for select to authenticated
    using (id = (select auth.uid()));
create policy profiles_insert_own on public.profiles for insert to authenticated
    with check (id = (select auth.uid()));
create policy profiles_update_own on public.profiles for update to authenticated
    using (id = (select auth.uid())) with check (id = (select auth.uid()));

create policy collections_read_own on public.collections for select to authenticated
    using (owner_id = (select auth.uid()) and deleted_at is null);
create policy collections_insert_personal on public.collections for insert to authenticated
    with check (owner_id = (select auth.uid()) and is_personal and deleted_at is null);
create policy collections_rename_own on public.collections for update to authenticated
    using (owner_id = (select auth.uid()) and deleted_at is null)
    with check (owner_id = (select auth.uid()) and deleted_at is null);

-- One-directional lookup: collection policies never query memberships (no RLS recursion).
create policy memberships_read_own on public.memberships for select to authenticated
    using (user_id = (select auth.uid()) and exists (
        select 1 from public.collections c
        where c.id = collection_id and c.owner_id = (select auth.uid())
    ));
create policy memberships_insert_owner on public.memberships for insert to authenticated
    with check (user_id = (select auth.uid()) and role = 'owner' and exists (
        select 1 from public.collections c
        where c.id = collection_id and c.owner_id = (select auth.uid())
    ));

create function public.initialize_personal_collections()
returns setof public.collections
language plpgsql security invoker set search_path = '' as $$
declare
    caller uuid := auth.uid();
begin
    if caller is null then
        raise exception 'Authentication required' using errcode = '42501';
    end if;

    insert into public.profiles(id) values (caller) on conflict (id) do nothing;
    insert into public.collections(owner_id, kind, name, is_personal) values
        (caller, 'expense_book', 'Personal expenses', true),
        (caller, 'calendar', 'Personal calendar', true)
        on conflict (owner_id, kind) where is_personal do nothing;
    insert into public.memberships(collection_id, user_id, role)
        select c.id, caller, 'owner' from public.collections c
        where c.owner_id = caller and c.is_personal and c.deleted_at is null
        on conflict (collection_id, user_id) do nothing;

    return query select c.* from public.collections c
        where c.owner_id = caller and c.is_personal and c.deleted_at is null order by c.kind;
end;
$$;
revoke all on function public.initialize_personal_collections() from public, anon, authenticated, service_role;
grant execute on function public.initialize_personal_collections() to authenticated;

comment on function public.initialize_personal_collections() is
    'F04: atomic, idempotent owner-only setup using the caller JWT and RLS. No user-id argument.';
comment on table public.memberships is
    'F04 permits only self-owned owner memberships. Sharing policies and membership mutations wait for F24.';
comment on column public.collections.revision is
    'Server incremented on updates; not a global synchronization cursor.';
