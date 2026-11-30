alter table monitoraggio_schede_operatore add column versione integer not null default 1 check (versione >= 1);
alter table monitoraggio_schede_operatore add column rettificata_il timestamp with time zone;
