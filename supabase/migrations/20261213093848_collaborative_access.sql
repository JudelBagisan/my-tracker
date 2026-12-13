-- Shared collections are opt-in. Personal records never become visible through an invitation.
-- Break the policy cycle with owner-membership INSERT checks. No caller-supplied user ID.
create function app_private.my_collection_ids() returns setof uuid
language sql stable security definer set search_path='' as $$
    select collection_id from public.memberships where user_id=(select auth.uid())
$$;
revoke all on function app_private.my_collection_ids() from public,anon,authenticated,service_role;
grant execute on function app_private.my_collection_ids() to authenticated;
alter policy memberships_read_own on public.memberships using (user_id=(select auth.uid()));
alter policy collections_read_own on public.collections using (
    deleted_at is null and (owner_id=(select auth.uid()) or (
        not is_personal and id in (select app_private.my_collection_ids())
    ))
);
alter policy expenses_read on public.expenses using (
    deleted_at is null and book_id in (select id from public.collections where kind='expense_book')
);
alter policy expense_categories_read on public.expense_categories using (
    deleted_at is null and book_id in (select id from public.collections where kind='expense_book')
);
alter policy expense_items_read on public.expense_items using (
    exists (select 1 from public.expenses e where e.book_id=expense_items.book_id and e.id=expense_items.expense_id)
);
alter policy read_own_activities on public.activities using (
    deleted_at is null and calendar_id in (select id from public.collections where kind='calendar')
);
create policy no_direct_expense_history on app_private.expense_changes for all to public using(false) with check(false);

-- No direct record DML grants. Only the revision-checked functions below can write.
create function app_private.create_shared_collection(p_id uuid,p_kind text,p_name text) returns uuid
language plpgsql security definer set search_path='' as $$
declare actor uuid:=auth.uid();
begin
    if actor is null then raise insufficient_privilege; end if;
    if p_id is null or p_kind is null or p_kind not in ('expense_book','calendar')
        or p_name is null or char_length(btrim(p_name)) not between 1 and 80 or p_name !~ '[^[:space:]]' then
        raise invalid_parameter_value;
    end if;
    insert into public.profiles(id) values(actor) on conflict(id) do nothing;
    insert into public.collections(id,owner_id,kind,name,is_personal)
        values(p_id,actor,p_kind,btrim(p_name),false) on conflict(id) do nothing;
    perform 1 from public.collections where id=p_id and owner_id=actor and kind=p_kind
        and name=btrim(p_name) and not is_personal and deleted_at is null for update;
    if not found then raise insufficient_privilege; end if;
    insert into public.memberships(collection_id,user_id,role) values(p_id,actor,'owner')
        on conflict(collection_id,user_id) do nothing;
    return p_id;
end $$;

create function public.create_shared_collection(p_id uuid,p_kind text,p_name text) returns uuid
language sql security invoker set search_path='' as $$
    select app_private.create_shared_collection(p_id,p_kind,p_name)
$$;

create function public.shared_collections() returns jsonb
language sql stable security invoker set search_path='' as $$
    select coalesce(jsonb_agg(jsonb_build_object('id',c.id,'name',c.name,'kind',c.kind,'role',m.role)
        order by c.name,c.id),'[]'::jsonb)
    from public.collections c join public.memberships m on m.collection_id=c.id
    where not c.is_personal and c.deleted_at is null and m.user_id=(select auth.uid())
$$;
revoke all on function app_private.create_shared_collection(uuid,text,text),
    public.create_shared_collection(uuid,text,text),public.shared_collections() from public,anon,authenticated,service_role;
grant execute on function app_private.create_shared_collection(uuid,text,text),
    public.create_shared_collection(uuid,text,text),public.shared_collections() to authenticated;

-- Keep authorship when an editor leaves or deletes an account. Deleting the collection still cascades.
alter table public.expenses add column created_by uuid;
alter table public.activities drop constraint activities_created_by_fkey;


create or replace function app_private.create_invitation(p_collection uuid,p_role text,p_days integer) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    actor uuid;
    code text;
    invite app_private.invitations%rowtype;
begin
    actor := app_private.lock_collection_owner(p_collection);
    if not exists(select 1 from public.collections where id=p_collection and not is_personal) then
        raise invalid_parameter_value;
    end if;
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

