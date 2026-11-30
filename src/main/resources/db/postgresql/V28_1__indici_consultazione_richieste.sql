create index richieste_archivio_idx on richieste (esito_registrato_il desc nulls last, inviata_il desc, id)
    where stato in ('CONFERMATA', 'RIFIUTATA', 'ANNULLATA');
create index richieste_assegnate_idx on richieste (erogatore_id, inviata_il, id)
    where erogatore_id is not null;

create index contatti_destinatario_attesa_idx on richieste_contatti_disponibilita (erogatore_id)
    where esito = 'IN_ATTESA';
