-- Archivio degli esiti del Banco (#394, #395): l'istante dell'esito attuale resta sulla riga della richiesta,
-- così l'archivio si filtra e si ordina per data con un indice invece di aggregare lo storico a ogni pagina.
-- È l'istante della transizione che ha portato la pratica nello stato attuale; un nuovo esito, come
-- l'annullamento dopo la conferma, lo sostituisce.
alter table richieste add column esito_il timestamp with time zone;

-- Le pratiche concluse prima dello storico (V36) non hanno la transizione: restano senza data.
update richieste r
set esito_il = t.ultima
from (select richiesta_id, stato_a, max(avvenuta_il) as ultima
      from richieste_transizioni
      group by richiesta_id, stato_a) t
where t.richiesta_id = r.id
  and t.stato_a = r.stato
  and r.stato in ('CONFERMATA', 'RIFIUTATA', 'ANNULLATA');

alter table richieste add constraint ck_richieste_esito_il
    check (esito_il is null or stato in ('CONFERMATA', 'RIFIUTATA', 'ANNULLATA'));

create index ix_richieste_archivio_esiti
    on richieste (esito_il desc nulls last, id desc)
    where stato in ('CONFERMATA', 'RIFIUTATA', 'ANNULLATA');
