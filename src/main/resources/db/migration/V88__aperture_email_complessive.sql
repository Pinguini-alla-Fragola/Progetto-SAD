-- #262: la misurazione delle aperture diventa attiva per tutti, senza consenso, perché conta solo le aperture
-- complessive di ogni invio con un'immagine uguale per tutti i destinatari, senza misurare la singola persona
-- (provvedimento del Garante del 17 aprile 2026 sui pixel nelle email). OPT e operatori possono escludersi dal
-- profilo. Le tabelle per account della V86 non servono più e si eliminano con i loro dati, nati solo dal collaudo.
drop table comunicazioni_aperture_destinatari;
drop table comunicazioni_aperture_mensili;
drop table comunicazioni_aperture_token;
drop table comunicazioni_aperture_invii;

-- Ogni giro di avvisi di una comunicazione è una campagna: il primo invio e ciascun sollecito. Tutti gli avvisi della
-- campagna portano la stessa immagine; i tentativi tecnici e la ripetizione chiesta dal Banco restano nella campagna.
-- Gli avvisi già in tabella ricevono una campagna per comunicazione e motivo. invio_contato dice ora che l'avviso è
-- già entrato nel conteggio degli invii della sua campagna.
alter table comunicazioni_avvisi_email add column campagna_id uuid;

update comunicazioni_avvisi_email set campagna_id = md5(comunicazione_id::text || ':' || motivo)::uuid;

alter table comunicazioni_avvisi_email alter column campagna_id set not null;

create index ix_comunicazioni_avvisi_email_campagna on comunicazioni_avvisi_email (campagna_id);

-- La prima preparazione di una campagna decide una volta sola se misurarla, dalla platea dei suoi avvisi, e lo segna su
-- tutte le sue voci di coda: un avviso ripetuto dopo che la pulizia ha eliminato la campagna senza invii riusciti non
-- la fa rinascere e parte senza immagine. Un sollecito è una campagna nuova e torna da valutare.
alter table comunicazioni_avvisi_email add column campagna_valutata boolean not null default false;

-- Campagna misurata: un codice casuale per l'immagine di tutti i suoi avvisi e i soli totali, senza account. Una
-- campagna con meno di 10 destinatari misurabili nasce senza codice e i suoi avvisi partono senza immagine. Contano
-- solo gli invii riusciti: il mese (ora di Roma) viene dal primo passaggio riuscito al server di posta e i caricamenti
-- contano da lì fino a 168 ore dopo l'ultimo (scade_il, esclusa), solo quando la campagna ha almeno 10 invii riusciti.
-- Alla scadenza o allo spegnimento il codice si cancella e i totali restano per 12 mesi dalla fine del mese.
create table comunicazioni_aperture_campagne (
    campagna_id uuid primary key,
    genere varchar(20) not null,
    codice varchar(43),
    creata_il timestamp with time zone not null,
    mese date,
    primo_passaggio_il timestamp with time zone,
    scade_il timestamp with time zone,
    invii integer not null default 0,
    aperture integer not null default 0,
    constraint ck_comunicazioni_aperture_campagne_genere check (genere in ('COMUNICAZIONE', 'PROMEMORIA')),
    constraint ck_comunicazioni_aperture_campagne_passaggio
        check ((primo_passaggio_il is null) = (mese is null) and (primo_passaggio_il is null) = (scade_il is null)),
    constraint ck_comunicazioni_aperture_campagne_mese check (mese is null or extract(day from mese) = 1),
    constraint ck_comunicazioni_aperture_campagne_conteggi
        check (invii >= 0 and aperture >= 0 and (primo_passaggio_il is not null or invii + aperture = 0))
);

create unique index uk_comunicazioni_aperture_campagne_codice on comunicazioni_aperture_campagne (codice);
create index ix_comunicazioni_aperture_campagne_mese on comunicazioni_aperture_campagne (mese, genere);

-- L'interruttore del Banco nasce acceso; resta spento solo se il Banco l'ha già spento.
alter table comunicazioni_impostazioni_misurazione alter column attiva set default true;

update comunicazioni_impostazioni_misurazione set attiva = true where id = 1 and versione_record = 0;
