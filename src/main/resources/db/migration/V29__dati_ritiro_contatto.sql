alter table richieste_contatti_disponibilita add column ritirato_il timestamp with time zone;
alter table richieste_contatti_disponibilita add column motivo_ritiro varchar(1000);
