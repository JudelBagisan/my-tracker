-- F06c: expense storage only. Atomic network mutation/sync RPCs remain F10.
create table public.expense_categories (
 id uuid primary key, book_id uuid not null references public.collections(id) on delete cascade,
 name text not null check (char_length(btrim(name)) between 1 and 80),
 created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
 revision bigint not null default 1 check (revision > 0), deleted_at timestamptz,
 unique(id, book_id)
);
create index expense_categories_book_idx on public.expense_categories(book_id);
create table public.expenses (
 id uuid primary key, book_id uuid not null references public.collections(id) on delete cascade,
 expense_date date not null check (expense_date between date '0001-01-01' and date '9999-12-31'),
 currency text not null default 'PHP' check (currency = 'PHP'),
 payment_method text not null default 'UNSPECIFIED'
  check (payment_method in ('UNSPECIFIED','CASH','CARD','BANK_TRANSFER','E_WALLET','OTHER')),
 note text not null default '' check (char_length(note) <= 1000),
 created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
 revision bigint not null default 1 check (revision > 0), deleted_at timestamptz,
 unique(id, book_id)
);
create index expenses_book_date_idx on public.expenses(book_id, expense_date, id);
create table public.expense_items (
 id uuid primary key, expense_id uuid not null, book_id uuid not null,
 position integer not null check (position between 0 and 99),
 name text not null check (char_length(btrim(name)) between 1 and 120),
 unit_price_centavos bigint not null check (unit_price_centavos between 0 and 99999999),
 quantity integer not null check (quantity between 1 and 10000),
 category_id uuid,
 line_total_centavos bigint generated always as (unit_price_centavos * quantity::bigint) stored,
 foreign key (expense_id, book_id) references public.expenses(id, book_id) on delete cascade,
 foreign key (category_id, book_id) references public.expense_categories(id, book_id),
 unique(expense_id, position)
);
create index expense_items_parent_idx on public.expense_items(expense_id, book_id);
create index expense_items_category_idx on public.expense_items(category_id, book_id);

create function app_private.guard_expense_record()
returns trigger language plpgsql security invoker set search_path = '' as $$
begin
 if not exists (select 1 from public.collections c where c.id = new.book_id
   and c.kind = 'expense_book' and c.deleted_at is null) then
   raise exception 'Valid expense book required' using errcode = '23514';
 end if;
 if tg_op = 'UPDATE' then
  if new.id is distinct from old.id or new.book_id is distinct from old.book_id
    or new.created_at is distinct from old.created_at then
   raise exception 'Record identity is immutable' using errcode = '23514';
  end if;
  new.revision := old.revision + 1;
  new.updated_at := statement_timestamp();
 end if;
 return new;
end;
$$;
create trigger expense_categories_guard before insert or update on public.expense_categories
 for each row execute function app_private.guard_expense_record();
create trigger expenses_guard before insert or update on public.expenses
 for each row execute function app_private.guard_expense_record();

-- Serialize child mutations through the parent; parent revision includes item edits.
create function app_private.guard_expense_item()
returns trigger language plpgsql security invoker set search_path = '' as $$
declare parent uuid;
begin
 if tg_op = 'UPDATE' and (new.id is distinct from old.id or new.expense_id is distinct from old.expense_id
   or new.book_id is distinct from old.book_id) then
  raise exception 'Item identity is immutable' using errcode = '23514';
 end if;
 if tg_op = 'DELETE' then parent := old.expense_id; else parent := new.expense_id; end if;
 update public.expenses set note = note where id = parent and deleted_at is null;
 if not found and tg_op <> 'DELETE' then
  raise exception 'Active parent required' using errcode = '23514';
 end if;
 if tg_op <> 'DELETE' and new.category_id is not null and not exists (
  select 1 from public.expense_categories c where c.id = new.category_id and c.book_id = new.book_id
   and c.deleted_at is null
 ) then raise exception 'Category must belong to this book' using errcode = '23514'; end if;
 if tg_op = 'DELETE' then return old; end if;
 return new;
end;
$$;
create trigger expense_items_guard before insert or update or delete on public.expense_items
 for each row execute function app_private.guard_expense_item();

-- Validate the complete purchase at transaction end, never a partial header/item write.
create function app_private.validate_expense_total()
returns trigger language plpgsql security invoker set search_path = '' as $$
declare parent uuid; item_count bigint; total numeric;
begin
 if tg_table_name = 'expenses' then parent := new.id;
 elsif tg_op = 'DELETE' then parent := old.expense_id; else parent := new.expense_id; end if;
 if exists (select 1 from public.expenses where id = parent and deleted_at is null) then
  select count(*), coalesce(sum(line_total_centavos),0) into item_count,total
   from public.expense_items where expense_id = parent;
  if item_count not between 1 and 100 or total > 999999999999 then
   raise exception 'Invalid purchase count or total' using errcode = '23514';
  end if;
 end if;
 return null;
