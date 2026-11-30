create unique index richieste_proposta_corrente_uk on richieste_proposte_appuntamento (richiesta_id)
    where stato in ('ATTIVA', 'ACCETTATA');
