-- F24. Run as the migration owner, all actors and records roll back.
begin;
set local statement_timeout='30s';
create temporary table team(actor uuid);
insert into team select gen_random_uuid() from generate_series(1,4);
insert into auth.users(id,aud,role) select actor,'authenticated','authenticated' from team;
grant select on team to authenticated;
set local role authenticated;
do $$
declare
    users uuid[]; i int;
    book uuid:=gen_random_uuid(); cal uuid:=gen_random_uuid(); hidden uuid:=gen_random_uuid();
    expense_id uuid:=gen_random_uuid(); event_id uuid:=gen_random_uuid();
    purchase jsonb; event jsonb; code text; result jsonb; role_name text; rev bigint;
begin
    select array_agg(actor) into users from pg_temp.team;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',users[1])::text,true);
    perform public.initialize_personal_collections();
    perform public.create_shared_collection(book,'expense_book','Trip');
    perform public.create_shared_collection(cal,'calendar','Plans');
    perform public.create_shared_collection(hidden,'expense_book','Other');
    perform public.create_shared_collection(book,'expense_book','Trip');
    if jsonb_array_length(public.shared_collections())<>3 then raise exception 'Catalog scope'; end if;
    purchase:=jsonb_build_object('version',1,'action','upsert_expense','book_id',book,'id',expense_id,
        'currency','PHP','date','2026-12-13','payment_method','CASH','expected_revision',null,'note','Lunch',
        'items',jsonb_build_array(jsonb_build_object('name','Rice','id',gen_random_uuid(),'category_id',gen_random_uuid(),
            'category_name','Meals','unit_price_centavos',2500,'quantity',2)));
    event:=jsonb_build_object('version',1,'action','upsert_activity','calendar_id',cal,'id',event_id,
        'title','Meeting','activity_date','2026-12-13','starts_at',null,'ends_at',null,'timezone',null,
        'location','','notes','','status','SCHEDULED','expected_revision',null);
    for i in 2..3 loop
        role_name:=case when i=2 then 'editor' else 'viewer' end;
        perform set_config('request.jwt.claims',jsonb_build_object('sub',users[1])::text,true);
        code:=public.create_invitation(book,role_name)->>'token';
        perform set_config('request.jwt.claims',jsonb_build_object('sub',users[i])::text,true);
        perform public.accept_invitation(code);
        if jsonb_array_length(public.shared_collections())<>1 then raise exception 'Book visibility'; end if;
        begin perform public.pull_activities(cal,0,10); raise exception 'Calendar leak';
        exception when insufficient_privilege then null; end;
        perform set_config('request.jwt.claims',jsonb_build_object('sub',users[1])::text,true);
        code:=public.create_invitation(cal,role_name)->>'token';
        perform set_config('request.jwt.claims',jsonb_build_object('sub',users[i])::text,true);
        perform public.accept_invitation(code);
        if (select count(*) from public.collections)<>2 or (select count(*) from public.memberships)<>2 then
            raise exception 'Personal, roster or unrelated collection leak';
        end if;
    end loop;
    for i in 2..4 loop
        perform set_config('request.jwt.claims',jsonb_build_object('sub',users[i])::text,true);
        if i=2 then
            if public.apply_expense(gen_random_uuid(),purchase)->>'status' is distinct from 'applied'
                or public.apply_activity(gen_random_uuid(),event)->>'status' is distinct from 'applied'
                then raise exception 'Editor create'; end if;
            rev:=(public.pull_expenses(book,0,1)->0->'expense'->>'revision')::bigint;
            purchase:=purchase||jsonb_build_object('expected_revision',rev,'note','Dinner');
            event:=event||'{"expected_revision":1,"title":"Dinner"}';
            if public.apply_expense(gen_random_uuid(),purchase)->>'status' is distinct from 'applied'
                or public.apply_activity(gen_random_uuid(),event)->>'revision' is distinct from '2'
                then raise exception 'Editor update'; end if;
            if public.apply_expense(gen_random_uuid(),purchase)->>'status' is distinct from 'conflict'
                then raise exception 'Stale revision'; end if;
        elsif i=3 then
            if (select sum(line_total_centavos) from public.expense_items) is distinct from 5000::numeric
                or (select count(*) from public.expense_categories)<>1 or (select count(*) from public.activities)<>1
                or jsonb_array_length(public.pull_expenses(book,0,10))<>2
                or jsonb_array_length(public.pull_activities(cal,0,10))<>2 then raise exception 'Viewer report % % % % % % %',
                    (select sum(line_total_centavos) from public.expense_items),(select count(*) from public.expense_categories),
                    (select count(*) from public.activities), jsonb_array_length(public.pull_expenses(book,0,10)),
                    jsonb_array_length(public.pull_activities(cal,0,10)),(select count(*) from public.expenses),(select count(*) from public.collections); end if;
        else
            if exists(select from public.expense_items) or exists(select from public.expenses)
                or exists(select from public.expense_categories) or exists(select from public.activities)
                or public.shared_collections()<>'[]'::jsonb then raise exception 'Unrelated read'; end if;
            begin perform public.pull_expenses(book,0,10); raise exception 'Expense leak';
            exception when insufficient_privilege then null; end;
            begin perform public.pull_activities(cal,0,10); raise exception 'Activity leak';
            exception when insufficient_privilege then null; end;
        end if;
        if i<>2 then
            foreach result in array array['{"expected_revision":null}'::jsonb,'{"expected_revision":2}'::jsonb,
                '{"expected_revision":2,"action":"delete_expense"}'::jsonb] loop
                begin perform public.apply_expense(gen_random_uuid(),purchase||result); raise exception 'Expense write';
                exception when insufficient_privilege then null; end;
                begin perform public.apply_activity(gen_random_uuid(),event||case when result?'action'
                    then result||'{"action":"delete_activity"}'::jsonb else result end); raise exception 'Activity write';
                exception when insufficient_privilege then null; end;
            end loop;
            begin update public.expenses set note='wrong' where id=expense_id; raise exception 'Direct DML';
            exception when insufficient_privilege then null; end;
        end if;
    end loop;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',users[1])::text,true);
    perform public.apply_expense(gen_random_uuid(),purchase||jsonb_build_object('expected_revision', (public.pull_expenses(book,1,1)->0->'expense'->>'revision')::bigint));
    perform public.apply_activity(gen_random_uuid(),event||'{"expected_revision":2}');
    result:=public.pull_expenses(book,2,1)->0->'expense';
    rev:=(result->>'revision')::bigint;
    if result->>'created_by' is distinct from users[2]::text or result->>'edited_by' is distinct from users[1]::text
        then raise exception 'Purchase attribution'; end if;
    result:=public.pull_activities(cal,2,1)->0->'activity';
    if result->>'created_by' is distinct from users[2]::text or result->>'edited_by' is distinct from users[1]::text
        then raise exception 'Calendar attribution'; end if;
    perform public.set_member_role(book,users[2],'viewer');
    perform set_config('request.jwt.claims',jsonb_build_object('sub',users[2])::text,true);
    begin perform public.apply_expense(gen_random_uuid(),purchase); raise exception 'Demoted write';
    exception when insufficient_privilege then null; end;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',users[1])::text,true);
    perform public.set_member_role(book,users[2],'editor');
    perform public.remove_member(book,users[3]);
    perform set_config('request.jwt.claims',jsonb_build_object('sub',users[3])::text,true);
    if exists(select from public.expense_items) or exists(select from public.expense_categories)
        or not exists(select from public.activities) then raise exception 'Revocation scope'; end if;
    begin perform public.pull_expenses(book,0,10); raise exception 'Revoked history';
    exception when insufficient_privilege then null; end;
    perform set_config('request.jwt.claims',jsonb_build_object('sub',users[2])::text,true);
    if public.apply_expense(gen_random_uuid(),purchase||jsonb_build_object('action','delete_expense','expected_revision',rev))->>'status' is distinct from 'applied'
        or public.apply_activity(gen_random_uuid(),event||'{"action":"delete_activity","expected_revision":3}')->>'status' is distinct from 'applied'
        then raise exception 'Delete'; end if;
    if exists(select from public.expense_items) or exists(select from public.activities) then raise exception 'Deleted visibility'; end if;
end $$;
reset role;
select 'PASS role matrix, reports, history, attribution and revocation' as result;
rollback;
