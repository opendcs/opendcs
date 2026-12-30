/**
This file contains the trigger function attached to numeric data tables.
It uses the comp_depends table to determine if any computations need to
be run when values are inserted, modified, or deleted, and creates
cp_comp_tasklist records accordingly.
*/
create or replace function comp_trigger () returns trigger
AS $$
DECLARE
	l_is_delete CHAR;
	l_ts_id INTEGER;
	l_start bigint;
	l_end bigint;
	l_flags INTEGER;
	l_source_id INTEGER;
	l_app_id_rec RECORD;
	l_message jsonb;
BEGIN
	IF TG_OP = 'DELETE' THEN
		return null;
	END IF;
	select min(sample_time)::bigint into l_start from new_table;
	select max(sample_time)::bigint into l_end from new_table;
	select distinct(source_id) into l_source_id from new_table fetch next 1 rows only;
	select ts_id into l_ts_id from new_table;
	l_message := json_build_object(
				'ts_id', l_ts_id,
				'begin', l_start,
				'end', l_end,
				'delete', 'N');

	FOR l_app_id_rec IN 
		select distinct loading_application_id 
		from cp_comp_depends, cp_computation
		where cp_comp_depends.ts_id = l_ts_id
		and cp_comp_depends.computation_id = cp_computation.computation_id
		and cp_computation.loading_application_id is not null
	LOOP
		raise notice 'Adding % for app % from source %', l_message, l_app_id_rec.loading_application_id, l_source_id;
		insert into cp_comp_tasklist(loading_application_id, source_id, message)
		values (l_app_id_rec.loading_application_id, l_source_id, l_message);
		raise notice 'Added';
	END LOOP;
	return null;
END;
$$ LANGUAGE 'plpgsql';
