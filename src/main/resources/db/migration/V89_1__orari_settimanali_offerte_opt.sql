-- Orari locali di Roma, indipendenti dalle proposte e dagli accordi acquisiti.
-- Le offerte anteriori a questa migrazione restano senza righe fino al primo salvataggio.
create table catalogo_orari_settimanali (
    opt_id uuid not null,
    misura_id bigint not null,
    giorno smallint not null,
    inizio time not null,
    fine time not null,
    constraint pk_catalogo_orari_settimanali primary key (opt_id, misura_id, giorno, inizio, fine),
    constraint fk_catalogo_orari_settimanali_offerta foreign key (opt_id, misura_id)
        references catalogo_offerte_opt (opt_id, misura_id) on delete cascade,
    constraint ck_catalogo_orari_settimanali_giorno check (giorno between 1 and 7),
    constraint ck_catalogo_orari_settimanali_intervallo check (inizio < fine and fine < time '24:00'),
    constraint ck_catalogo_orari_settimanali_minuti
        check (extract(second from inizio) = 0 and extract(second from fine) = 0)
);
