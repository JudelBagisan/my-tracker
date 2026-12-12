-- F10. One writer at a time per book. Receipts and immutable snapshots commit together.
-- Revoke the old column-level grants too: direct DML would bypass version checks and the feed.
revoke insert(id,book_id,name), update(name) on public.expense_categories from authenticated;
revoke insert(id,book_id,expense_date,currency,payment_method,note), update(expense_date,payment_method,note)
 on public.expenses from authenticated;
revoke insert(id,expense_id,book_id,position,name,unit_price_centavos,quantity,category_id),
 update(position,name,unit_price_centavos,quantity,category_id), delete on public.expense_items from authenticated;

create table app_private.expense_changes (
 book_id uuid not null references public.collections(id) on delete cascade,
 cursor_id bigint not null check (cursor_id > 0),
 operation_id uuid not null,
 fingerprint bytea not null,
 snapshot jsonb not null,
 primary key(book_id, cursor_id),
 unique(book_id, operation_id)
);
alter table app_private.expense_changes enable row level security;
revoke all on app_private.expense_changes from public, anon, authenticated, service_role;

create function app_private.expense_snapshot(p_id uuid) returns jsonb
language sql stable security invoker set search_path = '' as $$
 select jsonb_build_object('id',e.id,'book_id',e.book_id,'revision',e.revision,'deleted_at',e.deleted_at,
  'date',e.expense_date,'currency',e.currency,'payment_method',e.payment_method,'note',e.note,
  'items',coalesce((select jsonb_agg(jsonb_build_object('id',i.id,'name',i.name,
     'unit_price_centavos',i.unit_price_centavos,'quantity',i.quantity,
     'category_id',i.category_id,'category_name',c.name) order by i.position)
    from public.expense_items i left join public.expense_categories c on c.id=i.category_id
    where i.expense_id=e.id),'[]'::jsonb))
 from public.expenses e where e.id=p_id
$$;
revoke all on function app_private.expense_snapshot(uuid) from public,anon,authenticated,service_role;

-- Include pre-contract purchases in a cursor-zero bootstrap.
insert into app_private.expense_changes(book_id,cursor_id,operation_id,fingerprint,snapshot)
 select book_id,row_number() over(partition by book_id order by id),gen_random_uuid(),
  ''::bytea,app_private.expense_snapshot(id) from public.expenses;

-- Only this private routine can replace a complete purchase and append a receipt.
create function app_private.apply_expense(p_operation uuid, p_change jsonb) returns jsonb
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
 perform 1 from public.collections c join public.memberships m on m.collection_id=c.id
   where c.id=book and c.owner_id=actor and c.kind='expense_book' and c.deleted_at is null
     and m.user_id=actor and m.role='owner' for update of c,m;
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
       insert into public.expenses(id,book_id,expense_date,payment_method,note)
         values(purchase,book,(p_change->>'date')::date,p_change->>'payment_method',p_change->>'note');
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
    from app_private.expense_changes where book_id=book returning * into receipt;
 end if;
 return jsonb_build_object('status','applied','operation_id',p_operation,'id',purchase,'book_id',book,
    'revision',receipt.snapshot->'revision','cursor',receipt.cursor_id);
exception
 when integrity_constraint_violation or data_exception then
  return jsonb_build_object('status','invalid');
end $$;

create function app_private.pull_expenses(p_book uuid,p_after bigint,p_limit integer) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare actor uuid := auth.uid();
begin
 if actor is null or not exists (select 1 from public.collections c join public.memberships m on m.collection_id=c.id
   where c.id=p_book and c.owner_id=actor and c.kind='expense_book' and c.deleted_at is null
    and m.user_id=actor and m.role='owner') then raise insufficient_privilege; end if;
 if p_after is null or p_after<0 or p_limit is null or p_limit not between 1 and 100 then
   raise exception 'Invalid page' using errcode='22023';
 end if;
 return (select coalesce(jsonb_agg(jsonb_build_object('cursor',s.cursor_id,'operation_id',s.operation_id,
  'expense',s.snapshot) order by s.cursor_id),'[]'::jsonb) from
  (select cursor_id,operation_id,snapshot from app_private.expense_changes
   where book_id=p_book and cursor_id>p_after order by cursor_id limit p_limit) s);
end $$;

create function public.apply_expense(p_operation uuid,p_change jsonb) returns jsonb
language sql security invoker set search_path = '' as $$
 select app_private.apply_expense(p_operation,p_change)
$$;
create function public.pull_expenses(p_book uuid,p_after bigint,p_limit integer) returns jsonb
language sql stable security invoker set search_path = '' as $$
 select app_private.pull_expenses(p_book,p_after,p_limit)
$$;
revoke all on function app_private.apply_expense(uuid,jsonb),app_private.pull_expenses(uuid,bigint,integer),
 public.apply_expense(uuid,jsonb),public.pull_expenses(uuid,bigint,integer) from public,anon,authenticated,service_role;
grant usage on schema app_private to authenticated;
grant execute on function app_private.apply_expense(uuid,jsonb),app_private.pull_expenses(uuid,bigint,integer),
 public.apply_expense(uuid,jsonb),public.pull_expenses(uuid,bigint,integer) to authenticated;
comment on table public.expenses is 'Owner writes via apply_expense only. Pull complete snapshots using a per-book cursor.';
