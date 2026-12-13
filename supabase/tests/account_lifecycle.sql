-- Synthetic identities only. All changes roll back, including the test deletion.
begin;
set local statement_timeout='30s';
create temporary table lifecycle as select gen_random_uuid() a,gen_random_uuid() b,gen_random_uuid() sid,
    gen_random_uuid() book,gen_random_uuid() cal;
insert into auth.users(id,aud,role) select unnest(array[a,b]),'authenticated','authenticated' from lifecycle;
insert into auth.sessions(id,user_id,created_at) select sid,a,now() from lifecycle;
insert into auth.sessions(id,user_id,created_at) select b,a,now()-interval '1 hour' from lifecycle;
grant select on lifecycle to authenticated;
set local role authenticated;
do $$
declare a uuid; b uuid; sid uuid; book uuid; cal uuid; code text; claims jsonb;
    purchase jsonb; event jsonb; expense_id uuid:=gen_random_uuid(); event_id uuid:=gen_random_uuid();
begin
    select * into a,b,sid,book,cal from pg_temp.lifecycle;
    claims:=jsonb_build_object('sub',a,'session_id',sid);
    perform set_config('request.jwt.claims',claims::text,true);
    perform public.initialize_personal_collections();
    perform public.account_profile('Private test','Asia/Tokyo');
    if public.account_profile()->>'zone' is distinct from 'Asia/Tokyo' then raise exception 'Profile'; end if;
    if public.delete_my_account(a) is distinct from 'reauth' then raise exception 'Missing password'; end if;
    claims:=claims||'{"amr":[{"method":"password"}]}'::jsonb;
    perform set_config('request.jwt.claims',(claims||jsonb_build_object('session_id',b))::text,true);
    if public.delete_my_account(a) is distinct from 'reauth' then raise exception 'Stale login'; end if;
    perform set_config('request.jwt.claims',claims::text,true);
    begin perform public.delete_my_account(b); raise exception 'Wrong account';
    exception when insufficient_privilege then null; end;
    perform public.create_shared_collection(book,'expense_book','Trip');
    perform public.create_shared_collection(cal,'calendar','Plans');
    perform public.create_shared_collection(gen_random_uuid(),'calendar','Solo');
    purchase:=jsonb_build_object('version',1,'action','upsert_expense','book_id',book,'id',expense_id,
        'currency','PHP','date','2026-12-13','payment_method','CASH','expected_revision',null,'note','Lunch',
        'items',jsonb_build_array(jsonb_build_object('name','Rice','id',gen_random_uuid(),'category_id',gen_random_uuid(),
            'category_name','Meals','unit_price_centavos',2500,'quantity',2)));
    event:=jsonb_build_object('version',1,'action','upsert_activity','calendar_id',cal,'id',event_id,
        'title','Meeting','activity_date','2026-12-13','starts_at',null,'ends_at',null,'timezone',null,
        'location','','notes','','status','SCHEDULED','expected_revision',null);
    perform public.apply_expense(gen_random_uuid(),purchase);
    perform public.apply_activity(gen_random_uuid(),event);
    perform public.apply_expense(gen_random_uuid(),purchase||jsonb_build_object(
        'book_id',(select id from public.collections where is_personal and kind='expense_book'),
        'id',gen_random_uuid(),'items',jsonb_build_array(
            (purchase->'items'->0)||jsonb_build_object('id',gen_random_uuid(),'category_id',gen_random_uuid()))));
    perform public.apply_activity(gen_random_uuid(),event||jsonb_build_object(
        'calendar_id',(select id from public.collections where is_personal and kind='calendar'),'id',gen_random_uuid()));
    code:=public.create_invitation(book,'viewer')->>'token';
    perform set_config('request.jwt.claims',jsonb_build_object('sub',b)::text,true);
    perform public.accept_invitation(code);
    begin perform public.transfer_collection(book,a); raise exception 'Non-owner';
    exception when insufficient_privilege then null; end;
    perform set_config('request.jwt.claims',claims::text,true);
    if public.delete_my_account(a) is distinct from 'transfer_required' then raise exception 'Viewer left'; end if;
    begin perform public.transfer_collection(book,b); raise exception 'Viewer transfer';
    exception when insufficient_privilege then null; end;
    perform public.set_member_role(book,b,'editor');
    code:=public.create_invitation(cal,'editor')->>'token';
    perform set_config('request.jwt.claims',jsonb_build_object('sub',b)::text,true);
    perform public.accept_invitation(code);
    perform set_config('request.jwt.claims',claims::text,true);
    code:=public.create_invitation(book,'editor')->>'token';
    perform public.transfer_collection(book,b);
    begin perform public.create_invitation(book,'editor'); raise exception 'Former owner can invite';
    exception when insufficient_privilege then null; end;
    if public.delete_my_account(a) is distinct from 'transfer_required' then raise exception 'Calendar left'; end if;
    perform public.transfer_collection(cal,b);
    if public.delete_my_account(a) is distinct from 'deleted' then raise exception 'Deletion'; end if;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',b)::text,true);
    if public.list_members(book)::text like '%Private test%' or jsonb_array_length(public.list_members(cal))<>1
        or jsonb_array_length(public.pull_expenses(book,0,10))<>1 or jsonb_array_length(public.pull_activities(cal,0,10))<>1
        then raise exception 'Shared history or privacy'; end if;
end $$;
reset role;
set constraints all immediate;
do $$
begin
    if exists(select 1 from app_private.invitations join lifecycle on collection_id=book
              where revoked_at is null and accepted_at is null)
        or exists(select 1 from auth.users join lifecycle on id=a)
        or exists(select 1 from public.profiles join lifecycle on id=a)
        or exists(select 1 from public.collections join lifecycle on owner_id=a)
        or exists(select 1 from public.memberships join lifecycle on user_id=a)
        or exists(select 1 from auth.sessions join lifecycle on user_id=a)
        or (select count(*) from public.collections join lifecycle on owner_id=b and id in (book,cal))<>2
        then raise exception 'Incomplete cascade or transfer'; end if;
end $$;
rollback;
