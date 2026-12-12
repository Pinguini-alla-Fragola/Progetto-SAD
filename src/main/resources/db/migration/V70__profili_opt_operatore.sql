-- Profilo dell'OPT: orari di apertura e recapiti del referente, curati dall'OPT stessa.
-- L'email del referente, se indicata, riceve gli avvisi del Banco al posto dell'email di accesso.
alter table utenze_profili_opt
    add column orari_apertura varchar(120),
    add column referente_telefono varchar(30),
    add column referente_email varchar(254),
    add constraint ck_utenze_profili_opt_orari check (
        orari_apertura is null or (orari_apertura = btrim(orari_apertura) and orari_apertura <> '')),
    add constraint ck_utenze_profili_opt_recapiti_referente check (
        referente_nome is not null or (referente_telefono is null and referente_email is null));

-- Profilo dell'operatore: nome e cognome separati, che l'operatore può correggere. Finora c'era solo il nome
-- visualizzato dell'account: si divide al primo spazio ("Salvatore Di Costanzo" diventa "Salvatore" e "Di Costanzo").
-- Un nome che così non entra nelle colonne (nome o cognome oltre 100 caratteri) resta senza divisione: l'account
-- conserva il nome intero e l'operatore lo divide dal profilo.
alter table utenze_profili_operatore
    add column nome varchar(100),
    add column cognome varchar(100),
    add constraint ck_utenze_profili_operatore_nome check (
        (nome is null and cognome is null)
        or (nome is not null and cognome is not null
            and nome = btrim(nome) and nome <> '' and cognome = btrim(cognome) and cognome <> ''));

update utenze_profili_operatore p
set nome = diviso.nome,
    cognome = diviso.cognome
from (
    select a.id,
           split_part(btrim(a.nome), ' ', 1) as nome,
           btrim(substr(btrim(a.nome), length(split_part(btrim(a.nome), ' ', 1)) + 1)) as cognome
    from utenze_account a
    where position(' ' in btrim(a.nome)) > 0
) diviso
where diviso.id = p.account_id
  and length(diviso.nome) <= 100
  and length(diviso.cognome) <= 100;
