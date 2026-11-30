alter table richieste_contatti_disponibilita
    drop constraint richieste_contatti_disponibilita_esito_check,
    add constraint richieste_contatti_disponibilita_esito_check
        check (esito in ('IN_ATTESA', 'DISPONIBILE', 'NON_DISPONIBILE', 'RITIRATO')),
    add constraint richieste_contatti_disponibilita_ritiro_check
        check ((esito = 'RITIRATO' and ritirato_il is not null)
            or (esito <> 'RITIRATO' and ritirato_il is null and motivo_ritiro is null));

alter table comunicazioni_avvisi_operativi
    drop constraint avvisi_tipo_contatto_check,
    add constraint avvisi_tipo_contatto_check
        check (
            (tipo in ('RICHIESTA_DISPONIBILITA', 'CONTATTO_RITIRATO', 'RISPOSTA_TARDIVA')
                and contatto_id is not null)
            or (tipo in ('RICHIESTA_ANNULLATA', 'PROPOSTA_APPUNTAMENTO') and contatto_id is null)
        );
