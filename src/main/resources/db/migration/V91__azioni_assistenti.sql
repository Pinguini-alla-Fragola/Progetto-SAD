-- Azioni preparate dagli assistenti AI (ADR-022, QS-16). L'assistente non cambia nulla in PICUS: prepara un'azione,
-- che parte solo quando l'utente la conferma dalla sua sessione di PICUS entro la scadenza. Si conservano solo
-- identificativi, scelte e date: nessun testo libero, e nessun dato che la pagina di conferma chiede all'utente.

create table agenti_azioni (
    id uuid primary key,
    account_id uuid not null,
    ruolo varchar(20) not null,
    collegamento_id varchar(64) not null,
    tipo varchar(40) not null,
    -- Argomenti dell'azione come oggetto JSON di testi: identificativi, codici e istanti.
    parametri varchar(2000) not null,
    creata_il timestamp with time zone not null,
    scade_il timestamp with time zone not null,
    -- IN_CORSO tra la conferma e l'esito: una seconda conferma non la ripete. SCADUTA non si salva: è IN_ATTESA oltre
    -- la scadenza.
    stato varchar(20) not null,
    esito_il timestamp with time zone,
    esito varchar(300),
    constraint fk_agenti_azioni_account foreign key (account_id) references utenze_account (id) on delete cascade,
    constraint fk_agenti_azioni_collegamento foreign key (collegamento_id) references agenti_collegamenti (id)
        on delete cascade,
    constraint ck_agenti_azioni_ruolo check (ruolo in ('BANCO', 'OPT', 'OPERATORE')),
    constraint ck_agenti_azioni_stato check (stato in ('IN_ATTESA', 'IN_CORSO', 'ESEGUITA', 'NON_RIUSCITA',
        'ANNULLATA')),
    constraint ck_agenti_azioni_scadenza check (scade_il > creata_il)
);

create index ix_agenti_azioni_account on agenti_azioni (account_id, creata_il desc);
create index ix_agenti_azioni_collegamento on agenti_azioni (collegamento_id);
create index ix_agenti_azioni_creata on agenti_azioni (creata_il);
