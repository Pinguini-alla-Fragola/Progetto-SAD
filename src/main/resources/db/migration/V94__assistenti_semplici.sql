-- Assistenti AI più semplici (ADR-022): assistenti ammessi con nome e levetta, tentativi di collegamento da assistenti
-- non ammessi, dove si confermano le azioni, chiave di firma dei token conservata e notifiche delle azioni da
-- confermare.

-- Un assistente ammesso ha un nome da mostrare (dal suo documento o vuoto) e si può spegnere senza toglierlo: i
-- collegamenti restano, ma le chiamate si fermano finché il Banco non lo riaccende.
alter table agenti_client_ammessi
    add column nome varchar(120),
    add column attivo boolean not null default true;

-- Tentativi di collegamento da un client il cui dominio non è ammesso: il Banco decide se ammetterlo o ignorarlo. Una
-- sola riga in sospeso per dominio e account: un nuovo tentativo aggiorna l'ora.
create table agenti_tentativi (
    id uuid primary key,
    host varchar(253) not null,
    client_nome varchar(120),
    account_id uuid not null,
    ruolo varchar(20) not null,
    tentato_il timestamp with time zone not null,
    deciso_il timestamp with time zone,
    constraint fk_agenti_tentativi_account foreign key (account_id) references utenze_account (id) on delete cascade,
    constraint ck_agenti_tentativi_ruolo check (ruolo in ('BANCO', 'OPT', 'OPERATORE')),
    constraint ck_agenti_tentativi_host check (host = lower(host) and host ~ '^[a-z0-9.-]+$')
);

create unique index uk_agenti_tentativi_in_sospeso on agenti_tentativi (host, account_id) where deciso_il is null;
create index ix_agenti_tentativi_tentato on agenti_tentativi (tentato_il desc) where deciso_il is null;

-- Impostazioni generali degli assistenti, una riga sola: dove si confermano le azioni che non hanno testi da scrivere.
-- CHAT: nella chat dell'assistente quando il client lo permette, altrimenti in PICUS. PICUS: sempre in PICUS.
create table agenti_impostazioni (
    id smallint primary key default 1,
    conferma varchar(10) not null default 'CHAT',
    versione_record bigint not null default 0,
    aggiornata_il timestamp with time zone,
    aggiornata_da uuid,
    constraint ck_agenti_impostazioni_riga check (id = 1),
    constraint ck_agenti_impostazioni_conferma check (conferma in ('CHAT', 'PICUS')),
    constraint fk_agenti_impostazioni_autore foreign key (aggiornata_da) references utenze_account (id)
        on delete set null
);

insert into agenti_impostazioni (id) values (1);

-- Chiave privata che firma i token di accesso, cifrata con la chiave d'ambiente picus.agenti.chiave-firma
-- (AES-256-GCM). Vale l'ultima che si decifra: dopo un riavvio i token già emessi restano validi.
create table agenti_chiavi (
    id varchar(64) primary key,
    cifrata varchar(4000) not null,
    creata_il timestamp with time zone not null
);

-- Notifica di un'azione preparata da un assistente, da confermare in PICUS. Solo riferimenti e testi preparati da
-- PICUS: identificativo e tipo dell'azione, riepilogo, nome dell'assistente, scadenza ed esito.
alter table comunicazioni_avvisi_operativi
    add column azione_id uuid,
    add column azione_tipo varchar(40),
    add column azione_etichetta varchar(80),
    add column azione_completa boolean,
    add column azione_riepilogo varchar(300),
    add column azione_assistente varchar(120),
    add column azione_scade_il timestamp with time zone,
    add column azione_esito varchar(20),
    add constraint ck_comunicazioni_avvisi_operativi_azione_esito
        check (azione_esito is null or azione_esito in ('ESEGUITA', 'NON_RIUSCITA', 'ANNULLATA'));

alter table comunicazioni_avvisi_operativi
    drop constraint ck_comunicazioni_avvisi_operativi_riferimenti,
    add constraint ck_comunicazioni_avvisi_operativi_riferimenti check (
        (tipo in ('RICHIESTA_DISPONIBILITA', 'CONTATTO_RITIRATO', 'RISPOSTA_TARDIVA')
            and richiesta_id is not null and contatto_id is not null
            and comunicazione_id is null and anno is null and trimestre is null and azione_id is null)
        or (tipo in ('RICHIESTA_ANNULLATA', 'RICHIESTA_RIFIUTATA', 'ACCORDO_CONFERMATO',
                'RISPOSTA_DISPONIBILE', 'RISPOSTA_NON_DISPONIBILE',
                'PROPOSTA_APPUNTAMENTO', 'PROPOSTA_ACCETTATA')
            and richiesta_id is not null and contatto_id is null
            and comunicazione_id is null and anno is null and trimestre is null and azione_id is null)
        or (tipo in ('COMUNICAZIONE_RICEVUTA', 'PROMEMORIA_RICEVUTO')
            and comunicazione_id is not null and richiesta_id is null and contatto_id is null
            and anno is null and trimestre is null and azione_id is null)
        or (tipo in ('SCHEDE_TRIMESTRE_COMPLETE', 'SCHEDE_TRIMESTRE_RIAPERTO')
            and anno is not null and trimestre is not null and trimestre between 1 and 4
            and richiesta_id is null and contatto_id is null and comunicazione_id is null and azione_id is null)
        or (tipo = 'AZIONE_ASSISTENTE'
            and azione_id is not null and azione_tipo is not null and azione_etichetta is not null
            and azione_completa is not null and azione_scade_il is not null
            and richiesta_id is null and contatto_id is null and comunicazione_id is null
            and anno is null and trimestre is null)
    );

-- Una notifica per azione.
create unique index uk_comunicazioni_avvisi_operativi_azione
    on comunicazioni_avvisi_operativi (azione_id) where azione_id is not null;
