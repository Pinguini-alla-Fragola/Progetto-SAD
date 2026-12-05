-- #261: avviso email di una comunicazione del Banco, uno per destinatario registrato all'invio. La riga nasce nella
-- stessa transazione della comunicazione; la spedizione avviene dopo il commit, fuori dalla richiesta, così un server
-- di posta lento o guasto non ferma l'invio né la notifica in app. Le comunicazioni già inviate non hanno avvisi.
create table comunicazioni_avvisi_email (
    comunicazione_id uuid not null,
    destinatario_id uuid not null,
    stato varchar(30) not null default 'IN_CODA',
    tentativi integer not null default 0,
    -- solo per un avviso in coda: da quando spedirlo o riprovarlo
    disponibile_dal timestamp with time zone,
    -- riserva in corso per un tentativo: l'esito si registra solo con questa. Si azzera con l'esito, con la chiusura
    -- dei tentativi esauriti e con il nuovo giro chiesto dal Banco, così un esito tardivo non trova mai una riserva.
    prenotazione_id uuid,
    aggiornato_il timestamp with time zone not null,
    primary key (comunicazione_id, destinatario_id),
    constraint fk_comunicazioni_avvisi_email_destinatario foreign key (comunicazione_id, destinatario_id)
        references comunicazioni_destinatari (comunicazione_id, destinatario_id) on delete cascade,
    constraint ck_comunicazioni_avvisi_email_stato
        check (stato in ('IN_CODA', 'INVIATO', 'SIMULATO', 'NON_RIUSCITO', 'DESTINATARIO_NON_ATTIVO')),
    constraint ck_comunicazioni_avvisi_email_tentativi check (tentativi >= 0),
    constraint ck_comunicazioni_avvisi_email_coda check ((stato = 'IN_CODA') = (disponibile_dal is not null)),
    constraint ck_comunicazioni_avvisi_email_prenotazione check (stato = 'IN_CODA' or prenotazione_id is null)
);

-- Il lavoro di spedizione cerca soltanto gli avvisi in coda, nell'ordine in cui sono dovuti.
create index ix_comunicazioni_avvisi_email_disponibile_dal
    on comunicazioni_avvisi_email (disponibile_dal, comunicazione_id, destinatario_id)
    where stato = 'IN_CODA';
