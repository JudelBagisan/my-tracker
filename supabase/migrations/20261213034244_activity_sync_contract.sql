-- F18. A calendar lock serializes cursor allocation, revisions and durable receipts.
create table app_private.activity_changes (
    calendar_id uuid not null references public.collections(id) on delete cascade,
    cursor_id bigint not null check (cursor_id > 0),
    operation_id uuid not null,
    fingerprint bytea not null,
    snapshot jsonb not null,
    primary key(calendar_id, cursor_id),
    unique(calendar_id, operation_id)
);
alter table app_private.activity_changes enable row level security;
revoke all on app_private.activity_changes from public, anon, authenticated, service_role;
create policy no_direct_activity_history on app_private.activity_changes for all to public
    using (false) with check (false);

-- Explicit projection keeps device-specific data out of the synchronization protocol.
create function app_private.activity_snapshot(p_id uuid) returns jsonb
language sql stable security invoker set search_path = '' as $$
    select jsonb_build_object('id',a.id,'calendar_id',a.calendar_id,'title',a.title,
        'activity_date',a.activity_date,'starts_at',a.starts_at,'ends_at',a.ends_at,
        'timezone',a.timezone,'location',a.location,'notes',a.notes,'status',a.status,
        'revision',a.revision,'deleted_at',a.deleted_at)
    from public.activities a where a.id=p_id
$$;
revoke all on function app_private.activity_snapshot(uuid) from public,anon,authenticated,service_role;

insert into app_private.activity_changes(calendar_id,cursor_id,operation_id,fingerprint,snapshot)
    select calendar_id,row_number() over(partition by calendar_id order by id),gen_random_uuid(),
        ''::bytea,app_private.activity_snapshot(id) from public.activities;

