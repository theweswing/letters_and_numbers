-- V1__baseline.sql
-- Content and player tables, transcribed from docs/01-ARCHITECTURE.md §3. Flyway migrations
-- are never modified after merge — a schema change from here on is a new V<n> migration.
--
-- gen_random_uuid() is built into Postgres 13+ core; citext needs its extension enabled.

create extension if not exists citext;

-- ---------------------------------------------------------------------------------------
-- §3.1 Content (write-once, generated offline)
-- ---------------------------------------------------------------------------------------

create table letter_set (
  id              bigint primary key generated always as identity,
  signature       char(9)     not null unique,   -- sorted letters, the natural key
  nine_word       text        not null,          -- the canonical nine to reveal
  word_count      integer     not null,
  difficulty      smallint    not null,          -- 1..5, see 02-CONTENT-GENERATION §4
  vowel_count     smallint    not null,
  created_at      timestamptz not null default now()
);

create table letter_set_word (
  letter_set_id   bigint  not null references letter_set(id) on delete cascade,
  word            text    not null,
  length          smallint not null,
  primary key (letter_set_id, word)
);
create index on letter_set_word (letter_set_id, length);

create table number_set (
  id              bigint primary key generated always as identity,
  tiles           smallint[]  not null,          -- exactly 6, as generated (unshuffled)
  target          smallint    not null check (target between 101 and 999),
  large_count     smallint    not null,
  min_steps       smallint    not null,          -- exact, from the subset DP
  solution_count  integer     not null,          -- distinct canonical exact solutions
  reference_solution jsonb    not null,          -- [{a,op,b,result}, ...]
  difficulty      smallint    not null,
  created_at      timestamptz not null default now(),
  unique (tiles, target)
);

-- ---------------------------------------------------------------------------------------
-- §3.2 Scheduling. Two tables, not one polymorphic table — the database enforces which
-- puzzle type a row is, rather than a nullable-FK runtime check.
-- ---------------------------------------------------------------------------------------

create table letter_puzzle (
  id              bigint primary key generated always as identity,
  puzzle_date     date    not null unique,
  puzzle_number   integer not null unique,       -- 1-based, for sharing: "Letters #412"
  letter_set_id   bigint  not null references letter_set(id),
  display_letters char(9) not null,              -- the shuffled order everyone sees
  unique (letter_set_id)                         -- a set is never reused
);

create table number_puzzle (
  id              bigint primary key generated always as identity,
  puzzle_date     date    not null unique,
  puzzle_number   integer not null unique,
  number_set_id   bigint  not null references number_set(id),
  display_tiles   smallint[] not null,
  unique (number_set_id)
);

-- ---------------------------------------------------------------------------------------
-- §3.3 Players and accounts
-- ---------------------------------------------------------------------------------------

create table player (
  id            uuid primary key default gen_random_uuid(),
  created_at    timestamptz not null default now(),
  last_seen_at  timestamptz not null default now(),
  display_name  text,
  timezone      text,                              -- reserved; unused in v1 (UTC)
  merged_into   uuid references player(id)          -- set when this player was absorbed
);

create table account (
  id             bigint primary key generated always as identity,
  player_id      uuid not null unique references player(id),
  email          citext not null unique,
  password_hash  text   not null,                  -- bcrypt, cost 12
  email_verified boolean not null default false,
  created_at     timestamptz not null default now()
);

-- ---------------------------------------------------------------------------------------
-- §3.4 Rounds and plays. `unique (player_id, puzzle_id)` is load-bearing: it is what makes
-- a duplicate submit a no-op instead of a second attempt, a restarted clock, or a
-- double-counted stat. The prototype had no such constraint.
-- ---------------------------------------------------------------------------------------

create table letter_play (
  id                bigint primary key generated always as identity,
  player_id         uuid    not null references player(id),
  letter_puzzle_id  bigint  not null references letter_puzzle(id),
  started_at        timestamptz not null,
  deadline_at       timestamptz not null,
  submitted_at      timestamptz,
  word              text,
  score             smallint,                      -- null until submitted
  valid             boolean,
  mode              text not null check (mode in ('DAILY','ARCHIVE')),
  counted_for_streak boolean not null default false,
  unique (player_id, letter_puzzle_id)             -- one attempt, ever
);

create table number_play (
  id                bigint primary key generated always as identity,
  player_id         uuid    not null references player(id),
  number_puzzle_id  bigint  not null references number_puzzle(id),
  started_at        timestamptz not null,
  deadline_at       timestamptz not null,
  submitted_at      timestamptz,
  steps             jsonb,                          -- validated step list as replayed
  result            integer,
  raw_differential  integer,                        -- |result - target|, uncapped
  score             smallint check (score between 0 and 10),  -- min(raw_differential, 10)
  solved            boolean,
  solution_signature text,                          -- canonical form, for tallies
  mode              text not null check (mode in ('DAILY','ARCHIVE')),
  counted_for_streak boolean not null default false,
  unique (player_id, number_puzzle_id)
);

-- ---------------------------------------------------------------------------------------
-- §3.5 Aggregates, updated on write — never computed by loading every play. All writes to
-- these tables go through PuzzleStatsWriter (see docs/09-SCALING.md §4.1); that is an
-- application-layer rule, not something the schema itself can enforce.
-- ---------------------------------------------------------------------------------------

create table letter_puzzle_stats (
  letter_puzzle_id bigint primary key references letter_puzzle(id),
  plays            integer not null default 0,
  score_sum        integer not null default 0,
  invalid_plays    integer not null default 0,
  hist             integer[] not null default '{0,0,0,0,0,0,0,0,0,0}'  -- index = score 0..9
);

create table letter_puzzle_word_tally (
  letter_puzzle_id bigint not null references letter_puzzle(id),
  word             text   not null,
  plays            integer not null default 0,
  primary key (letter_puzzle_id, word)
);

create table number_puzzle_stats (
  number_puzzle_id bigint primary key references number_puzzle(id),
  plays            integer not null default 0,
  solved_plays     integer not null default 0,
  score_sum        integer not null default 0,
  -- index = capped score 0..10. Fixed 11 buckets, mirroring the Letters histogram.
  hist             integer[] not null default '{0,0,0,0,0,0,0,0,0,0,0}'
);

create table number_puzzle_solution_tally (
  number_puzzle_id   bigint not null references number_puzzle(id),
  solution_signature text   not null,
  plays              integer not null default 0,
  example_steps      jsonb  not null,
  primary key (number_puzzle_id, solution_signature)
);

-- ---------------------------------------------------------------------------------------
-- §3.6 Streaks and challenges
-- ---------------------------------------------------------------------------------------

create table streak (
  player_id      uuid not null references player(id),
  game           text not null check (game in ('LETTERS','NUMBERS')),
  current_length integer not null default 0,
  longest_length integer not null default 0,
  last_played_date date,
  primary key (player_id, game)
);

-- Note the explicit `letter_play_id` FK column name below. The prototype's equivalent
-- migration declared `t.bigint :letter_result_id`, which Rails auto-suffixed to
-- `letter_result_id_id`, silently breaking the `belongs_to` association — see
-- docs/05-PROTOTYPE-NOTES.md §2.2. Flyway SQL makes the column name unambiguous.
create table challenge (
  id             bigint primary key generated always as identity,
  letter_play_id bigint not null references letter_play(id),
  word           text   not null,
  letter_set_id  bigint not null references letter_set(id),
  status         text   not null default 'PENDING'
                 check (status in ('PENDING','APPROVED','REJECTED')),
  note           text,
  created_at     timestamptz not null default now(),
  reviewed_at    timestamptz,
  unique (letter_play_id)
);
