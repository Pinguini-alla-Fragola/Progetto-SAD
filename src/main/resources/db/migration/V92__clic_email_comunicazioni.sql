-- Le aperture delle email non si misurano più con l'immagine invisibile (#262): il dato era falsato da chi scarica le
-- immagini in anticipo e da chi le blocca. PICUS conta invece chi apre la comunicazione dal pulsante dell'email.
-- Campagne, interruttore del Banco e scelte di esclusione si eliminano con i loro dati, che contavano solo totali.
drop table comunicazioni_aperture_campagne;
drop table comunicazioni_impostazioni_misurazione;

alter table comunicazioni_avvisi_email
    drop column invio_id,
    drop column invio_contato,
    drop column campagna_id,
    drop column campagna_valutata;

-- Codice casuale del pulsante dell'email, uno per destinatario e comunicazione: resta uguale nei tentativi e nei
-- solleciti, così chi apre più volte conta una volta sola. Il clic conta solo quando lo apre, dopo l'accesso, l'account
-- destinatario: un programma che controlla i link in anticipo non entra in PICUS e non conta.
-- prima_consegna_il è il primo passaggio riuscito dell'avviso al server di posta, anche se un sollecito poi non
-- riesce; primo_clic_il è la prima apertura dal pulsante.
alter table comunicazioni_avvisi_email
    add column codice_link varchar(64) not null
        default replace(gen_random_uuid()::text, '-', '') || replace(gen_random_uuid()::text, '-', ''),
    add column prima_consegna_il timestamp with time zone,
    add column primo_clic_il timestamp with time zone;

create unique index uk_comunicazioni_avvisi_email_codice_link on comunicazioni_avvisi_email (codice_link);

update comunicazioni_avvisi_email set prima_consegna_il = aggiornato_il where stato = 'INVIATO';

-- L'esclusione dalla misurazione non esiste più: restano solo i Termini accettati all'attivazione.
delete from utenze_consensi where tipo = 'MISURAZIONE_APERTURE';

alter table utenze_consensi drop constraint ck_utenze_consensi_tipo;
alter table utenze_consensi add constraint ck_utenze_consensi_tipo check (tipo in ('TERMINI'));