create function app_private.apply_activity(p_operation uuid,p_change jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    actor uuid := auth.uid();
    cal uuid;
    event_id uuid;
    expected bigint;
    action_name text := p_change->>'action';
    digest bytea := sha256(convert_to(p_change::text,'UTF8'));
    receipt app_private.activity_changes%rowtype;
    current_event public.activities%rowtype;
    incoming public.activities%rowtype;
begin
    if actor is null then raise insufficient_privilege; end if;
    cal := (p_change->>'calendar_id')::uuid;
    event_id := (p_change->>'id')::uuid;
    expected := (p_change->>'expected_revision')::bigint;
    if p_operation is null or cal is null or event_id is null or p_change->'version' is distinct from '1'::jsonb
        or action_name is null or action_name not in ('upsert_activity','delete_activity')
        or not (p_change ? 'expected_revision') or expected <= 0
        or jsonb_typeof(p_change->'expected_revision') not in ('number','null') then
        raise exception 'Invalid mutation' using errcode='22023';
    end if;
    perform 1 from public.collections c join public.memberships m on m.collection_id=c.id
        where c.id=cal and c.owner_id=actor and c.kind='calendar' and c.is_personal and c.deleted_at is null
        and m.user_id=actor and m.role='owner' for update of c,m;
    if not found then raise insufficient_privilege; end if;

    select * into receipt from app_private.activity_changes where calendar_id=cal and operation_id=p_operation;
    if found then
        if receipt.fingerprint <> digest then raise exception 'Operation reused' using errcode='22023'; end if;
    else
        select * into current_event from public.activities where calendar_id=cal and id=event_id for update;
        if expected is distinct from current_event.revision or current_event.deleted_at is not null
            or (action_name='delete_activity' and current_event.id is null) then
            return jsonb_build_object('status','conflict','revision',current_event.revision);
        end if;
        if action_name='delete_activity' then
            update public.activities set deleted_at=statement_timestamp() where calendar_id=cal and id=event_id;
        else
            if not (p_change ?& array['title','location','notes','activity_date','starts_at','ends_at','timezone','status'])
                or exists (select 1 from jsonb_each(p_change) f where f.key in ('title','location','notes','status')
                    and jsonb_typeof(f.value) <> 'string')
                or p_change->>'activity_date' !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
                or exists (select 1 from jsonb_each_text(p_change) f where f.key in ('starts_at','ends_at')
                    and f.value !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}([.][0-9]{1,3})?Z$') then
                raise exception 'Invalid activity' using errcode='22023';
            end if;
            incoming.title := p_change->>'title';
            incoming.activity_date := (p_change->>'activity_date')::date;
            incoming.starts_at := (p_change->>'starts_at')::timestamptz;
            incoming.ends_at := (p_change->>'ends_at')::timestamptz;
            incoming.timezone := p_change->>'timezone';
            incoming.location := p_change->>'location';
            incoming.notes := p_change->>'notes';
            incoming.status := p_change->>'status';
            if current_event.id is null then
                insert into public.activities(id,calendar_id,created_by,title,activity_date,starts_at,ends_at,timezone,location,notes,status)
                values(event_id,cal,actor,incoming.title,incoming.activity_date,incoming.starts_at,incoming.ends_at,
                    incoming.timezone,incoming.location,incoming.notes,incoming.status);
            else
                update public.activities set title=incoming.title,activity_date=incoming.activity_date,
                    starts_at=incoming.starts_at,ends_at=incoming.ends_at,timezone=incoming.timezone,
                    location=incoming.location,notes=incoming.notes,status=incoming.status
                    where id=event_id and calendar_id=cal;
            end if;
        end if;
        insert into app_private.activity_changes(calendar_id,cursor_id,operation_id,fingerprint,snapshot)
            select cal,coalesce(max(cursor_id),0)+1,p_operation,digest,app_private.activity_snapshot(event_id)
            from app_private.activity_changes where calendar_id=cal returning * into receipt;
    end if;
    return jsonb_build_object('status','applied','operation_id',p_operation,'calendar_id',cal,
        'id',event_id,'revision',receipt.snapshot->'revision','cursor',receipt.cursor_id);
exception when integrity_constraint_violation or data_exception then
    return jsonb_build_object('status','invalid');
end $$;

create function app_private.pull_activities(p_calendar uuid,p_after bigint,p_limit integer) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare actor uuid := auth.uid();
begin
    if actor is null or not exists(select 1 from public.collections c join public.memberships m on m.collection_id=c.id
        where c.id=p_calendar and c.owner_id=actor and c.kind='calendar' and c.is_personal and c.deleted_at is null
        and m.user_id=actor and m.role='owner') then raise insufficient_privilege; end if;
    if p_after is null or p_after<0 or p_limit is null or p_limit not between 1 and 100 then
        raise exception 'Invalid page' using errcode='22023';
    end if;
    return (select coalesce(jsonb_agg(jsonb_build_object('cursor',s.cursor_id,'activity',s.snapshot)
        order by s.cursor_id),'[]'::jsonb) from (select cursor_id,snapshot from app_private.activity_changes
        where calendar_id=p_calendar and cursor_id>p_after order by cursor_id limit p_limit) s);
end $$;

create function public.apply_activity(p_operation uuid,p_change jsonb) returns jsonb
language sql security invoker set search_path = '' as $$
    select app_private.apply_activity(p_operation,p_change)
$$;
create function public.pull_activities(p_calendar uuid,p_after bigint,p_limit integer) returns jsonb
language sql stable security invoker set search_path = '' as $$
    select app_private.pull_activities(p_calendar,p_after,p_limit)
$$;
revoke all on function app_private.apply_activity(uuid,jsonb),app_private.pull_activities(uuid,bigint,integer),
    public.apply_activity(uuid,jsonb),public.pull_activities(uuid,bigint,integer) from public,anon,authenticated,service_role;
grant execute on function app_private.apply_activity(uuid,jsonb),app_private.pull_activities(uuid,bigint,integer),
    public.apply_activity(uuid,jsonb),public.pull_activities(uuid,bigint,integer) to authenticated;
