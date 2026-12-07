-- Passkey WebAuthn degli account (#316, US #259). Si conserva solo la parte pubblica della credenziale:
-- identificativo, chiave pubblica, contatore delle firme e qualche dato di servizio. Niente chiavi private,
-- dati biometrici né attestazioni.
-- Gli account non si cancellano, si revocano: la revoca elimina esplicitamente le passkey dell'account
-- (ServizioAmministrazioneUtenze). Il cascade resta solo come rete di sicurezza.

-- Identificativo opaco dell'utente per WebAuthn: uno per account, stabile anche se si tolgono tutte le passkey.
-- È casuale e non contiene dati personali.
create table utenze_passkey_utente (
    account_id uuid not null,
    -- base64url dei byte casuali
    user_handle varchar(128) not null,
    constraint pk_utenze_passkey_utente primary key (account_id),
    constraint fk_utenze_passkey_utente_account foreign key (account_id)
        references utenze_account (id) on delete cascade,
    constraint uk_utenze_passkey_utente_user_handle unique (user_handle)
);

create table utenze_passkey (
    id uuid not null,
    account_id uuid not null,
    -- base64url dell'identificativo della credenziale
    credential_id varchar(1400) not null,
    -- base64url della chiave pubblica in formato COSE
    chiave_pubblica varchar(2048) not null,
    contatore_firme bigint not null default 0,
    etichetta varchar(60) not null,
    creata_il timestamp with time zone not null,
    ultimo_uso_il timestamp with time zone,
    -- Flag BE (credenziale sincronizzabile) e BS (stato di backup) dell'autenticatore, WebAuthn Level 3.
    -- null = sconosciuto, per le credenziali registrate prima che si conservassero.
    backup_idoneo boolean,
    backup_attivo boolean,
    constraint pk_utenze_passkey primary key (id),
    constraint fk_utenze_passkey_account foreign key (account_id)
        references utenze_account (id) on delete cascade,
    constraint uk_utenze_passkey_credential_id unique (credential_id),
    constraint ck_utenze_passkey_contatore check (contatore_firme >= 0),
    constraint ck_utenze_passkey_etichetta check (length(trim(etichetta)) > 0)
);

create index ix_utenze_passkey_account on utenze_passkey (account_id, creata_il);
