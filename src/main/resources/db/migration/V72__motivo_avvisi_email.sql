-- Perché un avviso email è in coda: INVIO è la prima email della comunicazione, SOLLECITO quella rimessa in coda dal
-- «Promemoria a chi non ha letto». Oggetto e testo dell'email cambiano; ripetere gli avvisi non riusciti non cambia
-- il motivo. Gli avvisi già in tabella sono tutti primi invii.
alter table comunicazioni_avvisi_email
    add column motivo varchar(20) not null default 'INVIO';

alter table comunicazioni_avvisi_email
    add constraint ck_comunicazioni_avvisi_email_motivo check (motivo in ('INVIO', 'SOLLECITO'));
