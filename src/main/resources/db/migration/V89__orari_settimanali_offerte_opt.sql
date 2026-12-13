-- Orari locali di Roma, indipendenti dalle proposte e dagli accordi acquisiti.
-- Le offerte anteriori a questa migrazione restano senza righe fino al primo salvataggio.
create table catalogo_orari_settimanali (
    opt_id uuid not null,
    misura_id bigint not null,
    giorno smallint not null check (giorno between 1 and 7),
    inizio time not null,
    fine time not null,
    primary key (opt_id, misura_id, giorno, inizio, fine),
    foreign key (opt_id, misura_id) references catalogo_offerte_opt (opt_id, misura_id) on delete cascade,
    check (inizio < fine and fine < time '24:00'),
    check (extract(second from inizio) = 0 and extract(second from fine) = 0)
);
