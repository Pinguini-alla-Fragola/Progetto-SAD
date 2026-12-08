-- Monitoraggio trimestrale sul modello «Scheda operatore» del committente (#363-#366). Le categorie configurabili
-- dal Banco e i conteggi per misura delle OPT lasciano il posto a una sola scheda per account e trimestre, con una
-- colonna per ogni numero del modello. Gli operatori la inviano completa; le OPT dichiarano gli stessi conteggi
-- senza anagrafica, inquadramento, ore e costo. Schede e conteggi già registrati erano dati di prova e si cancellano
-- (decisione del 7 dicembre 2026). Restano le regole delle rettifiche: monitoraggio_configurazione vale ora per le
-- schede delle OPT, monitoraggio_rettifiche_schede per quelle degli operatori.

drop table monitoraggio_conteggi_scheda;
drop table monitoraggio_schede_operatore;
drop table monitoraggio_conteggi_opt;
drop table monitoraggio_configurazioni_trimestre;
drop table monitoraggio_voci_versione_categorie;
drop table monitoraggio_versioni_categorie;
drop table monitoraggio_categorie;

create table monitoraggio_schede (
    id uuid primary key,
    autore_id uuid not null references utenze_account (id),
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
create index monitoraggio_schede_trimestre_idx on monitoraggio_schede (anno, trimestre, tipo);
