-- Assistenti AI collegati con MCP (ADR-022). Il Banco li accende per ruolo dalle impostazioni sbloccate: nascono tutti
-- spenti. Un assistente si collega solo da un client il cui dominio il Banco ha ammesso.

-- Un interruttore per ruolo. La revisione impedisce di sovrascrivere in silenzio la scelta di un altro utente del Banco.
create table agenti_ruoli (
    ruolo varchar(20) primary key,
    attivi boolean not null default false,
    versione_record bigint not null default 0,
    aggiornata_il timestamp with time zone,
    aggiornata_da uuid,
    constraint ck_agenti_ruoli_ruolo check (ruolo in ('BANCO', 'OPT', 'OPERATORE')),
    constraint fk_agenti_ruoli_autore foreign key (aggiornata_da) references utenze_account (id) on delete set null
);

insert into agenti_ruoli (ruolo) values ('BANCO'), ('OPT'), ('OPERATORE');

-- Domini dei client da cui un assistente può collegarsi: l'host del documento che descrive il client (client_id).
create table agenti_client_ammessi (
    host varchar(253) primary key,
    aggiunto_il timestamp with time zone not null,
    aggiunto_da uuid,
    constraint ck_agenti_client_ammessi_host check (host = lower(host) and host ~ '^[a-z0-9.-]+$'),
    constraint fk_agenti_client_ammessi_autore foreign key (aggiunto_da) references utenze_account (id)
        on delete set null
);

-- Un collegamento per ogni consenso dato da un account a un client. Del token di rinnovo si conserva solo l'impronta
-- SHA-256: quella attuale e quella appena sostituita, che se torna indica un token rubato e chiude il collegamento.
-- Ruolo e versione delle credenziali sono quelli del consenso: un cambio di password chiude anche gli assistenti.
create table agenti_collegamenti (
    id varchar(64) primary key,
    account_id uuid not null,
    ruolo varchar(20) not null,
    versione_credenziali bigint not null,
    client_id varchar(2048) not null,
    client_nome varchar(120) not null,
    ambiti varchar(200) not null,
    refresh_impronta varchar(64),
    refresh_precedente varchar(64),
    refresh_emesso_il timestamp with time zone,
    refresh_scade_il timestamp with time zone,
    creato_il timestamp with time zone not null,
    ultimo_uso_il timestamp with time zone,
    revocato_il timestamp with time zone,
    constraint fk_agenti_collegamenti_account foreign key (account_id) references utenze_account (id)
        on delete cascade,
    constraint ck_agenti_collegamenti_ruolo check (ruolo in ('BANCO', 'OPT', 'OPERATORE'))
);

create unique index uk_agenti_collegamenti_refresh on agenti_collegamenti (refresh_impronta);
create index ix_agenti_collegamenti_precedente on agenti_collegamenti (refresh_precedente);
create index ix_agenti_collegamenti_account on agenti_collegamenti (account_id, creato_il desc);
