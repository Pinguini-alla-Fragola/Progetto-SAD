alter table utenze_profili_opt add column referente varchar(200);

alter table utenze_account add column revocato_il timestamp with time zone;
alter table utenze_account add column versione_credenziali bigint not null default 0;
