
drop table cp_comp_tasklist;

create table cp_comp_tasklist(
    -- something convient for lookup
    record_num bigserial not null primary key,

    loading_application_id bigint not null references hdb_loading_application(loading_application_id),
    source_id bigint not null references tsdb_data_source(source_id),

    time_loaded timestamptz not null default now(),
    fail_time timestamptz,

    message jsonb not null -- actual data
    -- something like
    -- {
    --     "ts_id": 1,
    --     "begin": "2026-12...",
    --     "end": "2026-12...",
    --     "deleteFlag": false
    -- }
);

create unique index cp_comp_tasklist_idx_app
    on cp_comp_tasklist(loading_application_id, record_num)
;

create index cp_comp_tasklist_idx_time
    on cp_comp_tasklist
    using brin(loading_application_id, time_loaded)
;


do $$
declare
  i int;
  tbl_name varchar(4);
begin
  
  for i in 1..${NUM_TS_TABLES}
  loop
    tbl_name := to_char(i,'fm0000');
    -- remove the old one
    execute 'drop trigger if exists TS_NUM_' || tbl_name ||'_TRIG on TS_NUM_' || tbl_name;

    execute 'create or replace trigger TS_NUM_' || tbl_name || '__INSERT_TRIG
        after insert on TS_NUM_' || tbl_name || ' 
        referencing NEW TABLE AS new_table
        for each statement execute function comp_trigger()';

    execute 'create or replace trigger TS_NUM_' || tbl_name || '_UPDATE_TRIG
        after update on TS_NUM_' || tbl_name || ' 
        referencing NEW TABLE AS new_table OLD TABLE AS old_table
        for each statement execute function comp_trigger()';

    execute 'create or replace trigger TS_NUM_' || tbl_name || '_DELETE_TRIG
        after delete on TS_NUM_' || tbl_name || ' 
        referencing OLD TABLE AS old_table
        for each statement execute function comp_trigger()';
  end loop;
end$$;