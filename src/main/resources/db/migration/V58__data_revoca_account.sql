-- Istante della revoca di un account (#410, #42): da qui partono i cinque anni in cui il profilo di un'OPT si può
-- ripristinare riattivando la stessa utenza. Si azzera alla riattivazione, quindi solo un account revocato ne ha uno.
-- I revocati già presenti non hanno una data registrata: prendono l'istante della migrazione, il più prudente perché
-- conserva i loro dati per tutta la finestra.
alter table utenze_account
    add column revocato_il timestamp with time zone;

update utenze_account set revocato_il = now() where stato = 'REVOCATO';

alter table utenze_account
    add constraint ck_utenze_account_revocato_il check (revocato_il is null or stato = 'REVOCATO');

create index ix_utenze_account_revocato_il on utenze_account (revocato_il) where revocato_il is not null;
