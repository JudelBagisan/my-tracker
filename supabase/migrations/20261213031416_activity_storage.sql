-- F17. A floating calendar date or a pair of instants with the originating time zone.
-- Clients have no write endpoint until the activity sync contract is in place.
create table public.activities (
    id uuid primary key,
    calendar_id uuid not null references public.collections(id) on delete cascade,
    title text not null check (char_length(title) between 1 and 120 and title ~ '[^[:space:]]'),
    activity_date date,
    starts_at timestamptz,
    ends_at timestamptz,
    timezone text,
    location text not null default '' check (char_length(location) <= 200),
    notes text not null default '' check (char_length(notes) <= 1000),
    status text not null default 'SCHEDULED' check (status in ('SCHEDULED','COMPLETED','CANCELED')),
    created_by uuid not null references public.profiles(id) on delete cascade,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    revision bigint not null default 1 check (revision > 0),
    deleted_at timestamptz,
    constraint activity_schedule check (
        (activity_date is not null and activity_date between date '0001-01-01' and date '9999-12-31'
            and starts_at is null and ends_at is null and timezone is null)
        or (activity_date is null and starts_at is not null and isfinite(starts_at) and timezone is not null
            and (ends_at is null or (isfinite(ends_at) and ends_at > starts_at)))
    )
);
create index activities_calendar_date on public.activities(calendar_id, activity_date);
create index activities_calendar_start on public.activities(calendar_id, starts_at);
create index activities_creator on public.activities(created_by);

create function app_private.guard_activity()
returns trigger language plpgsql security invoker set search_path = '' as $$
begin
    if not exists (select 1 from public.collections c join public.memberships m
        on m.collection_id = c.id and m.user_id = c.owner_id and m.role = 'owner'
        where c.id = new.calendar_id and c.owner_id = new.created_by and c.kind = 'calendar'
            and c.is_personal and c.deleted_at is null) then
        raise exception 'Invalid calendar' using errcode = '23514';
    end if;
    if new.timezone is not null then
        if not exists (select 1 from pg_catalog.pg_timezone_names z where z.name = new.timezone) then
            raise exception 'Invalid time zone' using errcode = '23514';
        end if;
        if (new.starts_at at time zone new.timezone)::date not between date '0001-01-01' and date '9999-12-31'
            or (new.ends_at at time zone new.timezone)::date not between date '0001-01-01' and date '9999-12-31' then
            raise exception 'Invalid local date' using errcode = '23514';
        end if;
    end if;
    if tg_op = 'UPDATE' then
        if (old.id,old.calendar_id,old.created_by,old.created_at) is distinct from
           (new.id,new.calendar_id,new.created_by,new.created_at) then
            raise exception 'Immutable activity identity' using errcode = '23514';
        end if;
        new.revision := old.revision + 1;
    else
        new.revision := 1;
        new.created_at := now();
    end if;
    new.updated_at := now();
    return new;
end $$;
revoke all on function app_private.guard_activity() from public, anon, authenticated, service_role;
create trigger guard_activity before insert or update on public.activities
    for each row execute function app_private.guard_activity();

alter table public.activities enable row level security;
alter table public.activities force row level security;
revoke all on table public.activities from public, anon, authenticated, service_role;
grant select on public.activities to authenticated;
create policy read_own_activities on public.activities for select to authenticated using (
    deleted_at is null and created_by = (select auth.uid()) and calendar_id in (
        select c.id from public.collections c join public.memberships m
            on m.collection_id = c.id and m.user_id = c.owner_id and m.role = 'owner'
        where c.owner_id = (select auth.uid()) and c.kind = 'calendar' and c.is_personal and c.deleted_at is null
    )
);
