-- Centro notifiche: gli avvisi operativi diventano le notifiche personali di ogni account, con lo stato di lettura
-- sul server. Oltre a una pratica, una notifica può riguardare una comunicazione o un trimestre di schede.
alter table comunicazioni_avvisi_operativi
    alter column richiesta_id drop not null,
    add column letta_il timestamp with time zone,
    add column comunicazione_id uuid,
    add column anno smallint,
    add column trimestre smallint,
    add constraint fk_comunicazioni_avvisi_operativi_comunicazione
        foreign key (comunicazione_id) references comunicazioni (id) on delete cascade,
    drop constraint ck_comunicazioni_avvisi_operativi_tipo_contatto,
    add constraint ck_comunicazioni_avvisi_operativi_riferimenti check (
        (tipo in ('RICHIESTA_DISPONIBILITA', 'CONTATTO_RITIRATO', 'RISPOSTA_TARDIVA')
            and richiesta_id is not null and contatto_id is not null
            and comunicazione_id is null and anno is null and trimestre is null)
        or (tipo in ('RICHIESTA_ANNULLATA', 'RICHIESTA_RIFIUTATA', 'ACCORDO_CONFERMATO',
                'RISPOSTA_DISPONIBILE', 'RISPOSTA_NON_DISPONIBILE')
            and richiesta_id is not null and contatto_id is null
            and comunicazione_id is null and anno is null and trimestre is null)
        or (tipo in ('COMUNICAZIONE_RICEVUTA', 'PROMEMORIA_RICEVUTO')
            and comunicazione_id is not null and richiesta_id is null and contatto_id is null
            and anno is null and trimestre is null)
        or (tipo = 'SCHEDE_TRIMESTRE_COMPLETE'
            and anno is not null and trimestre is not null and trimestre between 1 and 4
            and richiesta_id is null and contatto_id is null and comunicazione_id is null)
    );

-- Gli avvisi già registrati restano consultabili ma non accendono il contatore: valgono come letti.
update comunicazioni_avvisi_operativi set letta_il = registrato_il where letta_il is null;

-- Misura e comune servono all'elenco delle notifiche anche per gli avvisi dei contatti.
update comunicazioni_avvisi_operativi a
   set nome_misura = m.nome,
       comune_codice = r.comune_codice
  from richieste r
  join catalogo_misure m on m.id = r.misura_id
 where r.id = a.richiesta_id
   and a.nome_misura is null;

-- Una sola notifica per evento e destinatario.
drop index avvisi_annullamento_destinatario_uk;
create unique index uk_comunicazioni_avvisi_operativi_esito
    on comunicazioni_avvisi_operativi (richiesta_id, tipo, destinatario_id)
    where tipo in ('RICHIESTA_ANNULLATA', 'RICHIESTA_RIFIUTATA', 'ACCORDO_CONFERMATO');
create unique index uk_comunicazioni_avvisi_operativi_comunicazione
    on comunicazioni_avvisi_operativi (comunicazione_id, destinatario_id)
    where comunicazione_id is not null;
create unique index uk_comunicazioni_avvisi_operativi_trimestre
    on comunicazioni_avvisi_operativi (anno, trimestre, destinatario_id)
    where tipo = 'SCHEDE_TRIMESTRE_COMPLETE';

-- Il contatore delle non lette è letto a ogni pagina: resta piccolo perché contiene solo le non lette.
create index ix_comunicazioni_avvisi_operativi_non_lette
    on comunicazioni_avvisi_operativi (destinatario_id, tipo)
    where letta_il is null;
