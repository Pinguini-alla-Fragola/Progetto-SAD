-- Numero facoltativo di persone di un nucleo familiare a cui serve la misura (#256). Può essere inferiore ai
-- componenti del nucleo; per una persona il dato non esiste. Le richieste già presenti restano senza il dato.
alter table richieste add column persone_nucleo integer;
alter table richieste add constraint ck_richieste_persone_nucleo check (
    persone_nucleo is null or (tipo_destinatario = 'NUCLEO' and persone_nucleo >= 1));
