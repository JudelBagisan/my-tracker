-- F10 integration checks. No persistent fixture data.
begin;
set local statement_timeout='30s';
create temporary table sync_fixture(actor uuid, other_actor uuid);
insert into sync_fixture values(gen_random_uuid(),gen_random_uuid());
insert into auth.users(id,aud,role) select actor,'authenticated','authenticated' from sync_fixture
 union all select other_actor,'authenticated','authenticated' from sync_fixture;
grant select on sync_fixture to authenticated;
create temporary table sync_checks(label text primary key);
grant insert on sync_checks to authenticated;
create function pg_temp.verify(ok boolean,label text) returns void language plpgsql as $$
begin
 if ok is distinct from true then raise exception 'failed %',label; end if;
 insert into pg_temp.sync_checks values(label);
end $$;
set local role authenticated;
do $$
declare
 a uuid; b uuid; book uuid; op uuid:=gen_random_uuid(); expense uuid:=gen_random_uuid();
 change jsonb; item jsonb; first_ack jsonb; ack jsonb; page jsonb; deleted jsonb; bad jsonb;
begin
 select actor,other_actor into a,b from pg_temp.sync_fixture;
 perform set_config('request.jwt.claims',jsonb_build_object('sub',a,'role','authenticated')::text,true);
 perform public.initialize_personal_collections();
 select id into book from public.collections where kind='expense_book';
 item:=jsonb_build_object('id',gen_random_uuid(),'name','Rice','unit_price_centavos',1235,'quantity',2,
      'category_id',gen_random_uuid(),'category_name','Food');
 change:=jsonb_build_object('version',1,'action','upsert_expense','id',expense,'book_id',book,
     'expected_revision',null,'items',jsonb_build_array(item),'currency','PHP','date','2026-12-11','payment_method','CASH','note','');
 first_ack:=public.apply_expense(op,change);
 perform pg_temp.verify(first_ack->>'status'='applied' and first_ack->>'cursor'='1','create');
 perform pg_temp.verify(public.apply_expense(op,change)=first_ack,'retry');
 perform pg_temp.verify(public.apply_expense(op,change||'{"note":"changed"}')->>'status'='invalid','operation mismatch');
 perform pg_temp.verify(public.apply_expense(gen_random_uuid(),change)->>'status'='conflict','duplicate create');
 perform pg_temp.verify((select line_total_centavos=2470 from public.expense_items where expense_id=expense),'exact total');
 change:=change||jsonb_build_object('expected_revision',first_ack->'revision','note','edited');
 bad:=change||jsonb_build_object('items',jsonb_build_array(item,item||jsonb_build_object('id',gen_random_uuid(),'quantity',0)));
 perform pg_temp.verify(public.apply_expense(gen_random_uuid(),bad)->>'status'='invalid','invalid second item');
 perform pg_temp.verify((select note='' and revision=(first_ack->>'revision')::bigint from public.expenses where id=expense)
  and (select count(*)=1 from public.expense_items where expense_id=expense),'atomic rollback');
 ack:=public.apply_expense(gen_random_uuid(),change);
 perform pg_temp.verify(ack->>'status'='applied' and ack->>'cursor'='2','edit');
 perform pg_temp.verify(public.apply_expense(gen_random_uuid(),change)->>'status'='conflict','stale revision');
 deleted:=public.apply_expense(gen_random_uuid(),jsonb_build_object('version',1,'id',expense,'book_id',book,
   'action','delete_expense','expected_revision',ack->'revision'));
 perform pg_temp.verify(deleted->>'status'='applied' and deleted->>'cursor'='3','delete');
 page:=public.pull_expenses(book,0,2);
 perform pg_temp.verify(jsonb_array_length(page)=2 and page#>>'{0,expense,note}'='' and page#>>'{1,expense,note}'='edited','stable snapshots');
 perform pg_temp.verify(page#>>'{0,expense,items,0,category_name}'='Food','category');
 ack:=public.apply_expense(gen_random_uuid(),change||jsonb_build_object('expected_revision',deleted->'revision'));
 perform pg_temp.verify(ack->>'status'='applied' and ack->>'cursor'='4','restore');
 page:=public.pull_expenses(book,2,2);
 perform pg_temp.verify(page#>>'{0,expense,deleted_at}' is not null and page#>>'{1,expense,deleted_at}' is null,'tombstone and restore');
 perform pg_temp.verify(public.pull_expenses(book,4,100)='[]'::jsonb,'caught up');
 perform pg_temp.verify(not has_any_column_privilege('authenticated','public.expenses','UPDATE')
  and not has_any_column_privilege('authenticated','public.expense_categories','INSERT')
  and not has_table_privilege('authenticated','public.expense_items','DELETE'),'direct writes denied');
 perform pg_temp.verify(not has_function_privilege('anon','public.apply_expense(uuid,jsonb)','EXECUTE')
  and not has_function_privilege('anon','public.pull_expenses(uuid,bigint,integer)','EXECUTE'),'anonymous denied');
 begin perform public.pull_expenses(book,0,101); raise exception 'accepted oversized page';
 exception when invalid_parameter_value then perform pg_temp.verify(true,'page limit'); end;
 set constraints all immediate;
 set constraints all deferred;
 perform set_config('request.jwt.claims',jsonb_build_object('sub',b,'role','authenticated')::text,true);
 begin perform public.apply_expense(op,change); raise exception 'foreign mutation';
 exception when insufficient_privilege then perform pg_temp.verify(true,'foreign write denied'); end;
 begin perform public.pull_expenses(book,0,1); raise exception 'foreign read';
 exception when insufficient_privilege then perform pg_temp.verify(true,'foreign read denied'); end;
end $$;
reset role;
select count(*) as checks_passed from sync_checks;
rollback;
