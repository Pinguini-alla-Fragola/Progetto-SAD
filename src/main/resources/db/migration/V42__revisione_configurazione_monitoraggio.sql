-- Revisione delle regole di rettifica: il Banco salva solo sulla revisione letta, senza sovrascrivere
-- in silenzio le modifiche concorrenti di un altro utente.
alter table monitoraggio_configurazione
    add column versione_record bigint not null default 0;
