-- 계정과 로그인

create table user_account (
    id uuid primary key,
    login_id varchar(32) not null,
    nickname varchar(40) not null,
    role varchar(16) not null,
    parent_account_id uuid references user_account(id),
    school_level varchar(16),
    grade integer,
    password_hash varchar(255) not null,
    auth_version bigint not null default 0,
    created_at timestamp with time zone not null default current_timestamp,
    created_by varchar(255) not null,
    updated_at timestamp with time zone not null default current_timestamp,
    updated_by varchar(255) not null,
    constraint user_account_login_id_unique unique (login_id)
);
create index user_account_parent_student on user_account(parent_account_id, id);

create table auth_login_session (
    id uuid primary key,
    user_id uuid not null references user_account(id),
    realm varchar(16) not null,
    auth_version bigint not null default 0,
    absolute_expires_at timestamp with time zone not null,
    revoked_at timestamp with time zone,
    created_at timestamp with time zone not null default current_timestamp,
    created_by varchar(255) not null,
    updated_at timestamp with time zone not null default current_timestamp,
    updated_by varchar(255) not null
);
create index auth_login_session_user on auth_login_session(user_id);

create table auth_refresh_token (
    token_hash varchar(64) primary key,
    login_session_id uuid not null references auth_login_session(id) on delete cascade,
    expires_at timestamp with time zone not null,
    used_at timestamp with time zone,
    created_at timestamp with time zone not null default current_timestamp,
    created_by varchar(255) not null,
    updated_at timestamp with time zone not null default current_timestamp,
    updated_by varchar(255) not null
);
create index auth_refresh_token_session on auth_refresh_token(login_session_id);

-- 과목

create table learning_subject (
    code varchar(32) primary key,
    name varchar(80) not null,
    visible boolean not null,
    enabled boolean not null default true,
    display_order integer not null,
    created_at timestamp with time zone not null default current_timestamp,
    created_by varchar(255) not null default 'system',
    updated_at timestamp with time zone not null default current_timestamp,
    updated_by varchar(255) not null default 'system'
);

create table learning_subject_school_level (
    school_level varchar(16) not null,
    subject_code varchar(32) not null references learning_subject(code),
    created_at timestamp with time zone not null default current_timestamp,
    created_by varchar(255) not null default 'system',
    updated_at timestamp with time zone not null default current_timestamp,
    updated_by varchar(255) not null default 'system',
    primary key (school_level, subject_code)
);

create table student_learning_subject (
    student_id uuid not null references user_account(id),
    subject_code varchar(32) not null references learning_subject(code),
    created_at timestamp with time zone not null,
    created_by varchar(255) not null,
    updated_at timestamp with time zone not null,
    updated_by varchar(255) not null,
    primary key (student_id, subject_code)
);
create index student_learning_subject_subject on student_learning_subject(subject_code);

-- 학습 세션, 문제, 대화

create table learning_session (
    id uuid primary key,
    owner_id uuid not null references user_account(id),
    subject_code varchar(32) not null references learning_subject(code),
    title varchar(100) not null default '새 학습 세션',
    title_initialized boolean not null default false,
    state varchar(32) not null,
    hint_count integer not null default 0,
    active_problem_id bigint,
    last_activity_at timestamp with time zone not null,
    created_at timestamp with time zone not null default current_timestamp,
    created_by varchar(255) not null default 'system',
    updated_at timestamp with time zone not null default current_timestamp,
    updated_by varchar(255) not null default 'system'
);
create index learning_session_owner_order on learning_session(owner_id, id);

create table problem (
    id bigint generated always as identity primary key,
    session_id uuid not null references learning_session(id),
    statement text not null,
    state varchar(32) not null,
    hint_count integer not null,
    source_image_key varchar(40),
    created_at timestamp with time zone not null default current_timestamp,
    created_by varchar(255) not null default 'system',
    updated_at timestamp with time zone not null default current_timestamp,
    updated_by varchar(255) not null default 'system'
);
create index problem_session_order on problem(session_id, id);
alter table learning_session add foreign key (active_problem_id) references problem(id) on delete set null;

create table problem_hint (
    id bigint generated always as identity primary key,
    problem_id bigint not null references problem(id),
    hint_number integer not null,
    content text not null,
    created_at timestamp with time zone not null default current_timestamp,
    created_by varchar(255) not null default 'system',
    updated_at timestamp with time zone not null default current_timestamp,
    updated_by varchar(255) not null default 'system',
    unique (problem_id, hint_number)
);

create table problem_attempt (
    id bigint generated always as identity primary key,
    session_id uuid not null references learning_session(id),
    problem_id bigint references problem(id),
    submission text not null,
    feedback text not null,
    created_at timestamp with time zone not null default current_timestamp,
    created_by varchar(255) not null default 'system',
    updated_at timestamp with time zone not null default current_timestamp,
    updated_by varchar(255) not null default 'system'
);
create index problem_attempt_session on problem_attempt(session_id);
create index problem_attempt_problem on problem_attempt(problem_id);

create table conversation_message (
    id bigint generated always as identity primary key,
    session_id uuid not null references learning_session(id),
    role varchar(16) not null,
    sender_account_id uuid references user_account(id),
    problem_id bigint,
    content text not null,
    student_read_at timestamp with time zone,
    created_at timestamp with time zone not null default current_timestamp,
    created_by varchar(255) not null default 'system',
    updated_at timestamp with time zone not null default current_timestamp,
    updated_by varchar(255) not null default 'system',
    constraint conversation_message_problem_fk foreign key (problem_id) references problem(id) on delete set null
);
create index conversation_session_order on conversation_message(session_id, id);
create unique index conversation_problem on conversation_message(problem_id);

-- 기본 과목

insert into learning_subject (code, name, visible, display_order) values
    ('math', '수학', true, 10),
    ('korean', '국어', true, 20);

insert into learning_subject_school_level (school_level, subject_code) values
    ('ELEMENTARY', 'math'), ('ELEMENTARY', 'korean'),
    ('MIDDLE', 'math'), ('MIDDLE', 'korean'),
    ('HIGH', 'math'), ('HIGH', 'korean');
