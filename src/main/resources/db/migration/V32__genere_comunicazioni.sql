-- Il genere di una comunicazione (scritta liberamente o promemoria di rendicontazione) diventa un dato registrato
-- all'invio, invece di dedurlo dall'inizio dell'oggetto, che è testo libero.

alter table comunicazioni
    add column genere varchar(20) not null default 'COMUNICAZIONE';

alter table comunicazioni
    add constraint chk_comunicazioni_genere check (genere in ('COMUNICAZIONE', 'PROMEMORIA'));

-- Storico: fino a questa versione i promemoria si riconoscevano dall'oggetto preparato dalla pagina del Banco.
-- Le comunicazioni già inviate restano negli stessi elenchi in cui comparivano prima.
update comunicazioni
set genere = 'PROMEMORIA'
where titolo like 'Promemoria scheda trimestrale%'
   or titolo like 'Promemoria conteggi trimestrali%';

alter table comunicazioni
    alter column genere drop default;
