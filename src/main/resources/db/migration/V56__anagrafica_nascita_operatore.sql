-- #361: data e luogo di nascita dell'Operatore, usati dalla scheda trimestrale.
-- Le colonne restano facoltative: i profili già presenti non vengono modificati né bloccati, e il Banco
-- può completarli. Il sesso anagrafico serve solo alla verifica del codice fiscale e non viene salvato.
alter table utenze_profili_operatore add column data_nascita date;
alter table utenze_profili_operatore add column luogo_nascita_codice varchar(4);
