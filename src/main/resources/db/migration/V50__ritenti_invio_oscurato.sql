-- Ritenti di un invio con la descrizione oscurata (#257). Due descrizioni diverse possono dare lo stesso testo
-- oscurato: per riconoscere lo stesso invio si confronta l'impronta della descrizione originale, un HMAC-SHA256 con
-- una chiave che non sta nel database. Esiste solo per gli invii con descrizione e riferimento; le richieste già
-- presenti restano senza.
alter table richieste add column impronta_descrizione bytea;
alter table richieste add constraint ck_richieste_impronta_descrizione check (
    impronta_descrizione is null
    or (octet_length(impronta_descrizione) = 32 and description is not null and riferimento_invio is not null));

-- Riferimenti di invio chiusi da un rifiuto certo (codice RICHIESTA_NON_REGISTRATA): nessun tentativo con lo stesso
-- riferimento può più registrare una richiesta, così il client può riprovare con un riferimento nuovo.
create table richieste_invii_rifiutati (
    titolare_id uuid not null references utenze_profili_opt (account_id) on delete cascade,
    riferimento_invio uuid not null,
    rifiutato_il timestamp with time zone not null,
    primary key (titolare_id, riferimento_invio)
);