create or replace function app_private.accept_invitation(p_token text) returns jsonb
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
        where c.id=target and not c.is_personal and c.deleted_at is null and c.owner_id<>actor for update of c,m;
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

create or replace function app_private.guard_activity()
returns trigger language plpgsql security invoker set search_path = '' as $$
begin
    if tg_op='INSERT' and not exists (select 1 from public.collections c join public.memberships m
        on m.collection_id = c.id and m.user_id = new.created_by and m.role in ('owner','editor')
        where c.id = new.calendar_id  and c.kind = 'calendar'
            and (not c.is_personal or c.owner_id=new.created_by) and c.deleted_at is null) then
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

create or replace function app_private.apply_expense(p_operation uuid, p_change jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
 actor uuid := auth.uid();
 book uuid := (p_change->>'book_id')::uuid;
 purchase uuid := (p_change->>'id')::uuid;
 expected bigint := (p_change->>'expected_revision')::bigint;
 action_name text := p_change->>'action';
 digest bytea := sha256(convert_to(p_change::text,'UTF8'));
 receipt app_private.expense_changes%rowtype;
 existing public.expenses%rowtype;
 entry jsonb;
 cat uuid;
 pos integer := 0;
begin
 if actor is null then raise insufficient_privilege; end if;
 if p_operation is null or purchase is null or book is null or p_change->'version' is distinct from '1'::jsonb
    or action_name is null or action_name not in ('upsert_expense','delete_expense')
    or not (p_change ? 'expected_revision') or expected <= 0 then
    raise exception 'Invalid mutation' using errcode='22023';
 end if;
 -- Lock BEFORE reading receipts, revisions or allocating a cursor. Locks last until commit.
 -- Match the membership management lock order. Re-read authorization after any wait.
    perform 1 from public.collections c where c.id=book and c.kind='expense_book' and c.deleted_at is null for update;
    if not found then raise insufficient_privilege; end if;
    perform 1 from public.memberships m join public.collections c on c.id=m.collection_id
        where m.collection_id=book and m.user_id=actor and m.role in ('owner','editor')
            and (not c.is_personal or c.owner_id=actor) for update of m;
 if not found then raise insufficient_privilege; end if;
 select * into receipt from app_private.expense_changes where book_id=book and operation_id=p_operation;
 if found then
   if receipt.fingerprint <> digest then raise exception 'Operation reused' using errcode='22023'; end if;
 else
   select * into existing from public.expenses where id=purchase and book_id=book for update;
   if expected is distinct from existing.revision or
      (action_name='delete_expense' and (existing.id is null or existing.deleted_at is not null)) then
     return jsonb_build_object('status','conflict','revision',existing.revision);
   end if;
   if action_name='delete_expense' then
     update public.expenses set deleted_at=statement_timestamp() where id=purchase and book_id=book;
   else
     if p_change->>'currency' is distinct from 'PHP' or jsonb_typeof(p_change->'items') is distinct from 'array'
        or jsonb_array_length(p_change->'items') not between 1 and 100
        or coalesce(p_change->>'date','') !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' then
       raise exception 'Invalid purchase' using errcode='22023';
     end if;
     if existing.id is null then
       insert into public.expenses(id,book_id,expense_date,payment_method,note,created_by)
         values(purchase,book,(p_change->>'date')::date,p_change->>'payment_method',p_change->>'note',actor);
     else
       update public.expenses set expense_date=(p_change->>'date')::date,payment_method=p_change->>'payment_method',
         note=p_change->>'note',deleted_at=null where id=purchase and book_id=book;
       delete from public.expense_items where expense_id=purchase and book_id=book;
     end if;
     for entry in select value from jsonb_array_elements(p_change->'items') loop
       cat := (entry->>'category_id')::uuid;
       if cat is not null then
         insert into public.expense_categories(id,book_id,name) values(cat,book,entry->>'category_name')
           on conflict(id) do nothing;
         if not exists (select 1 from public.expense_categories where id=cat and book_id=book
             and name=entry->>'category_name' and deleted_at is null) then
           raise exception 'Invalid category' using errcode='22023';
         end if;
       end if;
       insert into public.expense_items(id,expense_id,book_id,position,name,unit_price_centavos,quantity,category_id)
         values((entry->>'id')::uuid,purchase,book,pos,entry->>'name',
            (entry->>'unit_price_centavos')::bigint,(entry->>'quantity')::integer,cat);
       pos := pos+1;
     end loop;
     if (select sum(line_total_centavos) from public.expense_items where expense_id=purchase)>999999999999 then
       raise exception 'Total too large' using errcode='23514';
     end if;
   end if;
   insert into app_private.expense_changes(book_id,cursor_id,operation_id,fingerprint,snapshot)
    select book,coalesce(max(cursor_id),0)+1,p_operation,digest,app_private.expense_snapshot(purchase)
        || jsonb_build_object('created_by',coalesce(existing.created_by,actor),'edited_by',actor)
    from app_private.expense_changes where book_id=book returning * into receipt;
 end if;
 return jsonb_build_object('status','applied','operation_id',p_operation,'id',purchase,'book_id',book,
    'revision',receipt.snapshot->'revision','cursor',receipt.cursor_id);
exception
 when integrity_constraint_violation or data_exception then
  return jsonb_build_object('status','invalid');
end $$;

create or replace function app_private.pull_expenses(p_book uuid,p_after bigint,p_limit integer) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare actor uuid := auth.uid();
begin
 if actor is null or not exists (select 1 from public.collections c join public.memberships m on m.collection_id=c.id
   where c.id=p_book and (not c.is_personal or c.owner_id=actor) and c.kind='expense_book' and c.deleted_at is null
    and m.user_id=actor and m.role in ('owner','editor','viewer')) then raise insufficient_privilege; end if;
 if p_after is null or p_after<0 or p_limit is null or p_limit not between 1 and 100 then
   raise exception 'Invalid page' using errcode='22023';
 end if;
 return (select coalesce(jsonb_agg(jsonb_build_object('cursor',s.cursor_id,'operation_id',s.operation_id,
  'expense',s.snapshot) order by s.cursor_id),'[]'::jsonb) from
  (select cursor_id,operation_id,snapshot from app_private.expense_changes
   where book_id=p_book and cursor_id>p_after order by cursor_id limit p_limit) s);
end $$;

create or replace function app_private.apply_activity(p_operation uuid,p_change jsonb) returns jsonb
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
    -- Match the membership management lock order. Re-read authorization after any wait.
    perform 1 from public.collections c where c.id=cal and c.kind='calendar' and c.deleted_at is null for update;
    if not found then raise insufficient_privilege; end if;
    perform 1 from public.memberships m join public.collections c on c.id=m.collection_id
        where m.collection_id=cal and m.user_id=actor and m.role in ('owner','editor')
            and (not c.is_personal or c.owner_id=actor) for update of m;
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
                || jsonb_build_object('created_by',coalesce(current_event.created_by,actor),'edited_by',actor)
            from app_private.activity_changes where calendar_id=cal returning * into receipt;
    end if;
    return jsonb_build_object('status','applied','operation_id',p_operation,'calendar_id',cal,
        'id',event_id,'revision',receipt.snapshot->'revision','cursor',receipt.cursor_id);
exception when integrity_constraint_violation or data_exception then
    return jsonb_build_object('status','invalid');
end $$;

create or replace function app_private.pull_activities(p_calendar uuid,p_after bigint,p_limit integer) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare actor uuid := auth.uid();
begin
    if actor is null or not exists(select 1 from public.collections c join public.memberships m on m.collection_id=c.id
        where c.id=p_calendar and (not c.is_personal or c.owner_id=actor) and c.kind='calendar' and c.deleted_at is null
        and m.user_id=actor and m.role in ('owner','editor','viewer')) then raise insufficient_privilege; end if;
    if p_after is null or p_after<0 or p_limit is null or p_limit not between 1 and 100 then
        raise exception 'Invalid page' using errcode='22023';
    end if;
    return (select coalesce(jsonb_agg(jsonb_build_object('cursor',s.cursor_id,'activity',s.snapshot)
        order by s.cursor_id),'[]'::jsonb) from (select cursor_id,snapshot from app_private.activity_changes
        where calendar_id=p_calendar and cursor_id>p_after order by cursor_id limit p_limit) s);
end $$;

comment on table public.expenses is 'Owner and editor writes via apply_expense. All active members can read.';
comment on table public.memberships is 'Personal collections are private. Shared collections support owner, editor and viewer.';
