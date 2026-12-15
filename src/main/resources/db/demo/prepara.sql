create schema if not exists picus_demo;

create table if not exists picus_demo.fixture (
    nome text primary key,
    caricata_il timestamptz not null default current_timestamp
);

create table if not exists picus_demo.credenziali (
    singleton boolean primary key check (singleton),
    password_hash text not null
);

create table if not exists picus_demo.account_di_prova (
    account_id uuid primary key references utenze_account (id) on delete cascade
);

create table if not exists picus_demo.offerte_fixture (
    fixture text not null,
    opt_id uuid not null,
    misura_id bigint not null,
    codice_seme text not null,
    primary key (fixture, opt_id, misura_id),
    foreign key (opt_id, misura_id) references catalogo_offerte_opt (opt_id, misura_id) on delete cascade
);

-- Registra una sola volta le identità della simulazione v1 già presenti nei volumi esistenti.
-- Le nuove fixture registrano direttamente gli account a cui assegnano una password.
with primo_avvio as (
    insert into picus_demo.fixture (nome) values ('registro-account-di-prova-v1')
    on conflict do nothing
    returning nome
), identita_v1(email, ruolo) as (
    values ('opt-mappa-001@example.invalid', 'OPT'), ('opt-mappa-002@example.invalid', 'OPT'),
           ('opt-mappa-003@example.invalid', 'OPT'), ('operatore-demo-01@example.invalid', 'OPERATORE'),
           ('operatore-demo-02@example.invalid', 'OPERATORE'), ('operatore-demo-03@example.invalid', 'OPERATORE')
)
insert into picus_demo.account_di_prova (account_id)
select a.id from utenze_account a join identita_v1 i on a.email = i.email and a.ruolo = i.ruolo
where exists (select 1 from primo_avvio)
  and exists (select 1 from picus_demo.fixture where nome = 'simulazione-campania-v1')
on conflict do nothing;
