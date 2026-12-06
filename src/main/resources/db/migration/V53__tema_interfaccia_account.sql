-- Tema dell'interfaccia scelto da ogni account (#379), CHIARO finché l'account non ne sceglie un altro.
-- L'elenco dei temi ammessi vive solo nell'enum TemaInterfaccia: il vincolo controlla la forma del codice e non
-- ripete l'elenco, così un tema nuovo non richiede una migrazione. Un codice non più previsto si legge come CHIARO.
alter table utenze_account
    add column tema varchar(32) not null default 'CHIARO',
    add constraint ck_utenze_account_tema check (tema ~ '^[A-Z][A-Z_]*$');
