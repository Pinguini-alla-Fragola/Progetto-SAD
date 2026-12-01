-- Sede e foto profilo delle OPT, per mostrarle sulla mappa degli erogatori.
-- L'indirizzo si converte in coordinate quando l'OPT lo salva, così la mappa non lo ricalcola a ogni apertura.
alter table utenze_profili_opt add column sede_indirizzo varchar(160);
alter table utenze_profili_opt add column sede_latitudine double precision;
alter table utenze_profili_opt add column sede_longitudine double precision;
-- Cambia a ogni nuova foto: entra nell'indirizzo dell'immagine, che il browser può quindi conservare a lungo.
alter table utenze_profili_opt add column foto_versione bigint;

alter table utenze_profili_opt add constraint utenze_profili_opt_sede_completa_chk check (
    (sede_indirizzo is null and sede_latitudine is null and sede_longitudine is null)
    or (sede_indirizzo is not null and sede_latitudine is not null and sede_longitudine is not null));
-- Riquadro che contiene la Campania, isole comprese.
alter table utenze_profili_opt add constraint utenze_profili_opt_sede_campania_chk check (
    sede_latitudine is null or (sede_latitudine between 39.9 and 41.6 and sede_longitudine between 13.6 and 15.9));

-- Il contenuto sta in una tabella a parte: le letture dei profili non caricano mai i byte dell'immagine.
create table utenze_foto_opt (
    account_id uuid primary key references utenze_profili_opt (account_id),
    tipo_mime varchar(20) not null check (tipo_mime in ('image/png', 'image/jpeg')),
    contenuto bytea not null
);
