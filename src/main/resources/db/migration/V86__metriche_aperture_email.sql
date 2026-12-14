-- #262: aperture stimate delle email di comunicazioni e promemoria del Banco, misurate con un'immagine (pixel) solo
-- per chi ha acconsentito. Si parte senza dati: non ci sono account in produzione e la funzione nasce spenta.

-- Scelte di ogni account sui testi mostrati all'attivazione (#322). Una riga per scelta, mai modificata: vale l'ultima
-- del tipo. I Termini sono obbligatori e si registrano solo accettati; la misurazione è facoltativa e si registra anche
-- quando l'account la rifiuta o la revoca, con la versione del testo letto.
create table utenze_consensi (
    id bigint generated always as identity primary key,
    account_id uuid not null,
    tipo varchar(30) not null,
    accettato boolean not null,
    versione varchar(40) not null,
    scelto_il timestamp with time zone not null,
    constraint fk_utenze_consensi_account foreign key (account_id) references utenze_account (id) on delete cascade,
    constraint ck_utenze_consensi_tipo check (tipo in ('TERMINI', 'MISURAZIONE_APERTURE')),
    constraint ck_utenze_consensi_termini check (tipo <> 'TERMINI' or accettato)
);

create index ix_utenze_consensi_account_tipo on utenze_consensi (account_id, tipo, id);

-- Ogni invio di un avviso ha un suo identificativo: lo stesso per i tentativi tecnici e per la ripetizione chiesta dal
-- Banco, uno nuovo per il primo invio e per ogni sollecito. Gli avvisi già in tabella ricevono un identificativo a
-- testa.
-- invio_contato dice soltanto che l'invio è già entrato nei conteggi: resta sulla voce di coda anche quando revoca o
-- spegnimento eliminano il legame con l'account, così una ripresa dello stesso invio non lo conta di nuovo.
alter table comunicazioni_avvisi_email
    add column invio_id uuid not null default gen_random_uuid(),
    add column invio_contato boolean not null default false;

create unique index uk_comunicazioni_avvisi_email_invio_id on comunicazioni_avvisi_email (invio_id);

-- Interruttore del Banco, nelle impostazioni protette: spento finché il Banco non lo accende. Spegnerlo rende subito
-- inutilizzabili le immagini delle email già spedite.
create table comunicazioni_impostazioni_misurazione (
    id smallint primary key,
    attiva boolean not null default false,
    versione_record bigint not null default 0,
    aggiornata_il timestamp with time zone,
    aggiornata_da uuid,
    constraint ck_comunicazioni_impostazioni_misurazione_riga check (id = 1),
    constraint fk_comunicazioni_impostazioni_misurazione_autore foreign key (aggiornata_da)
        references utenze_account (id) on delete set null
);

insert into comunicazioni_impostazioni_misurazione (id) values (1);

-- Invio misurato: lega l'invio all'account destinatario finché si può contare l'apertura, poi si elimina. Il mese (ora
-- di Roma), la scadenza e il codice del tentativo riuscito nascono con l'invio riuscito, all'istante in cui il
-- messaggio è passato al server di posta; caricato_il è la prima richiesta valida di quel codice, contata come
-- apertura.
create table comunicazioni_aperture_invii (
    invio_id uuid primary key,
    destinatario_id uuid not null,
    genere varchar(20) not null,
    creato_il timestamp with time zone not null,
    inviato_il timestamp with time zone,
    mese date,
    scade_il timestamp with time zone,
    impronta_riuscita varchar(64),
    caricato_il timestamp with time zone,
    constraint fk_comunicazioni_aperture_invii_destinatario foreign key (destinatario_id)
        references utenze_account (id) on delete cascade,
    constraint ck_comunicazioni_aperture_invii_genere check (genere in ('COMUNICAZIONE', 'PROMEMORIA')),
    constraint ck_comunicazioni_aperture_invii_riuscito
        check ((inviato_il is null) = (scade_il is null) and (inviato_il is null) = (mese is null)
            and (inviato_il is null) = (impronta_riuscita is null)),
    constraint ck_comunicazioni_aperture_invii_caricato
        check (caricato_il is null or (caricato_il >= inviato_il and caricato_il < scade_il))
);

create index ix_comunicazioni_aperture_invii_destinatario on comunicazioni_aperture_invii (destinatario_id);
create index ix_comunicazioni_aperture_invii_scade_il on comunicazioni_aperture_invii (scade_il);
create index ix_comunicazioni_aperture_invii_creato_il on comunicazioni_aperture_invii (creato_il)
    where inviato_il is null;

-- Token delle immagini, solo come impronta SHA-256: uno per tentativo di spedizione, tutti dello stesso invio.
-- passaggio_il è l'istante appena prima del passaggio del tentativo al server di posta; caricato_il è la prima
-- richiesta del codice da quell'istante, anche prima che si registri l'esito del tentativo: le richieste precedenti
-- non contano e non occupano il posto. All'invio riuscito resta solo il codice del tentativo riuscito.
create table comunicazioni_aperture_token (
    impronta varchar(64) primary key,
    invio_id uuid not null,
    passaggio_il timestamp with time zone,
    caricato_il timestamp with time zone,
    constraint fk_comunicazioni_aperture_token_invio foreign key (invio_id)
        references comunicazioni_aperture_invii (invio_id) on delete cascade,
    constraint ck_comunicazioni_aperture_token_caricato
        check (caricato_il is null or (passaggio_il is not null and caricato_il >= passaggio_il))
);

create index ix_comunicazioni_aperture_token_invio on comunicazioni_aperture_token (invio_id);

-- Conteggi per mese d'invio e genere, senza account: invii riusciti con l'immagine e invii con almeno un caricamento
-- valido. destinatari_sufficienti dice se il gruppo ha raggiunto 10 account distinti.
create table comunicazioni_aperture_mensili (
    mese date not null,
    genere varchar(20) not null,
    invii integer not null default 0,
    aperture integer not null default 0,
    destinatari_sufficienti boolean not null default false,
    primary key (mese, genere),
    constraint ck_comunicazioni_aperture_mensili_genere check (genere in ('COMUNICAZIONE', 'PROMEMORIA')),
    constraint ck_comunicazioni_aperture_mensili_mese check (extract(day from mese) = 1),
    constraint ck_comunicazioni_aperture_mensili_conteggi check (aperture >= 0 and aperture <= invii)
);

-- Chiavi dei destinatari che servono solo a contare gli account distinti del gruppo: impronta di mese, genere e
-- account, senza istanti. Si eliminano appena il gruppo raggiunge la soglia o quando il mese si chiude.
create table comunicazioni_aperture_destinatari (
    mese date not null,
    genere varchar(20) not null,
    chiave varchar(64) not null,
    primary key (mese, genere, chiave),
    constraint fk_comunicazioni_aperture_destinatari_gruppo foreign key (mese, genere)
        references comunicazioni_aperture_mensili (mese, genere) on delete cascade
);
