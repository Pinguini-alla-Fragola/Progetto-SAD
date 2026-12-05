-- Passkey WebAuthn degli account (#316, US #259). Si conserva solo la parte pubblica della credenziale:
-- identificativo, chiave pubblica, contatore delle firme e qualche dato di servizio. Niente chiavi private,
-- dati biometrici né attestazioni. Le passkey seguono l'account: se l'account viene cancellato spariscono.
create table utenze_passkey (
    id uuid primary key,
    account_id uuid not null references utenze_account (id) on delete cascade,
    -- base64url dell'identificativo della credenziale
    credential_id varchar(1400) not null,
    -- base64url della chiave pubblica in formato COSE
    chiave_pubblica varchar(2048) not null,
    -- base64url dell'identificativo casuale dell'utente per WebAuthn: non contiene dati personali
    user_handle varchar(128) not null,
    contatore_firme bigint not null default 0,
    etichetta varchar(60) not null,
    creata_il timestamp with time zone not null,
    ultimo_uso_il timestamp with time zone,
    constraint utenze_passkey_credential_id_uk unique (credential_id),
    constraint ck_utenze_passkey_contatore check (contatore_firme >= 0),
    constraint ck_utenze_passkey_etichetta check (length(trim(etichetta)) > 0)
);

create index ix_utenze_passkey_account on utenze_passkey (account_id, creata_il);
create index ix_utenze_passkey_user_handle on utenze_passkey (user_handle);
