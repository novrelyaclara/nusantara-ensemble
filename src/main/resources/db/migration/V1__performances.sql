create table performance (
    id          uuid primary key,
    song_id     text        not null,
    bpm         integer     not null check (bpm > 0),
    rounds      integer     not null check (rounds > 0),
    started_at  timestamptz not null,
    score       integer     not null check (score between 0 and 100)
);

create table performance_player (
    performance_id uuid    not null references performance (id) on delete cascade,
    position       integer not null,
    name           text    not null,
    primary key (performance_id, position)
);

create table performance_hit (
    performance_id uuid    not null references performance (id) on delete cascade,
    sequence       integer not null,
    round          integer not null,
    part           text    not null,
    at_ms          integer not null,
    primary key (performance_id, sequence)
);
