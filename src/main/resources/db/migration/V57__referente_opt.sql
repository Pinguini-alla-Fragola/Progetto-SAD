-- Referente dell'OPT (#402): la persona che il Banco può contattare, curata dall'OPT nel proprio profilo.
-- Nome e cognome si salvano insieme e già normalizzati (spazi ai lati tolti); nessuno dei due finché l'OPT non lo indica.
alter table utenze_profili_opt
    add column referente_nome varchar(80),
    add column referente_cognome varchar(80),
    add constraint ck_utenze_profili_opt_referente check (
        (referente_nome is null and referente_cognome is null)
        or (referente_nome is not null and referente_cognome is not null
            and referente_nome = btrim(referente_nome) and referente_nome <> ''
            and referente_cognome = btrim(referente_cognome) and referente_cognome <> ''));
