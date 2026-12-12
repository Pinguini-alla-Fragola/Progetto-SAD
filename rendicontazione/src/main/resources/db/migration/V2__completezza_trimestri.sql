-- Completezza delle schede degli operatori per trimestre. Sostituisce il blocco consultivo che il monolite prendeva a
-- ogni invio: la verifica blocca la riga del trimestre. Gli attesi sono gli operatori attivi confermati da Utenze al
-- momento della verifica più gli autori che hanno già inviato; il progressivo cresce a ogni passaggio confermato fra
-- completo e incompleto (dispari dopo un completamento) e accompagna gli eventi TrimestreCompletato e
-- TrimestreRiaperto, così chi li riceve scarta quelli superati.

create table completezza_trimestri (
    anno integer not null,
    trimestre integer not null,
    stato varchar(32) not null,
    attesi integer not null default 0,
    ricevuti integer not null default 0,
    progressivo integer not null default 0,
    verificato_il timestamp with time zone,
    constraint pk_completezza_trimestri primary key (anno, trimestre),
    constraint ck_completezza_trimestri_periodo check (anno between 2000 and 2100 and trimestre between 1 and 4),
    constraint ck_completezza_trimestri_stato check (stato in ('INCOMPLETO', 'COMPLETO', 'IN_ATTESA_DI_VERIFICA')),
    constraint ck_completezza_trimestri_numeri check (attesi >= 0 and ricevuti >= 0 and progressivo >= 0
        and ricevuti <= attesi)
);

-- Il lavoro periodico rilegge solo i trimestri in attesa di verifica.
create index completezza_trimestri_in_attesa_idx on completezza_trimestri (anno, trimestre)
    where stato = 'IN_ATTESA_DI_VERIFICA';

-- Fotografia iniziale della replica dei compilatori: una sola riga, scritta quando tutte le pagine lette da Utenze
-- sono applicate. Finché manca, il servizio riprova a caricarla ogni minuto; gli eventi arrivati nel frattempo restano
-- validi perché ogni account tiene la sequenza più alta.
create table fotografia_compilatori (
    id smallint primary key,
    sequenza bigint not null,
    caricata_il timestamp with time zone not null,
    constraint ck_fotografia_compilatori_unica check (id = 1)
);
