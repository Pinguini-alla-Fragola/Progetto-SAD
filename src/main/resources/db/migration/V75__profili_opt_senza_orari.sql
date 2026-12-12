-- Profilo dell'OPT senza orari di apertura: il campo non si chiede più all'OPT e il Banco non lo vede più.
alter table utenze_profili_opt
    drop constraint ck_utenze_profili_opt_orari,
    drop column orari_apertura;
