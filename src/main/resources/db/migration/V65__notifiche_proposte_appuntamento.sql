-- Notifiche delle proposte di appuntamento (#398, #399): nuova proposta e assenso arrivano all'altra parte e,
-- come le risposte ai contatti, si ripetono nella stessa pratica a ogni proposta.
alter table comunicazioni_avvisi_operativi
    drop constraint ck_comunicazioni_avvisi_operativi_riferimenti,
    add constraint ck_comunicazioni_avvisi_operativi_riferimenti check (
        (tipo in ('RICHIESTA_DISPONIBILITA', 'CONTATTO_RITIRATO', 'RISPOSTA_TARDIVA')
            and richiesta_id is not null and contatto_id is not null
            and comunicazione_id is null and anno is null and trimestre is null)
        or (tipo in ('RICHIESTA_ANNULLATA', 'RICHIESTA_RIFIUTATA', 'ACCORDO_CONFERMATO',
                'RISPOSTA_DISPONIBILE', 'RISPOSTA_NON_DISPONIBILE',
                'PROPOSTA_APPUNTAMENTO', 'PROPOSTA_ACCETTATA')
            and richiesta_id is not null and contatto_id is null
            and comunicazione_id is null and anno is null and trimestre is null)
        or (tipo in ('COMUNICAZIONE_RICEVUTA', 'PROMEMORIA_RICEVUTO')
            and comunicazione_id is not null and richiesta_id is null and contatto_id is null
            and anno is null and trimestre is null)
        or (tipo = 'SCHEDE_TRIMESTRE_COMPLETE'
            and anno is not null and trimestre is not null and trimestre between 1 and 4
            and richiesta_id is null and contatto_id is null and comunicazione_id is null)
    );
