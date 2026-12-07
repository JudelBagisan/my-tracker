-- Development-only verification: every fixture/write rolls back.
begin;
set local statement_timeout = '30s';
create temporary table f06_results(label text primary key);
create temporary table f06_ids(slot text primary key, user_id uuid, book uuid, calendar uuid, expense uuid, category uuid, item uuid);
insert into f06_ids values
 ('a',gen_random_uuid(),null,null,gen_random_uuid(),gen_random_uuid(),gen_random_uuid()),
 ('b',gen_random_uuid(),null,null,gen_random_uuid(),gen_random_uuid(),gen_random_uuid());
grant select, update on f06_ids to authenticated;
grant insert on f06_results to authenticated, anon;
create function pg_temp.ok(value boolean, label text) returns void language plpgsql security invoker as $$
begin
 if value is distinct from true then raise exception 'FAIL: %',label; end if;
 insert into pg_temp.f06_results values(label);
end $$;
create function pg_temp.rejected(command text, expected text, label text) returns void language plpgsql security invoker as $$
declare actual text;
begin
 begin execute command; exception when others then get stacked diagnostics actual = returned_sqlstate; end;
 if actual is distinct from expected then raise exception 'FAIL: % expected %, got %',label,expected,coalesce(actual,'success'); end if;
 insert into pg_temp.f06_results values(label);
end $$;
insert into auth.users(id,aud,role) select user_id,'authenticated','authenticated' from f06_ids;
set local role authenticated;
do $$
declare r record;
begin
 for r in select * from pg_temp.f06_ids loop
  perform set_config('request.jwt.claims', jsonb_build_object('sub',r.user_id,'role','authenticated')::text,true);
  perform public.initialize_personal_collections();
  update pg_temp.f06_ids set book=(select id from public.collections where kind='expense_book'),
   calendar=(select id from public.collections where kind='calendar') where slot=r.slot;
 end loop;
 for r in select * from pg_temp.f06_ids loop
  perform set_config('request.jwt.claims', jsonb_build_object('sub',r.user_id,'role','authenticated')::text,true);
  insert into public.expense_categories(id,book_id,name) values(r.category,r.book,'Food');
  insert into public.expenses(id,book_id,expense_date) values(r.expense,r.book,'2026-12-08');
  insert into public.expense_items(id,expense_id,book_id,position,name,unit_price_centavos,quantity,category_id)
   values(r.item,r.expense,r.book,0,'Lunch',12550,2,r.category);
  set constraints all immediate;
  set constraints all deferred;
 end loop;
