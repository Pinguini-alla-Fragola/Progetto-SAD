-- Profilo dell'OPT senza email per gli avvisi: il campo non si chiede più e gli avvisi del Banco arrivano sempre
-- all'email di accesso. Il vincolo sui recapiti del referente resta per il telefono.
alter table utenze_profili_opt
    drop constraint ck_utenze_profili_opt_recapiti_referente,
    drop column referente_email,
    add constraint ck_utenze_profili_opt_recapiti_referente check (
        referente_nome is not null or referente_telefono is null);
