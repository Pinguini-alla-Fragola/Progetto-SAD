-- Impostazione del Banco sull'oscuramento dei dati personali nelle descrizioni delle richieste (#257). Una sola
-- riga, attiva finché il Banco non la spegne. La revisione impedisce di sovrascrivere in silenzio la scelta di un
-- altro utente del Banco; istante e autore dell'ultima modifica restano per il controllo.
create table richieste_impostazioni_privacy (
    id smallint primary key,
    oscuramento_attivo boolean not null default true,
    versione_record bigint not null default 0,
    aggiornata_il timestamp with time zone,
    aggiornata_da uuid,
    constraint ck_richieste_impostazioni_privacy_riga check (id = 1),
    constraint fk_richieste_impostazioni_privacy_autore foreign key (aggiornata_da)
        references utenze_account (id) on delete set null
);

insert into richieste_impostazioni_privacy (id) values (1);
