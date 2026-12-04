-- Ritiro dei contatti di disponibilità (Q-19, #66). Il Banco può ritirare un contatto ancora
-- in attesa e l'annullamento della pratica ritira quelli rimasti aperti: il contatto passa a
-- RITIRATO e l'erogatore riceve un avviso CONTATTO_RITIRATO, legato al contatto come quello
-- della richiesta di disponibilità. Se poi prova a rispondere, la risposta è respinta e
-- riceve un avviso RISPOSTA_TARDIVA, legato allo stesso contatto.
alter table richieste_contatti_disponibilita
    drop constraint richieste_contatti_disponibilita_esito_check,
    add constraint ck_richieste_contatti_disponibilita_esito
        check (esito in ('IN_ATTESA', 'DISPONIBILE', 'NON_DISPONIBILE', 'RITIRATO'));

alter table comunicazioni_avvisi_operativi
    drop constraint avvisi_tipo_contatto_check,
    add constraint ck_comunicazioni_avvisi_operativi_tipo_contatto check (
        (tipo in ('RICHIESTA_DISPONIBILITA', 'CONTATTO_RITIRATO', 'RISPOSTA_TARDIVA') and contatto_id is not null)
        or (tipo = 'RICHIESTA_ANNULLATA' and contatto_id is null)
    );

-- Fuori dalla presa in carico nessuno può più rispondere: i contatti rimasti in attesa
-- diventano ritirati, senza avvisi a posteriori.
update richieste_contatti_disponibilita c
set esito = 'RITIRATO'
where c.esito = 'IN_ATTESA'
  and exists (select 1 from richieste r where r.id = c.richiesta_id and r.stato <> 'PRESA_IN_CARICO');
