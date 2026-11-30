create table richieste_proposte_appuntamento (
    id uuid primary key,
    ordine bigint generated always as identity,
    richiesta_id uuid not null references richieste (id) on delete cascade,
    autore varchar(16) not null check (autore in ('BANCO', 'EROGATORE')),
    modalita varchar(16) not null check (modalita in ('IN_PRESENZA', 'A_DISTANZA')),
    data_ora timestamp with time zone not null,
    luogo varchar(500),
    link varchar(2048),
    note varchar(1000),
    stato varchar(16) not null check (stato in ('ATTIVA', 'SOSTITUITA', 'ACCETTATA')),
    creata_il timestamp with time zone not null,
    check ((modalita = 'IN_PRESENZA' and luogo is not null and link is null)
        or (modalita = 'A_DISTANZA' and luogo is null and link is not null))
);

create index richieste_proposte_storico_idx on richieste_proposte_appuntamento (richiesta_id, ordine);
