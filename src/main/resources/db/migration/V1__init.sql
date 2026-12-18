-- The schema that Hibernate created from the entities on 2026-12-17, when Flyway replaced ddl-auto=update.
-- Never edit a migration that a database has run: Flyway rejects a changed checksum. Add a new file instead.
    create table account_deletion_jobs (
        revenue_cat_deleted boolean not null,
        created_at timestamp(6) with time zone not null,
        id uuid not null,
        user_id uuid not null unique,
        apple_refresh_token text,
        primary key (id)
    );

    create table body_measurements (
        body_fat_percentage float(53) check ((body_fat_percentage between 0 and 100)),
        measured_on date not null,
        skeletal_muscle_mass_kg float(53) check ((skeletal_muscle_mass_kg > 0 and skeletal_muscle_mass_kg <= 1000)),
        version integer default 0 not null,
        weight_kg float(53) check ((weight_kg > 0 and weight_kg <= 1000)),
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        measured_at timestamp(6) with time zone not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null,
        primary key (id),
        constraint body_measurement_has_value check (weight_kg is not null or body_fat_percentage is not null or skeletal_muscle_mass_kg is not null)
    );

    create table exercise_logs (
        position integer not null check ((position >= 0)),
        superset_with_next boolean not null,
        id uuid not null,
        training_log_id uuid not null,
        exercise_key varchar(255) not null,
        tracking_type varchar(255) not null check ((tracking_type in ('REPS','WEIGHT_REPS','TIME','TIME_DISTANCE'))),
        primary key (id),
        unique (training_log_id, position)
    );

    create table exercise_notes (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null,
        exercise_key text not null check ((length(trim(exercise_key)) > 0)),
        note text check ((length(trim(note)) between 1 and 500)),
        primary key (id),
        unique (user_id, exercise_key)
    );

    create table goals (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null,
        goal_json jsonb not null check ((jsonb_typeof(goal_json) = 'object' and jsonb_typeof(goal_json->'conditions') is not distinct from 'array' and jsonb_array_length(goal_json->'conditions') between 1 and 20 )),
        primary key (id)
    );

    create table gym_equipment (
        gym_id uuid not null,
        equipment_id varchar(255) not null check ((length(trim(equipment_id)) > 0)),
        primary key (gym_id, equipment_id)
    );

    create table gym_equipment_weight_ranges (
        increment float(53) not null check ((increment > 0 and increment < 'Infinity')),
        max_weight float(53) not null check ((max_weight >= min_weight and max_weight < 'Infinity')),
        min_weight float(53) not null check ((min_weight >= 0)),
        position integer check (position >= 0) not null,
        gym_equipment_weight_setting_id uuid not null,
        primary key (position, gym_equipment_weight_setting_id)
    );

    create table gym_equipment_weight_settings (
        bar_weight float(53) check ((bar_weight >= 0 and bar_weight < 'Infinity')),
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        gym_id uuid not null,
        id uuid not null,
        active_weight_method varchar(255) not null check ((active_weight_method in ('RANGE','BAR_AND_PLATES'))),
        bar_unit varchar(255) default 'LB' not null check ((bar_unit in ('KG','LB'))),
        equipment_id varchar(255) not null check ((length(trim(equipment_id)) > 0)),
        range_unit varchar(255) default 'LB' not null check ((range_unit in ('KG','LB'))),
        primary key (id),
        unique (gym_id, equipment_id)
    );

    create table gym_exercises (
        gym_id uuid not null,
        exercise_id varchar(255) not null check ((length(trim(exercise_id)) > 0)),
        primary key (gym_id, exercise_id)
    );

    create table gym_plate_denominations (
        weight float(53) not null check ((weight > 0 and weight < 'Infinity')),
        gym_equipment_weight_setting_id uuid not null,
        primary key (weight, gym_equipment_weight_setting_id)
    );

    create table gym_selections (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        gym_id uuid unique,
        id uuid not null,
        user_id uuid not null unique,
        primary key (id)
    );

    create table gyms (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null,
        name varchar(20) not null check ((length(trim(name)) > 0)),
        primary key (id)
    );

    create table measurement_settings (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null unique,
        distance_unit varchar(255) default 'KM' not null check ((distance_unit in ('KM','MI'))),
        primary key (id)
    );

    create table program_items (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        program_id uuid not null,
        sort_key text collate "C" not null,
        primary key (id),
        unique (program_id, sort_key)
    );

    create table program_selections (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        program_id uuid unique,
        user_id uuid not null unique,
        primary key (id)
    );

    create table programs (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        progress_started_at timestamp(6) with time zone not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null,
        name varchar(255) not null check ((length(trim(name)) between 1 and 50)),
        primary key (id)
    );

    create table refresh_tokens (
        created_at timestamp(6) with time zone not null,
        id uuid not null,
        user_id uuid not null,
        token_hash varchar(64) not null unique,
        primary key (id)
    );

    create table rest_timer_category_overrides (
        duration integer check ((duration >= 0)),
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null,
        category varchar(255) not null check ((category in ('COMPOUND_UPPER','COMPOUND_LOWER','ISOLATION_UPPER','ISOLATION_LOWER','CORE','BODYWEIGHT'))),
        primary key (id),
        unique (user_id, category)
    );

    create table rest_timer_exercise_overrides (
        duration integer check ((duration >= 0)),
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null,
        exercise_id varchar(255) not null check ((length(trim(exercise_id)) > 0)),
        primary key (id),
        unique (user_id, exercise_id)
    );

    create table set_logs (
        actual_distance float(53) check ((actual_distance >= 0)),
        actual_duration_seconds integer check ((actual_duration_seconds >= 0)),
        actual_reps integer check ((actual_reps between 1 and 9999)),
        actual_rir integer check ((actual_rir between 0 and 5)),
        actual_weight float(53) check ((actual_weight >= 0)),
        position integer not null check ((position >= 0)),
        exercise_log_id uuid not null,
        id uuid not null,
        parent_set_log_id uuid,
        actual_weight_unit varchar(255) not null check ((actual_weight_unit in ('KG','LB'))),
        set_type varchar(255) not null check ((set_type in ('WORKING','WARMUP','DROP','MYO','FAILURE'))),
        primary key (id),
        unique (exercise_log_id, position),
        constraint set_logs_not_own_parent check (parent_set_log_id <> id)
    );

    create table statistics_settings (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null unique,
        favorites_json jsonb check ((jsonb_typeof(favorites_json) = 'array')),
        primary key (id)
    );

    create table sync_change_log (
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        occurred_at timestamp(6) with time zone not null,
        sequence bigint generated by default as identity,
        device_id uuid not null,
        operation_id uuid not null,
        user_id uuid not null,
        changes jsonb not null,
        primary key (sequence),
        unique (user_id, operation_id)
    );

    create table sync_device_states (
        last_pulled_sequence bigint,
        last_seen_at timestamp(6) with time zone not null,
        device_id uuid not null,
        user_id uuid not null,
        primary key (device_id, user_id)
    );

    create table training_logs (
        duration_seconds integer,
        item_position_snapshot integer check ((item_position_snapshot >= 0)),
        completed_at timestamp(6) with time zone not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        started_at timestamp(6) with time zone,
        id uuid not null,
        program_id uuid,
        program_item_id uuid,
        source_workout_id uuid,
        user_id uuid not null,
        type varchar(31) not null check ((type in ('REST','WORKOUT'))),
        notes varchar(500),
        program_name_snapshot varchar(255) check ((length(trim(program_name_snapshot)) between 1 and 50)),
        workout_name_snapshot varchar(255),
        primary key (id),
        constraint training_logs_time_order check (completed_at >= started_at),
        constraint training_logs_program_snapshot check (num_nulls(program_id, program_item_id, program_name_snapshot, item_position_snapshot) in (0, 4)),
        constraint training_logs_workout_details check (type <> 'WORKOUT' or (     workout_name_snapshot is not null and length(trim(workout_name_snapshot)) between 1 and 40     and duration_seconds is not null and duration_seconds >= 0     and notes is not null     and source_workout_id is not null     and started_at is not null ) )
    );

    create table user_body_profiles (
        birth_year integer check ((birth_year between 1900 and extract(year from current_date))),
        height_cm float(53) check ((height_cm between 80 and 250)),
        version integer default 0 not null,
        weight_kg float(53) check ((weight_kg > 0 and weight_kg <= 300)),
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null unique,
        sex varchar(255) check ((sex in ('FEMALE','MALE'))),
        primary key (id),
        constraint body_profile_complete check (num_nonnulls(sex, birth_year, height_cm, weight_kg) in (0, 4))
    );

    create table user_identities (
        created_at timestamp(6) with time zone not null,
        id uuid not null,
        user_id uuid not null,
        provider varchar(255) not null check ((provider in ('GOOGLE','APPLE'))),
        provider_subject varchar(255) not null,
        primary key (id),
        constraint user_identities_provider_subject_key unique (provider, provider_subject)
    );

    create table users (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        pruned_sequence bigint default 0 not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        name varchar(255) not null,
        primary key (id)
    );

    create table warmup_default_schemes (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null unique,
        primary key (id)
    );

    create table warmup_default_steps (
        position integer check (position >= 0) not null check ((position>=0)),
        reps integer check ((reps between 1 and 9999)),
        weight_percentage float(53) not null check ((weight_percentage between 0 and 100)),
        scheme_id uuid not null,
        primary key (position, scheme_id)
    );

    create table warmup_schemes (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null,
        exercise_key varchar(255) not null check ((length(trim(exercise_key)) > 0)),
        primary key (id),
        unique (user_id, exercise_key)
    );

    create table warmup_steps (
        position integer check (position >= 0) not null check ((position>=0)),
        reps integer check ((reps between 1 and 9999)),
        weight_percentage float(53) not null check ((weight_percentage between 0 and 100)),
        scheme_id uuid not null,
        primary key (position, scheme_id)
    );

    create table workout_exercises (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        workout_id uuid not null,
        exercise_key varchar(255) not null check ((length(trim(exercise_key)) > 0)),
        sort_key text collate "C" not null,
        superset_with varchar(255) not null check ((superset_with in ('NONE','PREVIOUS','NEXT'))),
        primary key (id),
        unique (workout_id, sort_key)
    );

    create table workout_sets (
        target_distance float(53),
        target_duration_seconds integer,
        target_reps_max integer check ((target_reps_max between 0 and 9999)),
        target_reps_min integer check ((target_reps_min between 0 and 9999)),
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        parent_workout_set_id uuid,
        workout_exercise_id uuid not null,
        set_type varchar(255) not null check ((set_type in ('WORKING','WARMUP','DROP','MYO','FAILURE'))),
        sort_key text collate "C" not null,
        primary key (id),
        unique (workout_exercise_id, sort_key),
        constraint workout_sets_reps_order check (target_reps_min <= target_reps_max),
        constraint workout_sets_not_own_parent check (parent_workout_set_id <> id)
    );

    create table workout_settings (
        rest_timer_enabled boolean default true not null,
        rir_tracking_enabled boolean default true not null,
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        user_id uuid not null unique,
        primary key (id)
    );

    create table workouts (
        version integer default 0 not null,
        created_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        updated_at timestamp(6) with time zone default CURRENT_TIMESTAMP not null,
        id uuid not null,
        program_item_id uuid not null unique,
        user_id uuid not null,
        name varchar(255) not null check ((length(trim(name)) between 1 and 40)),
        primary key (id)
    );

    create index IDXo52a3o7785j2220huvvgu9l54 
       on body_measurements (user_id, measured_on, measured_at);

    create index IDX60qekqs7i2nnof57go8skgy5m 
       on goals (user_id);

    create index gym_equipment_weight_ranges_setting_id_idx 
       on gym_equipment_weight_ranges (gym_equipment_weight_setting_id);

    create index IDX6wtf9jj9n44lt4l0xmrewhwyl 
       on gym_exercises (exercise_id, gym_id);

    create index gym_plate_denominations_setting_id_idx 
       on gym_plate_denominations (gym_equipment_weight_setting_id);

    create index gyms_user_id_idx 
       on gyms (user_id);

    create index programs_user_id_idx 
       on programs (user_id);

    create index refresh_tokens_user_id_idx 
       on refresh_tokens (user_id);

    create index set_logs_parent_set_log_id_idx 
       on set_logs (parent_set_log_id);

    create index sync_change_log_user_sequence_idx 
       on sync_change_log (user_id, sequence);

    create index training_logs_user_id_idx 
       on training_logs (user_id);

    create index warmup_default_steps_scheme_id_idx 
       on warmup_default_steps (scheme_id);

    create index warmup_steps_scheme_id_idx 
       on warmup_steps (scheme_id);

    create index workout_sets_parent_workout_set_id_idx 
       on workout_sets (parent_workout_set_id);

    create index workouts_user_id_idx 
       on workouts (user_id);

    alter table if exists body_measurements 
       add constraint FKy9ylsvx09l4bwlanv7ayu9f1 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists exercise_logs 
       add constraint FKld83ut4w5v1adnfh254jw6i8l 
       foreign key (training_log_id) 
       references training_logs 
       on delete cascade;

    alter table if exists exercise_notes 
       add constraint FKc8jh3ybmqhff6185hdgt4jljm 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists goals 
       add constraint FKb1mp6ulyqkpcw6bc1a2mr7v1g 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists gym_equipment 
       add constraint FKnp8cwk6a826qhjh6x3buix7jx 
       foreign key (gym_id) 
       references gyms 
       on delete cascade;

    alter table if exists gym_equipment_weight_ranges 
       add constraint FKrn6e12s8yquodlwwlhk9ak5to 
       foreign key (gym_equipment_weight_setting_id) 
       references gym_equipment_weight_settings 
       on delete cascade;

    alter table if exists gym_equipment_weight_settings 
       add constraint FK7jw92e8bs4hneoitym0t1mdt 
       foreign key (gym_id) 
       references gyms 
       on delete cascade;

    alter table if exists gym_exercises 
       add constraint FKr6u19im300imbx3jjk37o000u 
       foreign key (gym_id) 
       references gyms 
       on delete cascade;

    alter table if exists gym_plate_denominations 
       add constraint FK5v8my88ghmkqjgxb1avhtd6mn 
       foreign key (gym_equipment_weight_setting_id) 
       references gym_equipment_weight_settings 
       on delete cascade;

    alter table if exists gym_selections 
       add constraint FKocdfkt83x37cf6rda0po55vr0 
       foreign key (gym_id) 
       references gyms 
       on delete set null;

    alter table if exists gym_selections 
       add constraint FK41d0a72r0b5xrrgr6hiw7q0jm 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists gyms 
       add constraint FKdcp85kqo2rqhj9pjh9s4u2j15 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists measurement_settings 
       add constraint FK9brnro98yt2be6whiq7ym4qxs 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists program_items 
       add constraint FKlv2p1l24xxrckbkrpqhw1f0ln 
       foreign key (program_id) 
       references programs 
       on delete cascade;

    alter table if exists program_selections 
       add constraint FK85fuqvapq2ayhnx0xbwhdv6dl 
       foreign key (program_id) 
       references programs 
       on delete set null;

    alter table if exists program_selections 
       add constraint FKnrl6qfbibo114e3j5h9eytl6a 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists programs 
       add constraint FK9k50s05eujcmatxpbo7vfwby0 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists refresh_tokens 
       add constraint FK1lih5y2npsf8u5o3vhdb9y0os 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists rest_timer_category_overrides 
       add constraint FKench21gx222a39fqt1gs9iyeu 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists rest_timer_exercise_overrides 
       add constraint FKf1088xbwqbqv327ixvhh91nqi 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists set_logs 
       add constraint FKf5mcltk9027npj8m6l4jey1sc 
       foreign key (exercise_log_id) 
       references exercise_logs 
       on delete cascade;

    alter table if exists set_logs 
       add constraint FKiqwxpvt9nj57np4jh4ia0af81 
       foreign key (parent_set_log_id) 
       references set_logs 
       on delete cascade;

    alter table if exists statistics_settings 
       add constraint FKo38t6tf8jcdsilfeqesqacreg 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists sync_change_log 
       add constraint FKfl0wsgkqvr7ckxv4704bsqlri 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists sync_device_states 
       add constraint FKg5bermqhdqax1pkllgaiy264u 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists training_logs 
       add constraint FK2muoh4w9ljuko9sdql1r782wh 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists user_body_profiles 
       add constraint FK94y4efoue97dijxct4idj5e0h 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists user_identities 
       add constraint FKl8i188j5rgpteq6erbt6x1h0m 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists warmup_default_schemes 
       add constraint FKagyi5jxfitxh97at6x9se7ea7 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists warmup_default_steps 
       add constraint FK13l1ibup5mu5aoeqpssygtavy 
       foreign key (scheme_id) 
       references warmup_default_schemes 
       on delete cascade;

    alter table if exists warmup_schemes 
       add constraint FKitqiwc648dv4xc1bq7thdy5hq 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists warmup_steps 
       add constraint FKg87uyr24k3um4lliq5aeftmny 
       foreign key (scheme_id) 
       references warmup_schemes 
       on delete cascade;

    alter table if exists workout_exercises 
       add constraint FKd2ychryarm8gp13672lojwr78 
       foreign key (workout_id) 
       references workouts 
       on delete cascade;

    alter table if exists workout_sets 
       add constraint FKphju5g20239v16iq2tarois4l 
       foreign key (parent_workout_set_id) 
       references workout_sets 
       on delete cascade;

    alter table if exists workout_sets 
       add constraint FK344fsmivnj500l86uf14e2yrm 
       foreign key (workout_exercise_id) 
       references workout_exercises 
       on delete cascade;

    alter table if exists workout_settings 
       add constraint FK8wfgadmc0l0infvitc2ky4ov1 
       foreign key (user_id) 
       references users 
       on delete cascade;

    alter table if exists workouts 
       add constraint FKjrgpbbqyqcc5gdxyoof14pd1n 
       foreign key (program_item_id) 
       references program_items 
       on delete cascade;

    alter table if exists workouts 
       add constraint FKpf8ql3wbw2drijbk1ugfvki3d 
       foreign key (user_id) 
       references users 
       on delete cascade;
