-- Il regime transitorio di ogni tracciato legge le voci della propria versione LEGACY v0.1 (#43, #181).
-- TM-OPT-01 le ha ricevute da V31; TM-OP-01 riceve qui le categorie attive che il modulo delle schede
-- mostrava finora, con la stessa definizione e lo stesso ordine. Il codice non legge più monitoraggio_categorie.
insert into monitoraggio_voci_versione_categorie (versione_id, codice, descrizione, definizione, ordine)
select cast('00000000-0000-0000-0000-000000000001' as uuid),
       c.codice,
       c.descrizione,
       'Categoria provvisoria del tracciato v0.1.',
       row_number() over (order by c.codice) - 1
from monitoraggio_categorie c
where c.attiva = true;