end $$;
do $$
declare a record; b record; affected integer;
begin
 select * into a from pg_temp.f06_ids where slot='a'; select * into b from pg_temp.f06_ids where slot='b';
 perform set_config('request.jwt.claims', jsonb_build_object('sub',a.user_id,'role','authenticated')::text,true);
 perform pg_temp.ok((select count(*)=1 from public.expenses),'A reads only own expenses');
 perform pg_temp.ok((select count(*)=1 from public.expense_categories),'A reads only own categories');
 perform pg_temp.ok((select count(*)=1 from public.expense_items),'A reads only own items');
 perform pg_temp.ok((select line_total_centavos=25100 from public.expense_items where id=a.item),'exact server line total');
 update public.expenses set note='foreign' where id=b.expense; get diagnostics affected=row_count;
 perform pg_temp.ok(affected=0,'foreign update affects zero rows');
 delete from public.expense_items where id=b.item; get diagnostics affected=row_count;
 perform pg_temp.ok(affected=0,'foreign delete affects zero rows');
 perform pg_temp.rejected(format('insert into public.expense_categories(id,book_id,name) values(gen_random_uuid(),%L,''Bad'')',b.book),'23514','foreign insert denied');
 perform pg_temp.rejected(format('insert into public.expense_categories(id,book_id,name) values(gen_random_uuid(),%L,''Bad'')',a.calendar),'23514','calendar rejected');
 perform pg_temp.rejected(format('update public.expense_items set category_id=%L where id=%L',b.category,a.item),'23514','foreign-book category rejected');
 perform pg_temp.rejected(format('update public.expense_items set quantity=0 where id=%L',a.item),'23514','zero quantity rejected');
 perform pg_temp.rejected(format('update public.expense_items set quantity=10001 where id=%L',a.item),'23514','quantity maximum enforced');
 perform pg_temp.rejected(format('update public.expense_items set unit_price_centavos=-1 where id=%L',a.item),'23514','negative price rejected');
 perform pg_temp.rejected(format('update public.expense_items set unit_price_centavos=100000000 where id=%L',a.item),'23514','unit price maximum enforced');
 perform pg_temp.rejected(format('update public.expense_items set line_total_centavos=1 where id=%L',a.item),'428C9','client total tampering denied');
 perform pg_temp.rejected(format('update public.expenses set revision=99 where id=%L',a.expense),'42501','revision tampering denied');
 perform pg_temp.rejected(format('update public.expenses set book_id=%L where id=%L',b.book,a.expense),'42501','moving expense denied');
 perform pg_temp.rejected(format('update public.expenses set expense_date=''10000-01-01'' where id=%L',a.expense),'23514','date maximum enforced');
 perform pg_temp.rejected(format('update public.expenses set payment_method=''INVALID'' where id=%L',a.expense),'23514','payment method validated');
 perform pg_temp.rejected(format('update public.expense_items set name='''' where id=%L',a.item),'23514','blank item rejected');
 perform pg_temp.rejected(format('update public.expenses set note=repeat(''x'',1001) where id=%L',a.expense),'23514','note maximum enforced');
 perform pg_temp.rejected(format('insert into public.expense_items(id,expense_id,book_id,position,name,unit_price_centavos,quantity) values(gen_random_uuid(),%L,%L,0,''Duplicate'',1,1)',a.expense,a.book),'23505','duplicate position rejected');
 -- Deferred validation is forced inside each savepoint so no invalid fixture can leak.
 perform pg_temp.rejected(format('do $x$ begin insert into public.expenses(id,book_id,expense_date) values(gen_random_uuid(),%L,''2026-12-08''); set constraints all immediate; end $x$',a.book),'23514','header without items rolls back');
 perform pg_temp.rejected(format('do $x$ begin delete from public.expense_items where id=%L; set constraints all immediate; end $x$',a.item),'23514','last item removal rolls back');
 perform pg_temp.rejected(format('do $x$ begin update public.expense_items set unit_price_centavos=99999999,quantity=10000 where id=%L; insert into public.expense_items(id,expense_id,book_id,position,name,unit_price_centavos,quantity) values(gen_random_uuid(),%L,%L,1,''Overflow'',10000,1); set constraints all immediate; end $x$',a.item,a.expense,a.book),'23514','grand total maximum enforced atomically');
 perform pg_temp.ok((select line_total_centavos=25100 from public.expense_items where id=a.item),'failed aggregate write leaves original intact');
 update public.expense_items set quantity=3 where id=a.item;
 set constraints all immediate;
 perform pg_temp.ok((select line_total_centavos=37650 from public.expense_items where id=a.item),'item edit recomputes total');
 perform pg_temp.ok((select revision=3 from public.expenses where id=a.expense),'item edit advances parent revision');
perform pg_temp.rejected(format('update public.expense_items set name=chr(9) where id=%L',a.item),'23514','tab-only item rejected');
 perform pg_temp.rejected(format('update public.expense_categories set name=chr(160) where id=%L',a.category),'23514','nonbreaking-space category rejected');
 perform pg_temp.rejected(format('insert into public.expenses(id,book_id,expense_date,currency) values(gen_random_uuid(),%L,''2026-12-08'',''USD'')',a.book),'23514','non-PHP currency rejected');
 update public.expense_items set unit_price_centavos=99999999,quantity=10000 where id=a.item;
 insert into public.expense_items(id,expense_id,book_id,position,name,unit_price_centavos,quantity)
  values(gen_random_uuid(),a.expense,a.book,1,'Boundary',9999,1);
 perform pg_temp.ok((select sum(line_total_centavos)=999999999999 from public.expense_items where expense_id=a.expense),'exact maximum total accepted');
 perform pg_temp.rejected(format('update public.expense_items set unit_price_centavos=10000 where expense_id=%L and position=1',a.expense),'23514','one centavo above total rejected');
 perform set_config('request.jwt.claims',jsonb_build_object('sub',b.user_id,'role','authenticated')::text,true);
 perform pg_temp.ok((select count(*)=1 and bool_and(id=b.expense) from public.expenses),'B cannot see A');
 perform pg_temp.ok((select line_total_centavos=25100 from public.expense_items where id=b.item),'B unaffected by A edits');
 perform set_config('request.jwt.claims','{}',true);
 perform pg_temp.ok((select count(*)=0 from public.expenses),'missing subject sees no expenses');
end $$;
reset role;
set local role anon;
select pg_temp.rejected('select * from public.expenses','42501','anonymous expense read denied');
select pg_temp.rejected('select * from public.expense_items','42501','anonymous item read denied');
select pg_temp.rejected('select * from public.expense_categories','42501','anonymous category read denied');
reset role;
select count(*) as passed_assertions from f06_results;
rollback;