end;
$$;
create constraint trigger expenses_complete after insert or update on public.expenses
 deferrable initially deferred for each row execute function app_private.validate_expense_total();
create constraint trigger items_complete after insert or update or delete on public.expense_items
 deferrable initially deferred for each row execute function app_private.validate_expense_total();
revoke all on function app_private.guard_expense_record(), app_private.guard_expense_item(),
 app_private.validate_expense_total() from public, anon, authenticated, service_role;

alter table public.expense_categories enable row level security;
alter table public.expense_categories force row level security;
alter table public.expenses enable row level security;
alter table public.expenses force row level security;
alter table public.expense_items enable row level security;
alter table public.expense_items force row level security;
revoke all on public.expense_categories, public.expenses, public.expense_items from public, anon, authenticated;
grant select on public.expense_categories, public.expenses, public.expense_items to authenticated;
grant insert(id, book_id, name) on public.expense_categories to authenticated;
grant update(name) on public.expense_categories to authenticated;
grant insert(id, book_id, expense_date, currency, payment_method, note) on public.expenses to authenticated;
grant update(expense_date, payment_method, note) on public.expenses to authenticated;
grant insert(id, expense_id, book_id, position, name, unit_price_centavos, quantity, category_id)
 on public.expense_items to authenticated;
grant update(position, name, unit_price_centavos, quantity, category_id) on public.expense_items to authenticated;
grant delete on public.expense_items to authenticated;

create policy expense_categories_read on public.expense_categories for select to authenticated using (
 exists (select 1 from public.collections c where c.id = book_id and c.kind = 'expense_book'
  and c.owner_id = (select auth.uid()) and c.deleted_at is null));
create policy expense_categories_insert on public.expense_categories for insert to authenticated with check (
 exists (select 1 from public.collections c where c.id = book_id and c.kind = 'expense_book'
  and c.owner_id = (select auth.uid()) and c.deleted_at is null));
create policy expense_categories_update on public.expense_categories for update to authenticated using (
 exists (select 1 from public.collections c where c.id = book_id and c.owner_id = (select auth.uid())
  and c.kind = 'expense_book' and c.deleted_at is null))
 with check (exists (select 1 from public.collections c where c.id = book_id
  and c.owner_id = (select auth.uid()) and c.kind = 'expense_book' and c.deleted_at is null));

create policy expenses_read on public.expenses for select to authenticated using (
 exists (select 1 from public.collections c where c.id = book_id and c.kind = 'expense_book'
  and c.owner_id = (select auth.uid()) and c.deleted_at is null));
create policy expenses_insert on public.expenses for insert to authenticated with check (
 exists (select 1 from public.collections c where c.id = book_id and c.kind = 'expense_book'
  and c.owner_id = (select auth.uid()) and c.deleted_at is null));
create policy expenses_update on public.expenses for update to authenticated using (
 exists (select 1 from public.collections c where c.id = book_id and c.owner_id = (select auth.uid())
  and c.kind = 'expense_book' and c.deleted_at is null))
 with check (exists (select 1 from public.collections c where c.id = book_id
  and c.owner_id = (select auth.uid()) and c.kind = 'expense_book' and c.deleted_at is null));

create policy expense_items_read on public.expense_items for select to authenticated using (
 exists (select 1 from public.collections c where c.id = book_id and c.kind = 'expense_book'
  and c.owner_id = (select auth.uid()) and c.deleted_at is null));
create policy expense_items_insert on public.expense_items for insert to authenticated with check (
 exists (select 1 from public.collections c where c.id = book_id and c.kind = 'expense_book'
  and c.owner_id = (select auth.uid()) and c.deleted_at is null));
create policy expense_items_update on public.expense_items for update to authenticated using (
 exists (select 1 from public.collections c where c.id = book_id and c.owner_id = (select auth.uid())
  and c.kind = 'expense_book' and c.deleted_at is null))
 with check (exists (select 1 from public.collections c where c.id = book_id
  and c.owner_id = (select auth.uid()) and c.kind = 'expense_book' and c.deleted_at is null));

create policy expense_items_delete on public.expense_items for delete to authenticated using (
 exists (select 1 from public.collections c where c.id = book_id and c.owner_id = (select auth.uid())
  and c.kind = 'expense_book' and c.deleted_at is null));
comment on table public.expenses is 'F06: owner-only purchase model. Write header/items in one transaction. Sync RPC comes in F10.';
comment on table public.expense_items is 'Items are versioned as part of the parent purchase; no independent sync identity.';
