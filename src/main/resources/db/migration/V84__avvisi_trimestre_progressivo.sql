-- Avvisi del trimestre arrivati dal servizio della rendicontazione. Il servizio conta ogni passaggio di un trimestre
-- tra completo e incompleto (progressivo): dopo il primo completamento un trimestre può riaprirsi, perché si attiva
-- un operatore, e completarsi di nuovo. Ogni passaggio è un avviso per gli account del Banco. Comunicazioni registra
-- un passaggio solo se il suo progressivo supera l'ultimo registrato per quel trimestre: un evento consegnato due
-- volte o dopo uno più recente non crea avvisi.

-- Gli avvisi già presenti valgono come primo passaggio.
alter table comunicazioni_avvisi_operativi add column progressivo integer not null default 1;
alter table comunicazioni_avvisi_operativi
    add constraint ck_comunicazioni_avvisi_operativi_progressivo check (progressivo >= 1);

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
        or (tipo in ('SCHEDE_TRIMESTRE_COMPLETE', 'SCHEDE_TRIMESTRE_RIAPERTO')
            and anno is not null and trimestre is not null and trimestre between 1 and 4
            and richiesta_id is null and contatto_id is null and comunicazione_id is null)
    );

-- Un avviso per passaggio, tipo e destinatario.
drop index uk_comunicazioni_avvisi_operativi_trimestre;
create unique index uk_comunicazioni_avvisi_operativi_trimestre
    on comunicazioni_avvisi_operativi (anno, trimestre, progressivo, destinatario_id, tipo)
    where tipo in ('SCHEDE_TRIMESTRE_COMPLETE', 'SCHEDE_TRIMESTRE_RIAPERTO');

-- Messaggi del servizio della rendicontazione già elaborati, per identificativo della busta: un messaggio
-- riconsegnato dal broker non produce di nuovo avvisi né segnali. Le righe più vecchie di 30 giorni si cancellano.
create table rendicontazione_messaggi_ricevuti (
    id uuid primary key,
    ricevuto_il timestamp with time zone not null
);
create index ix_rendicontazione_messaggi_ricevuti_ricevuto_il on rendicontazione_messaggi_ricevuti (ricevuto_il);
