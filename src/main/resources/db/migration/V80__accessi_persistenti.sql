-- «Resta connesso su questo dispositivo» (#532): una riga per dispositivo su cui l'utente ha scelto di restare
-- connesso. Il cookie del dispositivo porta l'ID della riga e un segreto casuale; qui resta solo l'impronta SHA-256
-- del segreto, che cambia a ogni ripristino dell'accesso. L'impronta precedente resta valida per pochi secondi, per
-- le richieste partite insieme con il segreto di prima.
-- La versione delle credenziali è quella dell'account all'emissione: un cambio o recupero della password, una
-- riattivazione o la rimozione di una passkey la aumentano e il ripristino non riesce più. La revoca dell'account
-- elimina le righe; il cascade resta come rete di sicurezza.
create table utenze_accessi_persistenti (
    id uuid not null,
    account_id uuid not null,
    -- esadecimale dell'impronta SHA-256 del segreto
    impronta varchar(64) not null,
    impronta_precedente varchar(64),
    ruotato_il timestamp with time zone,
    versione_credenziali bigint not null,
    creato_il timestamp with time zone not null,
    usato_il timestamp with time zone not null,
    scadenza timestamp with time zone not null,
    constraint pk_utenze_accessi_persistenti primary key (id),
    constraint fk_utenze_accessi_persistenti_account foreign key (account_id)
        references utenze_account (id) on delete cascade,
    constraint ck_utenze_accessi_persistenti_scadenza check (scadenza > creato_il)
);

create index ix_utenze_accessi_persistenti_account on utenze_accessi_persistenti (account_id);
create index ix_utenze_accessi_persistenti_scadenza on utenze_accessi_persistenti (scadenza);
