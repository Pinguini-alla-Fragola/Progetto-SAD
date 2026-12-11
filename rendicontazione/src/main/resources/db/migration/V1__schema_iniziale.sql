-- Schema iniziale del servizio di rendicontazione. Le tabelle delle schede e delle finestre di rettifica ripetono
-- colonne e vincoli di monitoraggio_schede (V71 di PICUS) e monitoraggio_finestre_rettifica (V79), con gli stessi
-- nomi dei vincoli, così il codice portato da PICUS e gli script di copia funzionano senza traduzioni. Manca solo la
-- chiave esterna verso gli account: gli autori stanno in PICUS e il servizio ne tiene una replica (compilatori).

create table schede (
    id uuid primary key,
    autore_id uuid not null,
    tipo varchar(16) not null,
    anno integer not null,
    trimestre integer not null,
    inviata_il timestamp with time zone not null,
    numero_versione integer not null default 1,
    rettificata_il timestamp with time zone,
    -- Solo operatori: anagrafica copiata dall'account all'invio, dati di nascita e inquadramento dichiarati.
    nome varchar(255),
    cognome varchar(255),
    codice_fiscale varchar(16),
    luogo_nascita varchar(100),
    data_nascita date,
    tipologia_operatore varchar(32),
    tipologia_contratto varchar(32),
    livello varchar(2),
    costo_orario numeric(6, 2),
    ore numeric(6, 2),
    -- Attività del trimestre, uguale per operatori e OPT.
    nuclei_incontrati integer not null,
    nuclei_servizi_pubblici integer not null,
    nuclei_servizi_privati integer not null,
    donne integer not null,
    uomini integer not null,
    eta_minori integer not null,
    eta_18_29 integer not null,
    eta_30_64 integer not null,
    eta_da_65 integer not null,
    disabilita integer not null,
    paesi_terzi integer not null,
    stranieri_minoranze integer not null,
    senza_dimora integer not null,
    constraint uq_monitoraggio_schede_trimestre unique (autore_id, anno, trimestre),
    constraint ck_monitoraggio_schede_periodo check (anno between 2000 and 2100 and trimestre between 1 and 4),
    constraint ck_monitoraggio_schede_versione
        check (numero_versione >= 1 and (numero_versione = 1) = (rettificata_il is null)),
    constraint ck_monitoraggio_schede_tipo check (
        (tipo = 'OPT' and nome is null and cognome is null and codice_fiscale is null and luogo_nascita is null
            and data_nascita is null and tipologia_operatore is null and tipologia_contratto is null
            and livello is null and costo_orario is null and ore is null)
        or (tipo = 'OPERATORE' and nome is not null and cognome is not null and codice_fiscale is not null
            and luogo_nascita is not null and data_nascita is not null and tipologia_operatore is not null
            and tipologia_contratto is not null and costo_orario is not null and ore is not null)),
    constraint ck_monitoraggio_schede_inquadramento check (
        tipologia_operatore in ('ASSISTENTE_SOCIALE', 'PSICOLOGO', 'MEDIATORE_SOCIO_CULTURALE')
        and tipologia_contratto in ('FULL_TIME_INDETERMINATO', 'PART_TIME_INDETERMINATO', 'FULL_TIME_DETERMINATO',
            'PART_TIME_DETERMINATO', 'CO_CO_CO', 'PRESTAZIONE_OPERA', 'PRESTAZIONE_OCCASIONALE')
        and livello in ('C3', 'D1', 'D2', 'D3', 'E1', 'E2')
        and costo_orario >= 0 and ore >= 0),
    constraint ck_monitoraggio_schede_numeri check (
        least(nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini, eta_minori,
            eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora) >= 0),
    -- Le quadrature del modello: le fasce d'età fanno il totale dei destinatari (donne più uomini), ogni «di cui» non
    -- lo supera e i nuclei accompagnati sono tra quelli incontrati.
    constraint ck_monitoraggio_schede_quadrature check (
        eta_minori + eta_18_29 + eta_30_64 + eta_da_65 = donne + uomini
        and greatest(disabilita, paesi_terzi, stranieri_minoranze, senza_dimora) <= donne + uomini
        and greatest(nuclei_servizi_pubblici, nuclei_servizi_privati) <= nuclei_incontrati)
);

-- Il Banco legge un trimestre per tipo di scheda; l'elenco dell'account usa la chiave unica.
create index monitoraggio_schede_trimestre_idx on schede (anno, trimestre, tipo);

-- Regole delle rettifiche, una riga per tipo di scheda con la propria revisione (come V79 di PICUS).
create table finestre_rettifica (
    tipo varchar(16) primary key,
    correzioni_abilitate boolean not null default false,
    scadenza_correzioni timestamp with time zone,
    versione_record bigint not null default 0,
    constraint ck_monitoraggio_finestre_rettifica_tipo check (tipo in ('OPERATORE', 'OPT'))
);

insert into finestre_rettifica (tipo) values ('OPERATORE'), ('OPT');

-- Replica degli account OPT e operatore di PICUS, aggiornata dagli eventi AccountAggiornato: la sequenza dell'outbox
-- di PICUS fa da versione, quindi un evento con sequenza minore o uguale a quella salvata non cambia nulla.
create table compilatori (
    account_id uuid primary key,
    ruolo varchar(16) not null,
    stato varchar(32) not null,
    nome varchar(255),
    riferimento varchar(255),
    sequenza bigint not null,
    aggiornato_il timestamp with time zone not null,
    constraint ck_compilatori_ruolo check (ruolo in ('OPT', 'OPERATORE')),
    constraint ck_compilatori_stato check (stato in ('IN_ATTESA_DI_ATTIVAZIONE', 'ATTIVO', 'REVOCATO'))
);

-- Attivi per ruolo (completezza) e omonimi (stesso nome senza distinzione tra maiuscole e minuscole).
create index compilatori_ruolo_stato_idx on compilatori (ruolo, stato);
create index compilatori_nome_idx on compilatori (lower(nome));

-- Eventi da pubblicare sul broker, scritti nella stessa transazione del cambiamento che li genera.
create table outbox (
    id uuid primary key,
    tipo varchar(64) not null,
    chiave varchar(64),
    dati jsonb not null,
    traceparent varchar(55),
    creato_il timestamp with time zone not null,
    inviato_il timestamp with time zone,
    tentativi integer not null default 0
);

-- Il relay legge solo gli eventi ancora da inviare, in ordine di creazione.
create index outbox_da_inviare_idx on outbox (creato_il) where inviato_il is null;

-- Messaggi già elaborati dai consumatori: una consegna ripetuta dello stesso messaggio non ha effetti.
create table messaggi_ricevuti (
    id uuid primary key,
    ricevuto_il timestamp with time zone not null
);
