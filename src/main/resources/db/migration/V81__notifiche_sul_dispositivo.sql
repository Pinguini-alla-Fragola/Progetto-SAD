-- Notifiche sul dispositivo: l'app Android riceve le notifiche del centro notifiche anche quando è chiusa, con
-- Firebase Cloud Messaging.
--
-- Ogni dispositivo connesso (V80) può avere un token di Firebase, registrato dall'app dopo l'accesso. Il token vive
-- con il dispositivo: l'uscita, la revoca, un cambio delle credenziali o la scadenza tolgono il dispositivo e con lui
-- il token (cascade). Lo stesso token non sta su due dispositivi: una nuova registrazione lo sposta.
create table utenze_token_notifiche (
    dispositivo_id uuid not null,
    token varchar(4096) not null,
    registrato_il timestamp with time zone not null,
    constraint pk_utenze_token_notifiche primary key (dispositivo_id),
    constraint fk_utenze_token_notifiche_dispositivo foreign key (dispositivo_id)
        references utenze_accessi_persistenti (id) on delete cascade,
    constraint uk_utenze_token_notifiche_token unique (token)
);

-- Ogni notifica nuova va inviata ai dispositivi del destinatario una volta sola. Le righe già presenti non partono:
-- la colonna nasce falsa e solo dopo diventa vera per le nuove righe.
alter table comunicazioni_avvisi_operativi add column da_inviare boolean not null default false;
alter table comunicazioni_avvisi_operativi alter column da_inviare set default true;

-- Il lavoro che invia legge solo le righe ancora da inviare, poche e per poco tempo.
create index ix_comunicazioni_avvisi_operativi_da_inviare
    on comunicazioni_avvisi_operativi (registrato_il) where da_inviare;
