-- Schema del servizio della rendicontazione usato solo da prova-dati.sh, finché lo schema vero non arriva nel
-- repository. schede e finestre_rettifica sono identiche a monitoraggio_schede (V71) e
-- monitoraggio_finestre_rettifica (V79) di PICUS: stesse colonne nello stesso ordine, stessi tipi e stessi
-- vincoli, ma senza chiave esterna verso gli account, che restano in PICUS. outbox raccoglie gli eventi da
-- consegnare a PICUS.

create table schede (
    id uuid primary key,
    autore_id uuid not null,
    tipo varchar(16) not null,
    anno integer not null,
    trimestre integer not null,
    inviata_il timestamp with time zone not null,
    numero_versione integer not null default 1,
    rettificata_il timestamp with time zone,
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
    constraint uq_schede_trimestre unique (autore_id, anno, trimestre),
    constraint ck_schede_periodo check (anno between 2000 and 2100 and trimestre between 1 and 4),
    constraint ck_schede_versione
        check (numero_versione >= 1 and (numero_versione = 1) = (rettificata_il is null)),
    constraint ck_schede_tipo check (
        (tipo = 'OPT' and nome is null and cognome is null and codice_fiscale is null and luogo_nascita is null
            and data_nascita is null and tipologia_operatore is null and tipologia_contratto is null
            and livello is null and costo_orario is null and ore is null)
        or (tipo = 'OPERATORE' and nome is not null and cognome is not null and codice_fiscale is not null
            and luogo_nascita is not null and data_nascita is not null and tipologia_operatore is not null
            and tipologia_contratto is not null and costo_orario is not null and ore is not null)),
    constraint ck_schede_inquadramento check (
        tipologia_operatore in ('ASSISTENTE_SOCIALE', 'PSICOLOGO', 'MEDIATORE_SOCIO_CULTURALE')
        and tipologia_contratto in ('FULL_TIME_INDETERMINATO', 'PART_TIME_INDETERMINATO', 'FULL_TIME_DETERMINATO',
            'PART_TIME_DETERMINATO', 'CO_CO_CO', 'PRESTAZIONE_OPERA', 'PRESTAZIONE_OCCASIONALE')
        and livello in ('C3', 'D1', 'D2', 'D3', 'E1', 'E2')
        and costo_orario >= 0 and ore >= 0),
    constraint ck_schede_numeri check (
        least(nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini, eta_minori,
            eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora) >= 0),
    constraint ck_schede_quadrature check (
        eta_minori + eta_18_29 + eta_30_64 + eta_da_65 = donne + uomini
        and greatest(disabilita, paesi_terzi, stranieri_minoranze, senza_dimora) <= donne + uomini
        and greatest(nuclei_servizi_pubblici, nuclei_servizi_privati) <= nuclei_incontrati)
);

create index schede_trimestre_idx on schede (anno, trimestre, tipo);

create table finestre_rettifica (
    tipo varchar(16) primary key,
    correzioni_abilitate boolean not null default false,
    scadenza_correzioni timestamp with time zone,
    versione_record bigint not null default 0,
    constraint ck_finestre_rettifica_tipo check (tipo in ('OPERATORE', 'OPT'))
);

-- Come in V79, le due righe esistono da subito; copia-dati.sh le sostituisce con quelle di PICUS.
insert into finestre_rettifica (tipo) values ('OPERATORE'), ('OPT');

create table outbox (
    id uuid primary key,
    tipo varchar(64) not null,
    chiave varchar(64),
    dati jsonb not null,
    traceparent varchar(55),
    creato_il timestamp with time zone not null default now(),
    inviato_il timestamp with time zone,
    tentativi integer not null default 0
);

create index outbox_da_inviare_idx on outbox (creato_il) where inviato_il is null;
