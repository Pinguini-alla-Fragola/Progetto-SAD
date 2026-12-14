-- Versione degli orari settimanali di ciascuna offerta OPT. Chi salva gli orari indica la versione letta:
-- una modifica fatta nel frattempo in un'altra scheda viene segnalata e non si perde in silenzio.
alter table catalogo_offerte_opt add column versione_orari integer not null default 0;
