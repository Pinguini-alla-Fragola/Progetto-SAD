-- Ogni cambio di password incrementa la versione: le sessioni aperte con la versione precedente si chiudono
-- alla richiesta successiva.
alter table utenze_account add column versione_credenziali bigint not null default 0;
