-- Outbox degli eventi che PICUS pubblica verso gli altri servizi (per primo la Rendicontazione).
--
-- La transazione che cambia i dati scrive anche la riga dell'evento: l'evento esiste se e solo se il cambiamento è
-- confermato. Un lavoro separato legge le righe non ancora inviate, in ordine di sequenza, e le pubblica sul broker;
-- senza broker configurato le righe restano qui finché non ce n'è uno.
--
-- tipo: chiave di instradamento sul broker, <produttore>.<tipo> (per esempio utenze.AccountAggiornato).
-- chiave: l'oggetto a cui si riferisce l'evento (per esempio l'account), per chi vuole l'ordine per oggetto.
-- sequenza: numero crescente assegnato alla scrittura; i consumatori scartano un evento con sequenza non maggiore
-- dell'ultima applicata per la stessa chiave.
create table outbox_eventi (
    id uuid not null,
    tipo varchar(64) not null,
    chiave varchar(64) not null,
    sequenza bigserial not null,
    dati jsonb not null,
    traceparent varchar(55),
    creato_il timestamp with time zone not null,
    inviato_il timestamp with time zone,
    tentativi integer not null default 0,
    constraint pk_outbox_eventi primary key (id),
    constraint uk_outbox_eventi_sequenza unique (sequenza),
    constraint ck_outbox_eventi_tentativi check (tentativi >= 0)
);

-- Il relay legge solo le righe da inviare, poche e per poco tempo, in ordine di sequenza.
create index ix_outbox_eventi_da_inviare on outbox_eventi (sequenza) where inviato_il is null;

-- Le fotografie per chiave (l'ultima sequenza di un account) leggono per chiave.
create index ix_outbox_eventi_chiave on outbox_eventi (chiave, sequenza);
