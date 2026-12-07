-- Rettifiche delle schede degli operatori (#414, #415). Come per i conteggi OPT (#41) la finestra è chiusa finché il
-- Banco non la apre e la scadenza è facoltativa. Le regole hanno una riga propria, così cambiarle non fa scadere la
-- revisione delle regole sui conteggi OPT aperte nello stesso momento.
create table monitoraggio_rettifiche_schede (
    id smallint primary key,
    correzioni_abilitate boolean not null default false,
    scadenza_correzioni timestamp with time zone,
    versione_record bigint not null default 0,
    constraint ck_monitoraggio_rettifiche_schede_unica check (id = 1)
);

insert into monitoraggio_rettifiche_schede (id) values (1);

-- Versione corrente della scheda: 1 al primo invio, poi una in più per ogni rettifica accettata, con l'istante
-- dell'ultima. Il riepilogo del Banco legge una sola riga per operatore e trimestre, quindi solo i valori rettificati.
alter table monitoraggio_schede_operatore
    add column numero_versione integer not null default 1,
    add column rettificata_il timestamp with time zone;

alter table monitoraggio_schede_operatore
    add constraint ck_monitoraggio_schede_operatore_versione
        check (numero_versione >= 1 and (numero_versione = 1) = (rettificata_il is null));
