-- Elenco degli avvisi di annullamento con righe compatte, filtri e ricerca letti sul server. Come misura e comune
-- (V33), dall'avviso si leggono anche destinatario, invio, OPT richiedente e appuntamento concordato della richiesta
-- annullata: comunicazioni non legge le tabelle delle richieste.
alter table comunicazioni_avvisi_operativi
    add column tipo_destinatario varchar(10),
    add column inviata_il timestamp with time zone,
    add column titolare_id uuid,
    add column appuntamento_il timestamp with time zone,
    add constraint ck_comunicazioni_avvisi_operativi_tipo_destinatario
        check (tipo_destinatario in ('PERSONA', 'NUCLEO'));

update comunicazioni_avvisi_operativi a
   set tipo_destinatario = r.tipo_destinatario,
       inviata_il = r.inviata_il,
       titolare_id = r.titolare_id,
       appuntamento_il = r.accordo_data_ora
  from richieste r
 where r.id = a.richiesta_id
   and a.tipo = 'RICHIESTA_ANNULLATA';

-- Una pagina dell'elenco, dal più recente, e i suoi conteggi leggono solo gli annullamenti dell'account.
create index ix_comunicazioni_avvisi_operativi_annullamenti
    on comunicazioni_avvisi_operativi (destinatario_id, registrato_il desc, id desc)
    where tipo = 'RICHIESTA_ANNULLATA';
